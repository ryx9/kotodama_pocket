package app.kotodama.pocket;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;

public final class Setup extends Activity {
  private Credentials credentials;
  private EditText key, t3Url, t3Token;
  private TextView status, t3Status;
  private Button save, retryFailed, clearArchive, t3Save, t3ProjectBtn, t3ChatBtn, t3OutboxBtn;
  private int generation, t3Generation;
  private LinearLayout page;

  private int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  private GradientDrawable surface(int color, int radius) {
    GradientDrawable drawable = new GradientDrawable();
    drawable.setCornerRadius(dp(radius));
    drawable.setColor(color);
    return drawable;
  }

  private int tinted(float amount) {
    int paper = Appearance.paper(this), accent = Appearance.accent(this);
    return android.graphics.Color.rgb(
        Math.round(
            android.graphics.Color.red(paper) * (1 - amount)
                + android.graphics.Color.red(accent) * amount),
        Math.round(
            android.graphics.Color.green(paper) * (1 - amount)
                + android.graphics.Color.green(accent) * amount),
        Math.round(
            android.graphics.Color.blue(paper) * (1 - amount)
                + android.graphics.Color.blue(accent) * amount));
  }

  private void roundedField(EditText field) {
    StateListDrawable states = new StateListDrawable();
    GradientDrawable focused = surface(tinted(.06f), 16);
    focused.setStroke(dp(2), Appearance.accent(this));
    states.addState(new int[] {android.R.attr.state_focused}, focused);
    GradientDrawable idle = surface(tinted(.06f), 16);
    idle.setStroke(dp(1), tinted(.35f));
    states.addState(new int[] {}, idle);
    field.setBackground(states);
    field.setMinHeight(dp(52));
    field.setPadding(dp(16), dp(10), dp(16), dp(10));
  }

  private void showDialog(AlertDialog dialog) {
    dialog.show();
    dialog
        .getWindow()
        .setBackgroundDrawable(
            new android.graphics.drawable.InsetDrawable(
                surface(Appearance.paper(this), 24), dp(14)));
  }

  private TextView label(String text, int size) {
    TextView view = new TextView(this);
    view.setTextColor(Appearance.ink(this));
    view.setTextSize(size);
    view.setText(text);
    view.setPadding(0, dp(size == 22 ? 22 : 6), 0, dp(8));
    if (size == 22) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    page.addView(view);
    return view;
  }

  private Button button(String name, Runnable click) {
    Button view = new Button(this);
    view.setAllCaps(false);
    view.setText(name);
    view.setOnClickListener(v -> click.run());
    view.setTextColor(Appearance.ink(this));
    view.setMinHeight(dp(50));
    view.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
    view.setPadding(dp(18), dp(8), dp(18), dp(8));
    view.setStateListAnimator(null);
    view.setBackground(
        new RippleDrawable(ColorStateList.valueOf(tinted(.32f)), surface(tinted(.12f), 17), null));
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.bottomMargin = dp(6);
    page.addView(view, params);
    return view;
  }

