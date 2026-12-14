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
    REVIEW,
    PICK_CHAT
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

  T3Client.Project pickerProject;
  java.util.List<T3Client.ThreadInfo> pickerThreads = java.util.Collections.emptyList();
  String pickerPinnedId = "";
  String pickerPinnedTitle = "";
  int pickerSecondsRemaining;
  boolean pickerTimerDisarmed;
  private Runnable pickerTickRunnable;

  float audioLevel() {
    if (state != State.RECORDING) return 0f;
    if (capture != null) return capture.level;
    if (liveSpeech != null) return liveSpeech.level;
    return 0f;
  }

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
    stopPickerTimer();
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
    pickerProject = null;
    pickerThreads = java.util.Collections.emptyList();
    pickerPinnedId = "";
    pickerPinnedTitle = "";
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
        deliverTranscript();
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
              AudioStore.Metadata meta = buildMetadata(this, Output.load(this));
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

  private static AudioStore.Metadata buildMetadata(Context context, Output output) {
    AudioStore.Metadata meta = new AudioStore.Metadata();
    T3Route t3Route = T3Route.load(context);
    Credentials creds = new Credentials(context);
    if (creds.t3Configured() && t3Route != T3Route.OFF) {
      T3Config config = new T3Config(context);
      meta.delivery = "t3";
      meta.route = t3Route == T3Route.ACTIVE ? "active" : "new";
      String selectedProject = config.selectedProjectId();
      if (!selectedProject.isEmpty()) meta.project = selectedProject;
      String pinned = config.pinnedThreadId();
      if (!pinned.isEmpty() && t3Route == T3Route.ACTIVE) meta.threadId = pinned;
    } else {
      meta.delivery = output == Output.COPY ? "copy" : "insert";
    }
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
                  wav = store.createPendingWav(audio, buildMetadata(this, Output.load(this)));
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
    AudioStore.Metadata meta = store.readMetadata(wavFile);
    TranscriptionMode mode = TranscriptionMode.load(context);
    try (Recording rec = Recording.fromWav(context.getCacheDir(), wavFile)) {
      Dictation.Result result = processWithContext(context, rec, mode, () -> true, null);
      if (result != null && !result.text.isEmpty() && "t3".equals(meta.delivery)) {
        Credentials creds = new Credentials(context);
        if (creds.t3Configured()) {
          T3Client client = new T3Client(creds.readT3Url(), creds.readT3Token());
          T3Outbox.fromContext(context)
              .deliver(
                  client,
                  new T3Config(context),
                  result.text,
                  meta.route,
                  null,
                  meta.project,
                  meta.threadId,
                  true);
        }
      }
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
    else deliverTranscript();
  }

  private boolean canInsert() {
    VoiceKeyboard keyboard = VoiceKeyboard.current;
    return origin != null && keyboard != null && origin == keyboard.target();
  }

  String reviewAction() {
    return !canInsert() || alreadyInserted ? "Copy text" : destination.action;
  }

  private void deliverTranscript() {
    Credentials creds = new Credentials(this);
    T3Route t3Route = T3Route.load(this);
    boolean t3Focused =
        VoiceKeyboard.current != null
            && VoiceKeyboard.current.isT3FocusedEditor()
            && canInsert();
    if (!creds.t3Configured() || t3Route == T3Route.OFF || t3Focused) {
      boolean copied = performLocalDelivery(false);
      if (!copied && destination == Output.COPY && !alreadyInserted) return;
      if (t3Focused && alreadyInserted) {
        reset("Inserted into T3");
      } else {
        reset(copied ? "Copied to clipboard." : "Ready to dictate");
      }
      return;
    }

    // Also keep local field/clipboard behavior available when routing to T3.
    performLocalDelivery(true);
    if (t3Route == T3Route.ACTIVE) {
      sendToT3InBackground("active", null, null);
    } else if (t3Route == T3Route.NEW_CHAT) {
      sendToT3InBackground("new", null, null);
    } else {
      openChatPicker();
    }
  }

  private boolean performLocalDelivery(boolean forceClipboardCopy) {
    boolean writable = canInsert();
    boolean copy = forceClipboardCopy || destination != Output.INSERT || !writable;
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
        if (!forceClipboardCopy) {
          destination = Output.COPY;
          update(State.REVIEW, "Clipboard unavailable. Try again or cancel.");
        }
        return false;
      }
    }
    return copy;
  }

  private void openChatPicker() {
    int ticket = session;
    update(State.PROCESSING, "Loading T3 chats…");
    request =
        WORKER.submit(
            () -> {
              try {
                Credentials creds = new Credentials(this);
                T3Client client = new T3Client(creds.readT3Url(), creds.readT3Token());
                T3Config config = new T3Config(this);
                java.util.List<T3Client.Project> projects = client.listProjects();
                T3Client.Project target = config.targetProject(projects);
                if (target == null) {
                  throw new T3Client.T3Exception("No T3 projects found.", 0, false);
                }

                java.util.List<T3Client.ThreadInfo> threads = client.listThreads(target.id);
                String pinnedId = config.pinnedThreadId();
                String pinnedTitle = config.pinnedThreadTitle();
                if (!pinnedId.isEmpty()) {
                  boolean found = false;
                  for (T3Client.ThreadInfo info : threads) {
                    if (pinnedId.equals(info.id)) {
                      pinnedTitle = info.title;
                      found = true;
                      break;
                    }
                  }
                  if (!found && !client.threadExists(pinnedId)) {
                    config.clearPinnedThread();
                    pinnedId = "";
                    pinnedTitle = "";
                  }
                }
                final String finalPinnedId = pinnedId;
                final String finalPinnedTitle = pinnedTitle;
                final int timeoutSeconds = config.pickerTimeoutSeconds();
                ui.post(
                    () -> {
                      if (session != ticket) return;
                      pickerProject = target;
                      pickerThreads = threads;
                      pickerPinnedId = finalPinnedId;
                      pickerPinnedTitle = finalPinnedTitle;
                      startPickerTimer(timeoutSeconds);
                    });
              } catch (Exception e) {
                // T3 unreachable while opening picker: save immediately to outbox without losing dictation.
                String messageText = pending;
                Credentials creds = new Credentials(this);
                T3Config config = new T3Config(this);
                java.io.File saved =
                    T3Outbox.fromContext(this)
                        .saveOutbox(
                            messageText,
                            e.getMessage(),
                            config.selectedProjectId(),
                            config.selectedProjectTitle(),
                            "new",
                            null,
                            TitleFormatter.makeDictationTitle(messageText));
                ui.post(
                    () -> {
                      if (session == ticket) {
                        reset(
                            saved != null
                                ? "T3 offline; saved to outbox & clipboard."
                                : "Copied to clipboard (T3 unavailable).");
                      }
                    });
              }
            });
  }

  private void startPickerTimer(int seconds) {
    stopPickerTimer();
    pickerTimerDisarmed = seconds <= 0;
    pickerSecondsRemaining = seconds;
    if (pickerTimerDisarmed) {
      update(State.PICK_CHAT, "Send to " + pickerProjectLabel() + " chat");
      return;
    }
    update(State.PICK_CHAT, pickerCountdownLabel(pickerSecondsRemaining));
    pickerTickRunnable =
        new Runnable() {
          @Override
          public void run() {
            if (state != State.PICK_CHAT || pickerTimerDisarmed) return;
            pickerSecondsRemaining--;
            if (pickerSecondsRemaining <= 0) {
              selectPickerChoice("new", null);
              return;
            }
            update(State.PICK_CHAT, pickerCountdownLabel(pickerSecondsRemaining));
            ui.postDelayed(this, 1000);
          }
        };
    ui.postDelayed(pickerTickRunnable, 1000);
  }

  private void stopPickerTimer() {
    if (pickerTickRunnable != null) {
      ui.removeCallbacks(pickerTickRunnable);
      pickerTickRunnable = null;
    }
  }

  private String pickerProjectLabel() {
    return pickerProject != null && !pickerProject.title.isEmpty() ? pickerProject.title : "T3";
  }

  private String pickerCountdownLabel(int seconds) {
    return "Send to " + pickerProjectLabel() + " · New chat in " + seconds + "s";
  }

  void disarmPickerTimer() {
    if (state != State.PICK_CHAT || pickerTimerDisarmed) return;
    pickerTimerDisarmed = true;
    stopPickerTimer();
    update(State.PICK_CHAT, "Choose " + pickerProjectLabel() + " chat");
  }

  void selectPickerChoice(String route, String threadId) {
    if (state != State.PICK_CHAT) return;
    stopPickerTimer();
    if ("skip".equals(route)) {
      reset(alreadyInserted ? "Inserted locally (skipped T3)." : "Copied to clipboard.");
      return;
    }
    if ("active".equals(route) && threadId != null) {
      String title = "";
      if (threadId.equals(pickerPinnedId)) {
        title = pickerPinnedTitle;
      } else {
        for (T3Client.ThreadInfo info : pickerThreads) {
          if (threadId.equals(info.id)) {
            title = info.title;
            break;
          }
        }
      }
      new T3Config(this).setPinnedThread(threadId, title);
    }
    String projectId = pickerProject != null ? pickerProject.id : null;
    sendToT3InBackground(route, projectId, threadId);
  }

  private void sendToT3InBackground(String route, String projectId, String threadId) {
    int ticket = session;
    String messageText = pending;
    update(State.PROCESSING, "Sending to T3…");
    request =
        WORKER.submit(
            () -> {
              T3Outbox.SendOutcome outcome;
              try {
                Credentials creds = new Credentials(this);
                T3Client client = new T3Client(creds.readT3Url(), creds.readT3Token());
                outcome =
                    T3Outbox.fromContext(this)
                        .deliver(
                            client,
                            new T3Config(this),
                            messageText,
                            route,
                            null,
                            projectId,
                            threadId,
                            true);
              } catch (Exception e) {
                T3Config config = new T3Config(this);
                java.io.File saved =
                    T3Outbox.fromContext(this)
                        .saveOutbox(
                            messageText,
                            e.getMessage(),
                            projectId != null ? projectId : config.selectedProjectId(),
                            config.selectedProjectTitle(),
                            route,
                            threadId,
                            TitleFormatter.makeDictationTitle(messageText));
                outcome =
                    new T3Outbox.SendOutcome(
                        false, null, null, false, saved, e.getMessage());
              }
              final T3Outbox.SendOutcome finalOutcome = outcome;
              ui.post(
                  () -> {
                    if (session == ticket) reset(formatOutcomeNotice(finalOutcome));
                  });
            });
  }

  private static String formatOutcomeNotice(T3Outbox.SendOutcome outcome) {
    if (outcome == null) return "Ready to dictate";
    if (outcome.delivered) {
      String proj =
          outcome.projectTitle != null && !outcome.projectTitle.isEmpty()
              ? outcome.projectTitle
              : "T3";
      return outcome.createdNew
          ? "Sent to " + proj + " (new chat)"
          : "Sent to " + proj + " (active chat)";
    }
    return outcome.outboxFile != null
        ? "T3 unavailable; saved to outbox & clipboard."
        : "Copied to clipboard (T3 failed).";
  }
}
