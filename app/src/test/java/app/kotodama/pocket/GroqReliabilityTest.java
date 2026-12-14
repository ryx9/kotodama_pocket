package app.kotodama.pocket;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;
import org.junit.Test;

public class GroqReliabilityTest {
  @Test
  public void parsesGroqDurationStrings() {
    assertEquals(43.2, GroqRateLimiter.parseDurationSeconds("43.2s"), 0.001);
    assertEquals(172.8, GroqRateLimiter.parseDurationSeconds("2m52.8s"), 0.001);
    assertEquals(0.577, GroqRateLimiter.parseDurationSeconds("577ms"), 0.001);
    assertEquals(12.0, GroqRateLimiter.parseDurationSeconds("12"), 0.001);
    assertNull(GroqRateLimiter.parseDurationSeconds(""));
    assertNull(GroqRateLimiter.parseDurationSeconds("invalid"));
  }

  @Test
  public void tracksRateLimitHeadersAndComputesPacing() throws Exception {
    File dir = Files.createTempDirectory("kotodama-rate").toFile();
    GroqRateLimiter limiter = new GroqRateLimiter(dir);
    Map<String, List<String>> headers = new HashMap<>();
    headers.put("x-ratelimit-remaining-tokens", Collections.singletonList("500"));
    headers.put("x-ratelimit-limit-tokens", Collections.singletonList("8000"));
    headers.put("x-ratelimit-reset-tokens", Collections.singletonList("10s"));

    limiter.noteHeaders(headers, "chat.completions");
    JSONObject state = limiter.readRateState();
    assertNotNull(state);
    assertEquals(500, state.getInt("remaining_tokens"));
    assertEquals(8000, state.getInt("limit_tokens"));
    assertTrue(limiter.computePaceWaitMs() >= 9000L);

    headers.put("x-ratelimit-remaining-tokens", Collections.singletonList("4000"));
    limiter.noteHeaders(headers, "chat.completions");
    assertEquals(0L, limiter.computePaceWaitMs());
  }

  @Test
  public void classifiesPermanentAndTransientErrorsAndLogsFailures() throws Exception {
    File dir = Files.createTempDirectory("kotodama-fail").toFile();
    FailureLog log = new FailureLog(dir);
    GroqRateLimiter limiter = new GroqRateLimiter(dir);
    Models models = new Models("", "");

    assertFalse(Groq.status(401).retryable);
    assertEquals("Bad API key", Groq.status(401).title);
    assertFalse(Groq.status(404).retryable);
    assertEquals("Model not found", Groq.status(404).title);
    assertTrue(Groq.status(429).retryable);
    assertTrue(Groq.status(503).retryable);
    assertEquals(
        "Rate limit exceeded",
        Groq.extractGroqMessage("{\"error\":{\"message\":\"Rate limit exceeded\"}}"));

    AtomicInteger attempts = new AtomicInteger(0);
    String result =
        Groq.withRetries(
            () -> {
              int n = attempts.incrementAndGet();
              if (n == 1) throw Groq.status(429, "limit", 0.05);
              if (n == 2) throw new IOException("blip");
              return "ok";
            },
            "stt",
            limiter,
            log,
            models,
            "clip.wav",
            2048L,
            900,
            ms -> {},
            5L);

    assertEquals("ok", result);
    assertEquals(3, attempts.get());
    List<JSONObject> records = log.readRecent(10);
    assertEquals(2, records.size());
    assertEquals(429, records.get(0).getInt("http_status"));
    assertEquals("Network error", records.get(1).getString("title"));
    assertEquals(2048L, records.get(0).getLong("wav_bytes"));
    assertEquals(900, records.get(0).getInt("wav_peak"));

    // Permanent 401 should fail fast on attempt 1 without retrying.
    AtomicInteger authAttempts = new AtomicInteger(0);
    try {
      Groq.withRetries(
          () -> {
            authAttempts.incrementAndGet();
            throw Groq.status(401);
          },
          "stt",
          limiter,
          log,
          models,
          null,
          null,
          null,
          ms -> {},
          5L);
      fail("Expected 401 failure");
    } catch (Groq.Failure expected) {
      assertEquals(401, expected.httpStatus);
      assertEquals(1, authAttempts.get());
    }
  }
}
