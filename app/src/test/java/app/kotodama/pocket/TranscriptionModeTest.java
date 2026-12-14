package app.kotodama.pocket;

import static org.junit.Assert.*;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class TranscriptionModeTest {
  @Test
  public void localModeSkipsGroqCompletely() throws Exception {
    AtomicInteger groqCalls = new AtomicInteger();
    AtomicInteger localCalls = new AtomicInteger();

    Dictation.Provider groq =
        new Dictation.Provider() {
          public String transcribe(String key, byte[] clip) {
            groqCalls.incrementAndGet();
            return "groq";
          }

          public String clean(String key, String raw) {
            groqCalls.incrementAndGet();
            return "groq clean";
          }
        };
    Dictation.Provider local =
        new Dictation.Provider() {
          public String transcribe(String key, byte[] clip) {
            localCalls.incrementAndGet();
            return "local text";
          }

          public String clean(String key, String raw) {
            return raw;
          }
        };

    Dictation.Result result =
        Dictation.runWithMode(
            TranscriptionMode.LOCAL,
            groq,
            local,
            "gsk_key",
            new byte[10],
            () -> true,
            null,
            () -> true);
    assertEquals("local text", result.text);
    assertTrue(result.usedLocal);
    assertEquals(0, groqCalls.get());
    assertEquals(1, localCalls.get());
  }

  @Test
  public void autoModeFallsBackToLocalWhenUnconfiguredOrUnreachable() throws Exception {
    AtomicInteger groqCalls = new AtomicInteger();
    Dictation.Provider groq =
        new Dictation.Provider() {
          public String transcribe(String key, byte[] clip) {
            groqCalls.incrementAndGet();
            return "groq";
          }

          public String clean(String key, String raw) {
            return raw;
          }
        };
    Dictation.Provider local =
        new Dictation.Provider() {
          public String transcribe(String key, byte[] clip) {
            return "offline local";
          }

          public String clean(String key, String raw) {
            return raw;
          }
        };

    // Missing key -> local
    Dictation.Result missingKey =
        Dictation.runWithMode(
            TranscriptionMode.AUTO, groq, local, "", new byte[10], () -> true, null, () -> true);
    assertEquals("offline local", missingKey.text);
    assertTrue(missingKey.usedLocal);
    assertEquals(0, groqCalls.get());

    // Unreachable -> local
    Dictation.Result unreachable =
        Dictation.runWithMode(
            TranscriptionMode.AUTO,
            groq,
            local,
            "gsk_key",
            new byte[10],
            () -> false,
            null,
            () -> true);
    assertEquals("offline local", unreachable.text);
    assertTrue(unreachable.usedLocal);
    assertEquals(0, groqCalls.get());
  }

  @Test
  public void autoModeFallsBackWhenGroqFailsWhileGroqModeDoesNot() throws Exception {
    Dictation.Provider failingGroq =
        new Dictation.Provider() {
          public String transcribe(String key, byte[] clip) throws IOException {
            throw new IOException("network down");
          }

          public String clean(String key, String raw) {
            return raw;
          }
        };
    Dictation.Provider local =
        new Dictation.Provider() {
          public String transcribe(String key, byte[] clip) {
            return "recovered local";
          }

          public String clean(String key, String raw) {
            return raw;
          }
        };

    Dictation.Result autoResult =
        Dictation.runWithMode(
            TranscriptionMode.AUTO,
            failingGroq,
            local,
            "gsk_key",
            new byte[10],
            () -> true,
            null,
            () -> true);
    assertEquals("recovered local", autoResult.text);
    assertTrue(autoResult.usedLocal);

    try {
      Dictation.runWithMode(
          TranscriptionMode.GROQ,
          failingGroq,
          local,
          "gsk_key",
          new byte[10],
          () -> true,
          null,
          () -> true);
      fail("GROQ mode should propagate failure instead of falling back");
    } catch (IOException expected) {
    }
  }
}
