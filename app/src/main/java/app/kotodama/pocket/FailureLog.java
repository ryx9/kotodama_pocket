package app.kotodama.pocket;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/** Appends structured failure records to failures.jsonl and human-readable lines to kotodama.log. */
final class FailureLog {
  private static final int MAX_LINES_ON_TRIM = 200;
  private static final long TRIM_THRESHOLD_BYTES = 262_144L;

  private final File failureFile;
  private final File logFile;

  FailureLog(File stateDir) {
    if (stateDir != null && !stateDir.exists()) stateDir.mkdirs();
    this.failureFile = stateDir == null ? null : new File(stateDir, "failures.jsonl");
    this.logFile = stateDir == null ? null : new File(stateDir, "kotodama.log");
  }

  synchronized void log(String message) {
    if (logFile == null || message == null) return;
    try {
      File parent = logFile.getParentFile();
      if (parent != null && !parent.exists()) parent.mkdirs();
      String line = "[" + timestamp() + "] " + message + "\n";
      Files.write(
          logFile.toPath(),
          line.getBytes(StandardCharsets.UTF_8),
          StandardOpenOption.CREATE,
          StandardOpenOption.APPEND);
    } catch (Exception ignored) {
    }
  }

  synchronized void record(
      String phase,
      Throwable error,
      int attempt,
      Models models,
      String kind,
      String wavPath,
      Long wavBytes,
      Integer wavPeak,
      JSONObject rateState) {
    Groq.ErrorInfo info = Groq.describeError(error);
    log(phase + " attempt " + attempt + " failed: " + info.title + " — " + info.detail);
    if (failureFile == null) return;
    try {
      File parent = failureFile.getParentFile();
      if (parent != null && !parent.exists()) parent.mkdirs();
      JSONObject record = new JSONObject();
      record.put("time", timestamp());
      record.put("phase", phase);
      record.put("attempt", attempt);
      record.put("title", info.title);
      record.put("detail", info.detail);
      record.put("retryable", info.retryable);
      record.put("exception", error.getClass().getSimpleName());
      if (info.httpStatus > 0) record.put("http_status", info.httpStatus);
      if (info.groqMessage != null) record.put("groq_message", info.groqMessage);
      if (error.getMessage() != null) {
        String msg = error.getMessage();
        record.put("message", msg.length() > 500 ? msg.substring(0, 500) : msg);
      }
      if (models != null) {
        record.put("stt_model", models.speech);
        record.put("cleanup_model", models.cleanup);
      }
      if (info.retryAfterSeconds != null) record.put("retry_after", info.retryAfterSeconds);
      if (kind != null) record.put("kind", kind);
      if (wavPath != null) record.put("wav_path", wavPath);
      if (wavBytes != null) record.put("wav_bytes", wavBytes);
      if (wavPeak != null) record.put("wav_peak", wavPeak);
      if (rateState != null) record.put("rate_state", rateState);

      String line = record.toString() + "\n";
      Files.write(
          failureFile.toPath(),
          line.getBytes(StandardCharsets.UTF_8),
          StandardOpenOption.CREATE,
          StandardOpenOption.APPEND);
      trimIfOversized();
    } catch (Exception ignored) {
    }
  }

  synchronized List<JSONObject> readRecent(int limit) {
    if (failureFile == null || !failureFile.isFile()) return Collections.emptyList();
    try {
      List<String> lines = Files.readAllLines(failureFile.toPath(), StandardCharsets.UTF_8);
      int start = Math.max(0, lines.size() - limit);
      List<JSONObject> out = new ArrayList<>();
      for (int i = start; i < lines.size(); i++) {
        String line = lines.get(i).trim();
        if (line.isEmpty()) continue;
        try {
          out.add(new JSONObject(line));
        } catch (Exception ignored) {
        }
      }
      return out;
    } catch (Exception ignored) {
      return Collections.emptyList();
    }
  }

  synchronized void clear() {
    if (failureFile != null && failureFile.exists()) failureFile.delete();
    if (logFile != null && logFile.exists()) logFile.delete();
  }

  private void trimIfOversized() {
    try {
      if (failureFile.length() <= TRIM_THRESHOLD_BYTES) return;
      List<String> lines = Files.readAllLines(failureFile.toPath(), StandardCharsets.UTF_8);
      if (lines.size() <= MAX_LINES_ON_TRIM) return;
      List<String> tail = lines.subList(lines.size() - MAX_LINES_ON_TRIM, lines.size());
      Files.write(failureFile.toPath(), tail, StandardCharsets.UTF_8);
    } catch (Exception ignored) {
    }
  }

  private static String timestamp() {
    return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(new Date());
  }
}