  @Override
  public void onCreate(Bundle state) {
    setTheme(Appearance.style(this));
    super.onCreate(state);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    credentials = new Credentials(this);
    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(Appearance.paper(this));
    scroll.setOnApplyWindowInsetsListener(
        (v, i) -> {
          v.setPadding(
              i.getSystemWindowInsetLeft(),
              i.getSystemWindowInsetTop(),
              i.getSystemWindowInsetRight(),
              i.getSystemWindowInsetBottom());
          return i.consumeSystemWindowInsets();
        });
    page = new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    page.setPadding(dp(22), dp(16), dp(22), dp(24));
    page.setFocusableInTouchMode(true);
    scroll.addView(page);
    setContentView(scroll);
    TextView title = label("Kotodama Pocket", 32);
    title.setTypeface(Typeface.SERIF);
    title.setPadding(0, dp(8), 0, dp(18));
    android.graphics.drawable.Drawable wave = getDrawable(R.drawable.soundmark);
    wave.setTint(Appearance.accent(this));
    title.setCompoundDrawablesRelativeWithIntrinsicBounds(wave, null, null, null);
    title.setCompoundDrawablePadding(dp(10));
    button(
        "Theme · " + Appearance.OPTIONS[Appearance.mode(this)],
        () ->
            showDialog(
                new android.app.AlertDialog.Builder(this)
                    .setTitle("Appearance")
                    .setSingleChoiceItems(
                        Appearance.OPTIONS,
                        Appearance.mode(this),
                        (dialog, which) -> {
                          Appearance.select(this, which);
                          dialog.dismiss();
                          recreate();
                        })
                    .setNegativeButton("Cancel", null)
                    .create()));
    if (android.os.Build.VERSION.SDK_INT >= 31) {
      Switch colors = new Switch(this);
      colors.setText("Use device colors");
      colors.setMinHeight(dp(48));
      colors.setChecked(Appearance.dynamic(this));
      colors.setOnCheckedChangeListener(
          (v, checked) -> {
            getSharedPreferences("display", 0).edit().putBoolean("dynamic", checked).apply();
            recreate();
          });
      colors.setBackground(surface(tinted(.08f), 17));
      colors.setPadding(dp(18), 0, dp(16), 0);
      LinearLayout.LayoutParams switchParams = new LinearLayout.LayoutParams(-1, -2);
      switchParams.bottomMargin = dp(6);
      page.addView(colors, switchParams);
    }
    Button destination = button("Dictation output · " + Output.load(this).label, () -> {});
    destination.setOnClickListener(
        v -> {
          Output[] modes = Output.values();
          String[] labels = new String[modes.length];
          for (int i = 0; i < modes.length; i++) labels[i] = modes[i].label;
          showDialog(
              new android.app.AlertDialog.Builder(this)
                  .setTitle("Dictation output")
                  .setSingleChoiceItems(
                      labels,
                      Output.load(this).ordinal(),
                      (dialog, index) -> {
                        modes[index].save(this);
                        destination.setText("Dictation output · " + modes[index].label);
                        dialog.dismiss();
                      })
                  .create());
        });
    Button transcriptionMode =
        button("Transcription mode · " + TranscriptionMode.load(this).label, () -> {});
    transcriptionMode.setOnClickListener(
        v -> {
          TranscriptionMode[] modes = TranscriptionMode.values();
          String[] labels = new String[modes.length];
          for (int i = 0; i < modes.length; i++) labels[i] = modes[i].label;
          showDialog(
              new android.app.AlertDialog.Builder(this)
                  .setTitle("Transcription mode")
                  .setSingleChoiceItems(
                      labels,
                      TranscriptionMode.load(this).ordinal(),
                      (dialog, index) -> {
                        modes[index].save(this);
                        transcriptionMode.setText("Transcription mode · " + modes[index].label);
                        dialog.dismiss();
                      })
                  .create());
        });
    label("Connect Groq", 22);
    label(
        "Your recording goes to Groq for transcription. Groq also cleans up the wording. Usage"
            + " counts against your account.",
        16);
    key = new EditText(this);
    key.setSingleLine();
    key.setInputType(129);
    key.setSaveEnabled(false);
    key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    key.setHint("Groq API key");
    roundedField(key);
    page.addView(key);
    status =
        label(
            credentials.configured() ? "Key saved on this device." : "Enter your own API key.", 15);
    status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    save = button("Test and save key", this::connect);
    save.setGravity(Gravity.CENTER);
    save.setTextColor(Appearance.dark(this) ? 0xff101713 : 0xffffffff);
    save.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(tinted(.5f)), surface(Appearance.accent(this), 25), null));
    button(
        "Get a Groq key",
        () -> {
          try {
            startActivity(
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://console.groq.com/keys")));
          } catch (ActivityNotFoundException e) {
            status.setText(R.string.get_key_browser);
          }
        });
    button(
        "Forget saved key",
        () -> {
          generation++;
          boolean removed = credentials.clear();
          key.setText("");
          save.setEnabled(true);
          status.setText(removed ? R.string.key_removed : R.string.remove_failed);
        });
    button("Choose models", this::chooseModels);
    label("Audio & reliability", 22);
    Switch keepAudio = new Switch(this);
    keepAudio.setText("Keep source audio after success");
    keepAudio.setMinHeight(dp(48));
    keepAudio.setChecked(AudioStore.keepAudio(this));
    keepAudio.setOnCheckedChangeListener(
        (v, checked) -> AudioStore.setKeepAudio(this, checked));
    keepAudio.setBackground(surface(tinted(.08f), 17));
    keepAudio.setPadding(dp(18), 0, dp(16), 0);
    LinearLayout.LayoutParams keepParams = new LinearLayout.LayoutParams(-1, -2);
    keepParams.bottomMargin = dp(6);
    page.addView(keepAudio, keepParams);
    retryFailed = button("Retry failed dictations", this::retryFailedDictations);
    clearArchive = button("Clear archived audio", this::clearArchivedAudio);
    button("View failure log", this::viewFailureLog);

    label("Connect T3 Code", 22);
    label(
        "Optional: pair with a remote T3 Code server (Tailscale or LAN) to send dictations as"
            + " tasks (`VN:`).",
        16);
    t3Url = new EditText(this);
    t3Url.setSingleLine();
    t3Url.setHint("T3 server URL or t3 pair link");
    t3Url.setText(credentials.readT3Url());
    roundedField(t3Url);
    LinearLayout.LayoutParams t3UrlParams = new LinearLayout.LayoutParams(-1, -2);
    t3UrlParams.bottomMargin = dp(6);
    page.addView(t3Url, t3UrlParams);
    t3Token = new EditText(this);
    t3Token.setSingleLine();
    t3Token.setInputType(129);
    t3Token.setSaveEnabled(false);
    t3Token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    t3Token.setHint("Pairing or bearer token (optional if in URL)");
    roundedField(t3Token);
    page.addView(t3Token);
    t3Status = label("", 15);
    t3Status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    t3Save = button("Test and connect T3", this::connectT3);
    t3Save.setGravity(Gravity.CENTER);
    t3Save.setTextColor(Appearance.dark(this) ? 0xff101713 : 0xffffffff);
    t3Save.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(tinted(.5f)), surface(Appearance.accent(this), 25), null));
    button("Disconnect T3", this::disconnectT3);
    Button t3RouteBtn = button("T3 routing · " + T3Route.load(this).label, () -> {});
    t3RouteBtn.setOnClickListener(
        v -> {
          T3Route[] routes = T3Route.values();
          String[] labels = new String[routes.length];
          for (int i = 0; i < routes.length; i++) labels[i] = routes[i].label;
          showDialog(
              new AlertDialog.Builder(this)
                  .setTitle("T3 routing")
                  .setSingleChoiceItems(
                      labels,
                      T3Route.load(this).ordinal(),
                      (dialog, index) -> {
                        routes[index].save(this);
                        t3RouteBtn.setText("T3 routing · " + routes[index].label);
                        dialog.dismiss();
                      })
                  .create());
        });
    t3ProjectBtn = button("T3 project", this::chooseT3Project);
    t3ChatBtn = button("Kotodama pinned chat", this::chooseT3Chat);
    button("T3 model & picker timer", this::configureT3Options);
    t3OutboxBtn = button("Retry T3 outbox", this::retryT3Outbox);
    refreshAudioButtons();

    label("Set up dictation", 22);
    button(
        "Allow microphone",
        () -> {
          if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
              == PackageManager.PERMISSION_GRANTED) toast("Microphone access is enabled.");
          else requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
        });
    if (android.os.Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
      button("Allow recording notifications",
          () -> requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 2));
    button(
        "Enable voice keyboard",
        () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
    label("Try it here. Tap the field, switch keyboards, then choose Kotodama Pocket.", 16);
    EditText sample = new EditText(this);
    sample.setHint("Try dictation");
    roundedField(sample);
    page.addView(sample);
    button(
        "Choose keyboard",
        () -> getSystemService(InputMethodManager.class).showInputMethodPicker());
  }

  @Override
  protected void onResume() {
    super.onResume();
    refreshAudioButtons();
  }

  private void refreshAudioButtons() {
    AudioStore store = AudioStore.fromContext(this);
    int waiting = store.countWaitingRetry();
    int archived = store.listArchived().size();
    if (retryFailed != null) {
      retryFailed.setText(
          waiting == 0
              ? "Retry failed dictations (none)"
              : "Retry failed dictations (" + waiting + ")");
    }
    if (clearArchive != null) {
      clearArchive.setText(
          archived == 0
              ? "Clear archived audio (none)"
              : "Clear archived audio (" + archived + ")");
    }
    refreshT3Ui();
  }

  private void refreshT3Ui() {
    T3Config config = new T3Config(this);
    if (t3Status != null) {
      if (credentials.t3Configured()) {
        t3Status.setText("Connected to " + credentials.readT3Url());
      } else {
        t3Status.setText("Not paired. Captures stay in your field or clipboard.");
      }
    }
    if (t3ProjectBtn != null) {
      t3ProjectBtn.setText("T3 project · " + config.targetSummary());
    }
    if (t3ChatBtn != null) {
      String pinnedTitle = config.pinnedThreadTitle();
      String pinnedId = config.pinnedThreadId();
      String summary =
          pinnedId.isEmpty()
              ? "Auto / new chat"
              : (!pinnedTitle.isEmpty()
                  ? pinnedTitle
                  : pinnedId.substring(0, Math.min(8, pinnedId.length())));
      t3ChatBtn.setText("Kotodama pinned chat · " + summary);
    }
    if (t3OutboxBtn != null) {
      int outboxCount = T3Outbox.fromContext(this).count();
      t3OutboxBtn.setText(
          outboxCount == 0 ? "Retry T3 outbox (empty)" : "Retry T3 outbox (" + outboxCount + ")");
    }
  }

  private void connectT3() {
    String urlText = t3Url.getText().toString().trim();
    String tokenText = t3Token.getText().toString().trim();
    T3Client.PairingInput parsed;
    try {
      parsed = T3Client.parsePairingInput(urlText, tokenText);
    } catch (T3Client.T3Exception e) {
      t3Status.setText(e.getMessage());
      return;
    }
    int attempt = ++t3Generation;
    t3Save.setEnabled(false);
    t3Status.setText("Connecting to T3 Code…");
    new Thread(
            () -> {
              try {
                String bearer =
                    !parsed.bootstrapToken.isEmpty()
                        ? T3Client.exchangeBootstrapToken(
                            parsed.baseUrl, parsed.bootstrapToken, null)
                        : parsed.accessToken;
                T3Client client = new T3Client(parsed.baseUrl, bearer);
                client.testConnection();
                runOnUiThread(
                    () -> {
                      if (attempt != t3Generation || isDestroyed()) return;
                      try {
                        credentials.saveT3(parsed.baseUrl, bearer);
                        t3Url.setText(parsed.baseUrl);
                        t3Token.setText("");
                        refreshT3Ui();
                        toast("T3 Code connected.");
                      } catch (Exception e) {
                        t3Status.setText(R.string.storage_failed);
                      }
                      t3Save.setEnabled(true);
                    });
              } catch (Exception e) {
                runOnUiThread(
                    () -> {
                      if (attempt == t3Generation && !isDestroyed()) {
                        t3Status.setText(
                            e.getMessage() != null ? e.getMessage() : "Could not reach T3 server.");
                        t3Save.setEnabled(true);
                      }
                    });
              }
            },
            "T3 connection test")
        .start();
  }

  private void disconnectT3() {
    t3Generation++;
    credentials.clearT3();
    new T3Config(this).clearPinnedThread();
    t3Url.setText("");
    t3Token.setText("");
    t3Save.setEnabled(true);
    refreshT3Ui();
    toast("T3 Code disconnected.");
  }

  private void chooseT3Project() {
    if (!credentials.t3Configured()) {
      toast("Connect your T3 Code server first.");
      return;
    }
    toast("Loading T3 projects…");
    DictationService.WORKER.submit(
        () -> {
          try {
            T3Client client = new T3Client(credentials.readT3Url(), credentials.readT3Token());
            java.util.List<T3Client.Project> projects = client.listProjects();
            runOnUiThread(
                () -> {
                  if (isDestroyed()) return;
                  T3Config config = new T3Config(this);
                  String[] labels = new String[projects.size() + 1];
                  labels[0] = "★ Use latest active project";
                  int checked = 0;
                  String selectedId = config.selectedProjectId();
                  for (int i = 0; i < projects.size(); i++) {
                    T3Client.Project p = projects.get(i);
                    String tag = T3Config.isKotodamaProject(p) ? " (Kotodama)" : " (new chats only)";
                    labels[i + 1] = p.title + tag;
                    if (selectedId.equals(p.id)) checked = i + 1;
                  }
                  showDialog(
                      new AlertDialog.Builder(this)
                          .setTitle("T3 target project")
                          .setSingleChoiceItems(
                              labels,
                              checked,
                              (dialog, index) -> {
                                if (index == 0) {
                                  config.useLatestProject();
                                  toast("Using latest T3 project.");
                                } else {
                                  T3Client.Project chosen = projects.get(index - 1);
                                  config.selectProject(chosen);
                                  if (!T3Config.isKotodamaProject(chosen)) {
                                    toast(
                                        "External T3 project: dictations will always start a new"
                                            + " chat.");
                                  }
                                }
                                refreshT3Ui();
                                dialog.dismiss();
                              })
                          .setNegativeButton("Cancel", null)
                          .create());
                });
          } catch (Exception e) {
            runOnUiThread(
                () -> {
                  if (!isDestroyed()) {
                    toast(e.getMessage() != null ? e.getMessage() : "Could not list T3 projects.");
                  }
                });
          }
        });
  }

  private void chooseT3Chat() {
    if (!credentials.t3Configured()) {
      toast("Connect your T3 Code server first.");
      return;
    }
    toast("Loading Kotodama chats…");
    DictationService.WORKER.submit(
        () -> {
          try {
            T3Client client = new T3Client(credentials.readT3Url(), credentials.readT3Token());
            T3Config config = new T3Config(this);
            java.util.List<T3Client.Project> projects = client.listProjects();
            T3Client.Project target = config.targetProject(projects);
            if (target == null) throw new T3Client.T3Exception("No T3 projects found.", 0, false);
            if (!T3Config.isKotodamaProject(target)) {
              runOnUiThread(
                  () -> {
                    if (!isDestroyed()) {
                      toast(
                          "Selected project is external; existing chats can only be pinned in"
                              + " Kotodama.");
                    }
                  });
              return;
            }
            java.util.List<T3Client.ThreadInfo> threads = client.listThreads(target.id);
            runOnUiThread(
                () -> {
                  if (isDestroyed()) return;
                  String[] labels = new String[threads.size() + 1];
                  labels[0] = "+ Unpin (start/pick fresh chat)";
                  int checked = 0;
                  String pinned = config.pinnedThreadId();
                  for (int i = 0; i < threads.size(); i++) {
                    T3Client.ThreadInfo t = threads.get(i);
                    labels[i + 1] = t.title;
                    if (pinned.equals(t.id)) checked = i + 1;
                  }
                  showDialog(
                      new AlertDialog.Builder(this)
                          .setTitle("Pin Kotodama T3 chat")
                          .setSingleChoiceItems(
                              labels,
                              checked,
                              (dialog, index) -> {
                                if (index == 0) {
                                  config.clearPinnedThread();
                                } else {
                                  T3Client.ThreadInfo chosen = threads.get(index - 1);
                                  config.setPinnedThread(chosen.id, chosen.title);
                                }
                                refreshT3Ui();
                                dialog.dismiss();
                              })
                          .setNegativeButton("Cancel", null)
                          .create());
                });
          } catch (Exception e) {
            runOnUiThread(
                () -> {
                  if (!isDestroyed()) {
                    toast(e.getMessage() != null ? e.getMessage() : "Could not load T3 chats.");
                  }
                });
          }
        });
  }

  private void configureT3Options() {
    T3Config config = new T3Config(this);
    LinearLayout form = new LinearLayout(this);
    form.setPadding(dp(18), 0, dp(18), 0);
    form.setOrientation(LinearLayout.VERTICAL);
    EditText providerField =
        modelField(form, "Provider override (Kotodama default: antigravity)", config.overrideProvider());
    EditText modelField =
        modelField(form, "Model override (Kotodama default: gemini-4-neon)", config.overrideModel());
    EditText timeoutField =
        modelField(
            form,
            "Chat picker auto-new countdown (seconds, 0 = manual)",
            String.valueOf(config.pickerTimeoutSeconds()));
    timeoutField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("T3 model & picker")
            .setView(form)
            .setPositiveButton("Save", null)
            .setNeutralButton(
                "Reset defaults",
                (d, w) -> {
                  config.setModelOverride("", "");
                  config.setPickerTimeoutSeconds(T3Config.DEFAULT_PICKER_TIMEOUT_SECONDS);
                })
            .setNegativeButton("Cancel", null)
            .create();
    showDialog(dialog);
    dialog
        .getButton(-1)
        .setOnClickListener(
            v -> {
              config.setModelOverride(
                  providerField.getText().toString(), modelField.getText().toString());
              String rawSec = timeoutField.getText().toString().trim();
              try {
                int sec = rawSec.isEmpty() ? T3Config.DEFAULT_PICKER_TIMEOUT_SECONDS : Integer.parseInt(rawSec);
                config.setPickerTimeoutSeconds(Math.max(0, Math.min(60, sec)));
              } catch (NumberFormatException ignored) {
                toast("Enter a valid number of seconds.");
                return;
              }
              dialog.dismiss();
            });
  }

  private void retryT3Outbox() {
    if (!credentials.t3Configured()) {
      toast("Connect your T3 Code server first.");
      return;
    }
    T3Outbox outbox = T3Outbox.fromContext(this);
    if (outbox.count() == 0) {
      toast("T3 outbox is empty.");
      return;
    }
    t3OutboxBtn.setEnabled(false);
    t3OutboxBtn.setText("Sending outbox…");
    DictationService.WORKER.submit(
        () -> {
          T3Outbox.RetryResult result;
          try {
            T3Client client = new T3Client(credentials.readT3Url(), credentials.readT3Token());
            result = outbox.retryAll(client, new T3Config(this));
          } catch (Exception e) {
            result = new T3Outbox.RetryResult(0, outbox.count(), e.getMessage());
          }
          final T3Outbox.RetryResult res = result;
          runOnUiThread(
              () -> {
                if (isDestroyed()) return;
                t3OutboxBtn.setEnabled(true);
                refreshT3Ui();
                StringBuilder msg = new StringBuilder("Sent to T3: ").append(res.sent);
                if (res.failed > 0) msg.append("\nStill pending: ").append(res.failed);
                if (res.lastError != null) msg.append("\nLast error: ").append(res.lastError);
                showDialog(
                    new AlertDialog.Builder(this)
                        .setTitle("T3 outbox")
                        .setMessage(msg.toString())
                        .setPositiveButton("OK", null)
                        .create());
              });
        });
  }

  private void clearArchivedAudio() {
    int removed = AudioStore.fromContext(this).clearArchive();
    refreshAudioButtons();
    toast(removed == 0 ? "No archived audio." : "Removed " + removed + " archived clip(s).");
  }

  private void retryFailedDictations() {
    AudioStore store = AudioStore.fromContext(this);
    java.util.List<java.io.File> queue = new java.util.ArrayList<>();
    queue.addAll(store.listFailed());
    queue.addAll(store.listPending());
    if (queue.isEmpty()) {
      toast("No failed dictations waiting.");
      return;
    }
    retryFailed.setEnabled(false);
    retryFailed.setText("Retrying " + queue.size() + " clip(s)…");
    DictationService.WORKER.submit(
        () -> {
          int recovered = 0;
          int failed = 0;
          StringBuilder transcripts = new StringBuilder();
          String lastError = null;
          for (java.io.File wav : queue) {
            try {
              Dictation.Result result = DictationService.retrySavedWav(this, wav);
              if (result != null && !result.text.isEmpty()) {
                if (transcripts.length() > 0) transcripts.append("\n\n");
                transcripts.append(result.text);
              }
              recovered++;
            } catch (Exception e) {
              failed++;
              lastError = Groq.explain(e);
            }
          }
          final int okCount = recovered;
          final int errCount = failed;
          final String errText = lastError;
          final String combined = transcripts.toString();
          runOnUiThread(
              () -> {
                if (isDestroyed()) return;
                retryFailed.setEnabled(true);
                refreshAudioButtons();
                if (!combined.isEmpty()) {
                  try {
                    getSystemService(ClipboardManager.class)
                        .setPrimaryClip(ClipData.newPlainText("Dictation", combined));
                  } catch (RuntimeException ignored) {
                  }
                }
                StringBuilder summary = new StringBuilder();
                summary.append("Recovered: ").append(okCount);
                if (errCount > 0) summary.append("\nStill failing: ").append(errCount);
                if (errText != null) summary.append("\nLast error: ").append(errText);
                if (!combined.isEmpty()) summary.append("\n\nCopied recovered text to clipboard.");
                showDialog(
                    new AlertDialog.Builder(this)
                        .setTitle("Retry dictations")
                        .setMessage(summary.toString())
                        .setPositiveButton("OK", null)
                        .create());
              });
        });
  }

  private void viewFailureLog() {
    FailureLog log = new FailureLog(new java.io.File(getFilesDir(), "state"));
    java.util.List<org.json.JSONObject> entries = log.readRecent(20);
    String message;
    if (entries.isEmpty()) {
      message = "No recorded failures.";
    } else {
      StringBuilder sb = new StringBuilder();
      for (int i = entries.size() - 1; i >= 0; i--) {
        if (sb.length() > 0) sb.append("\n\n");
        sb.append(formatFailureObject(entries.get(i)));
      }
      message = sb.toString();
    }
    showDialog(
        new AlertDialog.Builder(this)
            .setTitle("Failure log")
            .setMessage(message)
            .setNeutralButton(
                "Clear log",
                (d, w) -> {
                  log.clear();
                  toast("Failure log cleared.");
                })
            .setPositiveButton("Close", null)
            .create());
  }

  private static String formatFailureObject(org.json.JSONObject obj) {
    String ts = obj.optString("time", "?");
    String phase = obj.optString("phase", "?");
    String title = obj.optString("title", "");
    String detail = obj.optString("detail", "");
    String msg = obj.optString("message", "");
    String body = !title.isEmpty() ? (title + (detail.isEmpty() ? "" : ": " + detail)) : msg;
    return ts + " [" + phase + "] " + body;
  }

  private void chooseModels() {
    Models active = Models.load(this);
    LinearLayout form = new LinearLayout(this);
    form.setPadding(dp(18), 0, dp(18), 0);
    form.setOrientation(LinearLayout.VERTICAL);
    EditText speech = modelField(form, "Speech-to-text model", active.speech);
    EditText cleanup = modelField(form, "Cleanup model", active.cleanup);
    android.app.AlertDialog dialog =
        new android.app.AlertDialog.Builder(this)
            .setTitle("Groq models")
            .setView(form)
            .setPositiveButton("Save", null)
            .setNeutralButton("Use defaults", (d, w) -> new Models("", "").save(this))
            .setNegativeButton("Cancel", null)
            .create();
    showDialog(dialog);
    dialog
        .getButton(-1)
        .setOnClickListener(
            v -> {
              Models chosen = new Models(speech.getText().toString(), cleanup.getText().toString());
              if (!chosen.speech.matches("[a-zA-Z0-9._:/-]{1,160}")
                  || !chosen.cleanup.matches("[a-zA-Z0-9._:/-]{1,160}")) {
                toast("Enter a valid Groq model ID.");
                return;
              }
              chosen.save(this);
              dialog.dismiss();
            });
  }

  private EditText modelField(LinearLayout form, String title, String value) {
    TextView name = new TextView(this);
    name.setText(title);
    form.addView(name);
    EditText field = new EditText(this);
    field.setSingleLine();
    field.setText(value);
    field.setContentDescription(title);
    roundedField(field);
    form.addView(field);
    return field;
  }

  private void toast(String text) {
    Toast.makeText(this, text, Toast.LENGTH_LONG).show();
  }

  @Override
  public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(request, permissions, results);
    if (request != 1) return;
    toast(
        results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED
            ? "Microphone enabled."
            : "Enable Microphone in Android Settings → Apps → Kotodama Pocket → Permissions.");
  }

  private void connect() {
    String token = key.getText().toString().trim();
    if (token.isEmpty()) {
      status.setText(R.string.enter_key);
      return;
    }
    int attempt = ++generation;
    save.setEnabled(false);
    status.setText(R.string.checking_key);
    new Thread(
            () -> {
              try {
                Groq.check(token);
                runOnUiThread(
                    () -> {
                      if (attempt != generation || isDestroyed()) return;
                      try {
                        credentials.save(token);
                        key.setText("");
                        status.setText(R.string.connected);
                      } catch (Exception e) {
                        status.setText(R.string.storage_failed);
                      }
                      save.setEnabled(true);
                    });
              } catch (Exception e) {
                runOnUiThread(
                    () -> {
                      if (attempt == generation && !isDestroyed()) {
                        status.setText(Groq.explain(e));
                        save.setEnabled(true);
                      }
                    });
              }
            },
            "Pocket connection test")
        .start();
  }
}
