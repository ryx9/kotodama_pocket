package app.kotodama.pocket;

/** Runs the two provider stages and preserves the transcript when cleanup fails. */
final class Dictation {
  interface Provider {
    String transcribe(String key, byte[] clip) throws Exception;

    String clean(String key, String raw) throws Exception;
  }

  interface Progress {
    boolean beginCleanup();
  }

  interface Reachability {
    boolean isReachable();
  }

  static final class Result {
    final String text;
    final boolean rawOnly;
    final boolean usedLocal;

    Result(String text, boolean rawOnly) {
      this(text, rawOnly, false);
    }

    Result(String text, boolean rawOnly, boolean usedLocal) {
      this.text = text;
      this.rawOnly = rawOnly;
      this.usedLocal = usedLocal;
    }
  }

  static Provider groq(Models models) {
    return groq(models, null, null);
  }

  static Provider groq(Models models, GroqRateLimiter limiter, FailureLog failureLog) {
    return new Provider() {
      public String transcribe(String key, byte[] clip) throws Exception {
        return Groq.withRetries(
            () -> Groq.transcribe(key, clip, models.speech, limiter),
            "stt",
            limiter,
            failureLog,
            models,
            null,
            clip == null ? null : (long) clip.length,
            null);
      }

      public String clean(String key, String raw) throws Exception {
        if (limiter != null) limiter.pace();
        return Groq.withRetries(
            () -> Groq.clean(key, raw, models.cleanup, limiter),
            "cleanup",
            limiter,
            failureLog,
            models,
            null,
            null,
            null);
      }
    };
  }

  static Result run(Provider provider, String key, byte[] audio, Progress progress)
      throws Exception {
    String raw = provider.transcribe(key, audio);
    if (raw.isEmpty() || !progress.beginCleanup()) return new Result("", false);
    try {
      String cleaned = provider.clean(key, raw);
      if (!cleaned.isEmpty()) return new Result(cleaned, false);
    } catch (Exception unavailable) {
      // Speech recognition succeeded. The editor can still use the raw text.
    }
    return new Result(raw, true);
  }

  static Result runWithMode(
      TranscriptionMode mode,
      Provider groq,
      Provider local,
      String key,
      byte[] audio,
      Reachability reachability,
      FailureLog log,
      Progress progress)
      throws Exception {
    boolean hasKey = key != null && !key.trim().isEmpty();
    if (mode == TranscriptionMode.LOCAL) {
      if (local == null) throw new Groq.Failure("Local speech recognition unavailable.");
      String text = local.transcribe("", audio);
      return new Result(text == null ? "" : text.trim(), false, true);
    }
    if (mode == TranscriptionMode.GROQ) {
      if (!hasKey) throw new Groq.Failure("Open Setup and save your Groq key.");
      return run(groq, key, audio, progress);
    }

    // AUTO mode: Groq when configured and reachable, otherwise fall back to local.
    if (!hasKey || !reachability.isReachable()) {
      if (log != null) log.log("auto: Groq offline or unconfigured — using local speech");
      if (local == null) throw new Groq.Failure("Groq is offline or unconfigured.");
      String text = local.transcribe("", audio);
      return new Result(text == null ? "" : text.trim(), false, true);
    }

    String raw;
    try {
      raw = groq.transcribe(key, audio);
    } catch (InterruptedException interrupted) {
      throw interrupted;
    } catch (Exception sttFailure) {
      if (local != null) {
        if (log != null) {
          log.log("auto: Groq transcription failed (" + Groq.explain(sttFailure) + "); falling back to local");
        }
        try {
          String text = local.transcribe("", audio);
          return new Result(text == null ? "" : text.trim(), false, true);
        } catch (Exception localFailure) {
          // Preserve the more actionable error when local audio-source fallback isn't supported.
          if (!LocalSpeech.supportsAudioSourceFallback()) throw sttFailure;
          throw localFailure;
        }
      }
      throw sttFailure;
    }

    if (raw.isEmpty() || !progress.beginCleanup()) return new Result("", false);
    try {
      String cleaned = groq.clean(key, raw);
      if (!cleaned.isEmpty()) return new Result(cleaned, false);
    } catch (Exception unavailable) {
      if (log != null) log.log("cleanup failed — keeping raw transcript");
    }
    return new Result(raw, true);
  }
}
