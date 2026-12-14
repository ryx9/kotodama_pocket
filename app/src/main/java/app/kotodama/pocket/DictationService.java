package app.kotodama.pocket;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.inputmethod.InputConnection;
import java.util.concurrent.*;

public final class DictationService extends Service {
  static DictationService active;
  static boolean starting;
  static String notice = "Ready to dictate";
  private static Object origin;
  private static final String CHANNEL = "dictation";

  enum State {
    READY,
    RECORDING,
    STOPPING,
    PROCESSING,
    RETRY,
    REVIEW
  }

  static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

  private final Handler ui = new Handler(Looper.getMainLooper());
  State state = State.READY;
  private Capture capture;
  private LocalSpeech.LiveSession liveSpeech;
  private Recording clip;
  private java.io.File activeWav;
  private Output destination = Output.INSERT;
  private boolean alreadyInserted;
  private String pending;
  private long sessionId;
  private volatile int session;
  private Future<?> request;
  boolean selectionMoved;
  long recordingStart;
  String status;

  static void start(VoiceKeyboard keyboard, Object editor) {
    origin = editor;
    starting = true;
    try {
      keyboard.startForegroundService(new Intent(keyboard, DictationService.class));
      keyboard.draw();
    } catch (RuntimeException denied) {
      starting = false;
      origin = null;
      showNotice("Could not start recording. Reopen the keyboard and try again.");
    }
  }

  static void showNotice(String text) {
    notice = text;
    if (VoiceKeyboard.current != null) VoiceKeyboard.current.draw();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int id) {
    String command = intent == null ? null : intent.getAction();
    if (command == null && starting) {
      starting = false;
      active = this;
      getSystemService(NotificationManager.class).createNotificationChannel(
          new NotificationChannel(CHANNEL, "Dictation", NotificationManager.IMPORTANCE_LOW));
      try {
        record();
      } catch (RuntimeException denied) {
        reset("Could not start recording. Check microphone access.");
      }
    } else if (command != null && active == this) {
      if (intent.getLongExtra("sessionId", -1) != sessionId) return START_NOT_STICKY;
      if ("stop".equals(command) && state == State.RECORDING) act();
      if ("cancel".equals(command)) reset("Canceled");
    } else if (active == null) stopSelf(id);
    return START_NOT_STICKY;
  }

