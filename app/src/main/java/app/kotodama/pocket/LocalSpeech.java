package app.kotodama.pocket;

import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Local Android SpeechRecognizer engine used in LOCAL mode and as AUTO fallback when Groq fails. */
final class LocalSpeech {
  interface Listener {
    void finished(String text, String problem);
  }

  private LocalSpeech() {}

  static boolean isAvailable(Context context) {
    if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
      return true;
    }
    return SpeechRecognizer.isRecognitionAvailable(context);
  }

  static boolean supportsAudioSourceFallback() {
    return Build.VERSION.SDK_INT >= 33;
  }

  private static SpeechRecognizer createRecognizer(Context context) {
    if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
      return SpeechRecognizer.createOnDeviceSpeechRecognizer(context);
    }
    return SpeechRecognizer.createSpeechRecognizer(context);
  }

  private static Intent baseIntent(Context context) {
    Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
    intent.putExtra(
        RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
    intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
    intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
    intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.getPackageName());
    return intent;
  }

  private static String extractText(Bundle bundle) {
    if (bundle == null) return "";
    ArrayList<String> results = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
    if (results == null || results.isEmpty()) return "";
    String first = results.get(0);
    return first == null ? "" : first.trim();
  }

  private static String describeError(int error) {
    switch (error) {
      case SpeechRecognizer.ERROR_NO_MATCH:
      case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
        return "No speech detected. Try again.";
      case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
        return "Open Setup to allow microphone access.";
      case SpeechRecognizer.ERROR_AUDIO:
        return "Microphone unavailable. Check microphone access and try again.";
      case SpeechRecognizer.ERROR_NETWORK:
      case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
        return "Local speech recognizer unavailable offline on this device.";
      default:
        return "Local speech recognition failed (code " + error + ").";
    }
  }

  /** Live microphone session driven by Android's SpeechRecognizer. */
  static final class LiveSession {
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private volatile boolean canceled;
    private volatile boolean completed;
    volatile float level;
    private String lastPartial = "";

    void start(Context context, Listener listener) {
      level = 0f;
      main.post(
          () -> {
            if (canceled) return;
            if (!isAvailable(context)) {
              complete(listener, null, "Local speech recognition is unavailable on this device.");
              return;
            }
            try {
              recognizer = createRecognizer(context);
              recognizer.setRecognitionListener(
                  new RecognitionListener() {
                    @Override
                    public void onReadyForSpeech(Bundle params) {}

                    @Override
                    public void onBeginningOfSpeech() {}

                    @Override
                    public void onRmsChanged(float rmsdB) {
                      level = WaveformView.normalizeRmsDb(rmsdB);
                    }

                    @Override
                    public void onBufferReceived(byte[] buffer) {}

                    @Override
                    public void onEndOfSpeech() {}

                    @Override
                    public void onError(int error) {
                      if (canceled) return;
                      if ((error == SpeechRecognizer.ERROR_NO_MATCH
                              || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                          && !lastPartial.isEmpty()) {
                        complete(listener, lastPartial, null);
                      } else {
                        complete(listener, null, describeError(error));
                      }
                    }

                    @Override
                    public void onResults(Bundle results) {
                      if (canceled) return;
                      String text = extractText(results);
                      if (text.isEmpty()) text = lastPartial;
                      if (text.isEmpty()) complete(listener, null, "No speech detected. Try again.");
                      else complete(listener, text, null);
                    }

                    @Override
                    public void onPartialResults(Bundle partialResults) {
                      String partial = extractText(partialResults);
                      if (!partial.isEmpty()) lastPartial = partial;
                    }

                    @Override
                    public void onEvent(int eventType, Bundle params) {}
                  });
              recognizer.startListening(baseIntent(context));
            } catch (RuntimeException error) {
              complete(listener, null, "Local speech recognition could not start.");
            }
          });
    }

    void stop() {
      main.post(
          () -> {
            if (recognizer != null && !completed) {
              try {
                recognizer.stopListening();
              } catch (RuntimeException ignored) {
              }
            }
          });
    }

    void cancel() {
      canceled = true;
      main.post(this::destroyRecognizer);
    }

    private void complete(Listener listener, String text, String problem) {
      if (completed) return;
      completed = true;
      destroyRecognizer();
      listener.finished(text, problem);
    }

    private void destroyRecognizer() {
      if (recognizer != null) {
        try {
          recognizer.cancel();
        } catch (RuntimeException ignored) {
        }
        try {
          recognizer.destroy();
        } catch (RuntimeException ignored) {
        }
        recognizer = null;
      }
    }
  }

  /** Transcribes a recorded 16 kHz mono 16-bit WAV buffer on Android 13+ (API 33+). */
  static String transcribeWav(Context context, byte[] wav) throws Exception {
    if (!supportsAudioSourceFallback()) {
      throw new Groq.Failure(
          "Groq unavailable. Local fallback on saved audio requires Android 13+ or Local mode.");
    }
    if (!isAvailable(context)) {
      throw new Groq.Failure("Local speech recognition is unavailable on this device.");
    }
    if (wav == null || wav.length <= 44) return "";

    ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
    ParcelFileDescriptor readSide = pipe[0];
    ParcelFileDescriptor writeSide = pipe[1];

    Thread feeder =
        new Thread(
            () -> {
              try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(writeSide)) {
                out.write(wav, 44, wav.length - 44);
                out.flush();
              } catch (IOException ignored) {
              }
            },
            "Pocket local audio pipe");
    feeder.start();

    CountDownLatch done = new CountDownLatch(1);
    AtomicReference<String> transcript = new AtomicReference<>("");
    AtomicReference<String> failure = new AtomicReference<>();
    AtomicReference<SpeechRecognizer> holder = new AtomicReference<>();
    Handler main = new Handler(Looper.getMainLooper());

    main.post(
        () -> {
          try {
            SpeechRecognizer sr = createRecognizer(context);
            holder.set(sr);
            sr.setRecognitionListener(
                new RecognitionListener() {
                  private String partial = "";

                  @Override
                  public void onReadyForSpeech(Bundle params) {}

                  @Override
                  public void onBeginningOfSpeech() {}

                  @Override
                  public void onRmsChanged(float rmsdB) {}

                  @Override
                  public void onBufferReceived(byte[] buffer) {}

                  @Override
                  public void onEndOfSpeech() {}

                  @Override
                  public void onError(int error) {
                    if (error == SpeechRecognizer.ERROR_NO_MATCH
                        || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                      transcript.set(partial);
                    } else {
                      failure.set(describeError(error));
                    }
                    done.countDown();
                  }

                  @Override
                  public void onResults(Bundle results) {
                    String text = extractText(results);
                    transcript.set(text.isEmpty() ? partial : text);
                    done.countDown();
                  }

                  @Override
                  public void onPartialResults(Bundle partialResults) {
                    String text = extractText(partialResults);
                    if (!text.isEmpty()) partial = text;
                  }

                  @Override
                  public void onEvent(int eventType, Bundle params) {}
                });

            Intent intent = baseIntent(context);
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readSide);
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
            intent.putExtra(
                RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000);
            sr.startListening(intent);
          } catch (RuntimeException e) {
            failure.set("Local speech recognition failed.");
            done.countDown();
          }
        });

    try {
      if (!done.await(90, TimeUnit.SECONDS)) {
        throw new Groq.Failure("Local speech recognition timed out.");
      }
      if (failure.get() != null) throw new Groq.Failure(failure.get());
      String text = transcript.get();
      return text == null ? "" : text.trim();
    } finally {
      try {
        readSide.close();
      } catch (IOException ignored) {
      }
      main.post(
          () -> {
            SpeechRecognizer sr = holder.get();
            if (sr != null) {
              try {
                sr.destroy();
              } catch (RuntimeException ignored) {
              }
            }
          });
    }
  }
}
