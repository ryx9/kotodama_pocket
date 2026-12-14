package app.kotodama.pocket;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/**
 * Tracks Groq token budget headers and 429 cooldowns on disk so queued calls pace themselves
 * instead of hammering an exhausted per-minute window.
 */
final class GroqRateLimiter {
  static final int TOKEN_RESERVE = 1500;
  static final long RATE_LIMIT_WAIT_MS = 60_000L;
  static final int MAX_ATTEMPTS = 3;
  static final int RATE_LIMIT_ATTEMPTS = 5;

  private static final Pattern DURATION_PART =
      Pattern.compile("([\\d.]+)\\s*(ms|s|m|h)", Pattern.CASE_INSENSITIVE);

  private final File rateFile;
  private final File cooldownFile;

  GroqRateLimiter(File stateDir) {
    if (stateDir != null && !stateDir.exists()) stateDir.mkdirs();
    this.rateFile = stateDir == null ? null : new File(stateDir, "ratelimit.json");
    this.cooldownFile = stateDir == null ? null : new File(stateDir, "cooldown.json");
  }

  static Double parseDurationSeconds(String text) {
    if (text == null) return null;
    String trimmed = text.trim();
    if (trimmed.isEmpty()) return null;
    try {
      return Double.parseDouble(trimmed);
    } catch (NumberFormatException ignored) {
    }
    Matcher matcher = DURATION_PART.matcher(trimmed);
    double total = 0.0;
    boolean matched = false;
    while (matcher.find()) {
      matched = true;
      double value = Double.parseDouble(matcher.group(1));
      String unit = matcher.group(2).toLowerCase(Locale.ROOT);
      switch (unit) {
        case "ms":
          total += value * 0.001;
          break;
        case "s":
          total += value;
          break;
        case "m":
          total += value * 60.0;
          break;
        case "h":
          total += value * 3600.0;
          break;
        default:
          break;
      }
    }
    return matched ? total : null;
  }

  static String headerIgnoreCase(Map<String, List<String>> headers, String name) {
    if (headers == null || name == null) return null;
    for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
      if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
        List<String> values = entry.getValue();
        if (values != null && !values.isEmpty()) return values.get(0);
      }
    }
    return null;
  }

  static Double retryAfterSeconds(Map<String, List<String>> headers) {
    if (headers == null) return null;
    for (String key :
        new String[] {"retry-after", "x-ratelimit-reset-tokens", "x-ratelimit-reset-requests"}) {
      Double wait = parseDurationSeconds(headerIgnoreCase(headers, key));
      if (wait != null && wait > 0) return wait;
    }
    return null;
  }

  synchronized void noteHeaders(Map<String, List<String>> headers, String endpoint) {
    if (headers == null) return;
    String rem = headerIgnoreCase(headers, "x-ratelimit-remaining-tokens");
    if (rem == null) return;
    try {
      int remaining = Integer.parseInt(rem.trim());
      String lim = headerIgnoreCase(headers, "x-ratelimit-limit-tokens");
      Integer limit = lim == null ? null : Integer.parseInt(lim.trim());
      Double reset = parseDurationSeconds(headerIgnoreCase(headers, "x-ratelimit-reset-tokens"));
      JSONObject state = new JSONObject();
      state.put("observed_at_ms", System.currentTimeMillis());
      state.put("endpoint", endpoint);
      state.put("remaining_tokens", remaining);
      if (limit != null) state.put("limit_tokens", limit);
      if (reset != null) state.put("reset_seconds", reset);
      writeJson(rateFile, state);
    } catch (Exception ignored) {
    }
  }

  synchronized JSONObject readRateState() {
    return readJson(rateFile);
  }

  synchronized void setCooldownMs(long durationMs, String reason) {
    long until = System.currentTimeMillis() + Math.max(0L, durationMs);
    try {
      JSONObject obj = new JSONObject();
      obj.put("until_ms", until);
      obj.put("seconds", durationMs / 1000.0);
      obj.put("reason", reason == null ? "" : reason);
      writeJson(cooldownFile, obj);
    } catch (Exception ignored) {
    }
  }

  synchronized void clearCooldown() {
    if (cooldownFile != null && cooldownFile.exists()) cooldownFile.delete();
  }

  synchronized long cooldownRemainingMs() {
    JSONObject obj = readJson(cooldownFile);
    if (obj == null) return 0L;
    long until = obj.optLong("until_ms", 0L);
    long remaining = until - System.currentTimeMillis();
    if (remaining <= 0) {
      clearCooldown();
      return 0L;
    }
    return remaining;
  }

  long computePaceWaitMs() {
    long cooldown = cooldownRemainingMs();
    if (cooldown > 0) return cooldown;
    JSONObject rate = readRateState();
    if (rate == null || !rate.has("remaining_tokens") || !rate.has("reset_seconds")) return 0L;
    int remaining = rate.optInt("remaining_tokens", Integer.MAX_VALUE);
    if (remaining >= TOKEN_RESERVE) return 0L;
    long observedAt = rate.optLong("observed_at_ms", 0L);
    double resetSeconds = rate.optDouble("reset_seconds", 0.0);
    double elapsedSeconds = Math.max(0.0, (System.currentTimeMillis() - observedAt) / 1000.0);
    if (elapsedSeconds >= resetSeconds) return 0L;
    double waitSeconds = Math.max(0.5, resetSeconds - elapsedSeconds) + 0.5;
    return Math.round(waitSeconds * 1000.0);
  }

  void pace() throws InterruptedException {
    long waitMs = computePaceWaitMs();
    if (waitMs > 0) Thread.sleep(waitMs);
  }

  private static void writeJson(File file, JSONObject json) throws IOException {
    if (file == null) return;
    File parent = file.getParentFile();
    if (parent != null && !parent.exists()) parent.mkdirs();
    Files.write(file.toPath(), json.toString().getBytes(StandardCharsets.UTF_8));
  }

  private static JSONObject readJson(File file) {
    if (file == null || !file.isFile()) return null;
    try {
      String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
      return new JSONObject(text);
    } catch (Exception ignored) {
      return null;
    }
  }
}