  private Notification notification(String text) {
    Notification.Builder builder = new Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.soundmark).setContentTitle("Kotodama Pocket")
        .setContentText(text).setOngoing(true).setOnlyAlertOnce(true);
    if (Build.VERSION.SDK_INT >= 31)
      builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
    if (state == State.RECORDING) addAction(builder, "stop", "Stop and transcribe");
    addAction(builder, "cancel", "Cancel");
    return builder.build();
  }

  private void addAction(Notification.Builder builder, String command, String label) {
    Intent intent = new Intent(this, DictationService.class).setAction(command)
        .setData(android.net.Uri.parse("pocket:session/" + sessionId))
        .putExtra("sessionId", sessionId);
    builder.addAction(0, label, PendingIntent.getService(this, 0, intent,
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
  }

  static void cancelSession() {
    if (active != null) active.reset("Canceled");
  }

  private void update(State next, String text) {
    state = next;
    status = text;
    if (next == State.RECORDING) startForeground(1, notification(text));
    else getSystemService(NotificationManager.class).notify(1, notification(text));
    if (VoiceKeyboard.current != null) VoiceKeyboard.current.draw();
  }

  private void reset(String text) {
    releaseSessionResources();
    active = null;
    origin = null;
    stopForeground(STOP_FOREGROUND_REMOVE);
    stopSelf();
    showNotice(text);
  }

  void releaseSessionResources() {
    session++;
    if (request != null) request.cancel(true);
    request = null;
    if (capture != null) capture.stop();
    if (liveSpeech != null) liveSpeech.cancel();
    if (clip != null) clip.close();
    clip = null;
    activeWav = null;
    capture = null;
    liveSpeech = null;
    pending = null;
  }

  @Override
  public void onDestroy() {
    releaseSessionResources();
    if (active == this) {
      active = null;
      origin = null;
      showNotice("Dictation interrupted.");
    }
    super.onDestroy();
  }

  void act() {
    switch (state) {
      case RECORDING:
        update(State.STOPPING, "Finishing recording…");
        if (liveSpeech != null) liveSpeech.stop();
        else if (capture != null) capture.stop();
        break;
      case RETRY:
        transcribe(clip);
        break;
      case REVIEW:
        insert();
        break;
      default:
        break;
    }
  }

  private void record() {
    sessionId = SystemClock.elapsedRealtimeNanos();
    alreadyInserted = false;
    selectionMoved = false;
    activeWav = null;
    int ticket = ++session;
    recordingStart = SystemClock.elapsedRealtime();

    TranscriptionMode mode = TranscriptionMode.load(this);
    boolean hasKey = new Credentials(this).configured();
    if (mode == TranscriptionMode.LOCAL || (mode == TranscriptionMode.AUTO && !hasKey)) {
      liveSpeech = new LocalSpeech.LiveSession();
      update(
          State.RECORDING,
          mode == TranscriptionMode.LOCAL ? "●  Recording (local)" : "●  Recording");
      liveSpeech.start(
          this,
          (text, error) ->
              ui.post(
                  () -> {
                    if (ticket != session) return;
                    liveSpeech = null;
                    if (error != null) {
                      reset(error);
                      return;
                    }
                    finishTranscript(new Dictation.Result(text == null ? "" : text, false, true));
                  }));
      return;
    }

    capture = new Capture();
    update(State.RECORDING, "●  Recording");
    capture.start(
        getCacheDir(),
        (bytes, error) -> {
          java.io.File persisted = null;
          if (error == null && bytes != null) {
            try {
              AudioStore.Metadata meta = buildMetadata(Output.load(this));
              persisted = AudioStore.fromContext(this).createPendingWav(bytes, meta);
            } catch (Exception ignored) {
            }
          }
          final java.io.File savedWav = persisted;
          ui.post(
              () -> {
                if (ticket != session) {
                  if (bytes != null) bytes.close();
                  return;
                }
                capture = null;
                if (error != null) {
                  reset(error);
                  return;
                }
                activeWav = savedWav;
                transcribe(bytes);
              });
        });
  }

  private static AudioStore.Metadata buildMetadata(Output output) {
    AudioStore.Metadata meta = new AudioStore.Metadata();
    meta.delivery = output == Output.COPY ? "copy" : "insert";
    return meta;
  }

  void transcribe(Recording audio) {
    int ticket = session;
    clip = audio;
    TranscriptionMode mode = TranscriptionMode.load(this);
    update(
        State.PROCESSING,
        mode == TranscriptionMode.LOCAL ? "Transcribing locally…" : "Transcribing…");
    request =
        WORKER.submit(
            () -> {
              AudioStore store = AudioStore.fromContext(this);
              java.io.File wav = activeWav;
              try {
                if (ticket != session) return;
                if (wav == null && audio != null) {
                  wav = store.createPendingWav(audio, buildMetadata(Output.load(this)));
                  activeWav = wav;
                }
                Recording target = audio != null ? audio : Recording.fromWav(getCacheDir(), wav);
                Dictation.Result result =
                    processWithContext(
                        this,
                        target,
                        mode,
                        () -> {
                          if (ticket != session) return false;
                          ui.post(
                              () -> {
                                if (ticket == session) update(State.PROCESSING, "Cleaning up…");
                              });
                          return true;
                        },
                        () ->
                            ui.post(
                                () -> {
                                  if (ticket == session) {
                                    update(State.PROCESSING, "Using local speech…");
                                  }
                                }));
                store.archive(wav, AudioStore.keepAudio(this));
                ui.post(
                    () -> {
                      if (session != ticket) return;
                      if (clip != null) clip.close();
                      clip = null;
                      activeWav = null;
                      finishTranscript(result);
                    });
              } catch (InterruptedException interrupted) {
                // Canceled; leave pending/failed audio untouched if already saved.
              } catch (Exception e) {
                String explanation = Groq.explain(e);
                java.io.File failed = wav != null ? store.markFailed(wav, explanation) : null;
                ui.post(
                    () -> {
                      if (session == ticket) {
                        if (failed != null) activeWav = failed;
                        update(State.RETRY, explanation);
                      }
                    });
              }
            });
  }

  static Dictation.Result retrySavedWav(Context context, java.io.File wavFile) throws Exception {
    AudioStore store = AudioStore.fromContext(context);
    TranscriptionMode mode = TranscriptionMode.load(context);
    try (Recording rec = Recording.fromWav(context.getCacheDir(), wavFile)) {
      Dictation.Result result = processWithContext(context, rec, mode, () -> true, null);
      store.archive(wavFile, AudioStore.keepAudio(context));
      return result;
    } catch (InterruptedException e) {
      throw e;
    } catch (Exception e) {
      store.markFailed(wavFile, Groq.explain(e));
      throw e;
    }
  }

  private static Dictation.Result processWithContext(
      Context context,
      Recording audio,
      TranscriptionMode mode,
      Dictation.Progress progress,
      Runnable onLocalFallback)
      throws Exception {
    String key = "";
    if (mode != TranscriptionMode.LOCAL) {
      try {
        Credentials creds = new Credentials(context);
        if (creds.configured()) key = creds.read();
        else if (mode == TranscriptionMode.GROQ) {
          throw new Groq.Failure("Open Setup and save your Groq key.");
        }
      } catch (Groq.Failure f) {
        throw f;
      } catch (Exception e) {
        if (mode == TranscriptionMode.GROQ) {
          throw new Groq.Failure("Open Setup and save your Groq key again.");
        }
      }
    }
    java.io.File stateDir = new java.io.File(context.getFilesDir(), "state");
    FailureLog failureLog = new FailureLog(stateDir);
    GroqRateLimiter limiter = new GroqRateLimiter(stateDir);
    if (mode != TranscriptionMode.LOCAL && Groq.isReachable(1500)) {
      limiter.pace();
    }
    Dictation.Provider localProvider =
        new Dictation.Provider() {
          public String transcribe(String ignoredKey, byte[] wav) throws Exception {
            if (onLocalFallback != null) onLocalFallback.run();
            return LocalSpeech.transcribeWav(context, wav);
          }

          public String clean(String ignoredKey, String raw) {
            return raw;
          }
        };
    return audio.process(
        mode,
        Dictation.groq(Models.load(context), limiter, failureLog),
        localProvider,
        key,
        () -> Groq.isReachable(1500),
        failureLog,
        progress);
  }

  void finishTranscript(Dictation.Result result) {
    destination = Output.load(this);
    if (result.text.isEmpty()) {
      reset("No speech detected.");
      return;
    }
    pending = result.text;
    if (canInsert() && (result.rawOnly || (selectionMoved && destination != Output.COPY)))
      update(State.REVIEW, result.rawOnly ? "Cleanup unavailable. Use the raw transcript?"
          : "Cursor moved. Use transcript here?");
    else insert();
  }

  private boolean canInsert() {
    VoiceKeyboard keyboard = VoiceKeyboard.current;
    return origin != null && keyboard != null && origin == keyboard.target();
  }

  String reviewAction() {
    return !canInsert() || alreadyInserted ? "Copy text" : destination.action;
  }

  private void insert() {
    boolean writable = canInsert();
    boolean copy = destination != Output.INSERT || !writable;
    if (destination != Output.COPY && !alreadyInserted && writable) {
      InputConnection connection = VoiceKeyboard.current.getCurrentInputConnection();
      try {
        alreadyInserted = connection != null && connection.commitText(pending, 1);
      } catch (RuntimeException disconnected) {
        alreadyInserted = false;
      }
      if (!alreadyInserted) copy = true;
    }
    if (copy) {
      try {
        getSystemService(android.content.ClipboardManager.class)
            .setPrimaryClip(ClipData.newPlainText("Dictation", pending));
      } catch (RuntimeException unavailable) {
        destination = Output.COPY;
        update(State.REVIEW, "Clipboard unavailable. Try again or cancel.");
        return;
      }
    }
    reset(copy ? "Copied to clipboard." : "Ready to dictate");
  }
}
