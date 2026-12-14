package app.kotodama.pocket;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class Setup extends Activity {
  private Credentials credentials;
  private EditText key, t3Url, t3Token;
  private TextView status, t3Status;
  private TextView readinessBadge, groqBadge, t3Badge;
  private TextView micStatusPill, imeStatusPill, engineStatusPill;
  private Button notifBtn,
      save,
      retryFailed,
      clearArchive,
      t3Save,
      t3Disconnect,
      t3ProjectBtn,
      t3ChatBtn,
      t3OutboxBtn;
  private int generation, t3Generation;
  private LinearLayout page;

  private int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  private GradientDrawable roundedRect(int fill, int stroke, int strokeDp, int radiusDp) {
    GradientDrawable d = new GradientDrawable();
    d.setCornerRadius(dp(radiusDp));
    d.setColor(fill);
    if (stroke != 0 && strokeDp > 0) d.setStroke(Math.max(1, dp(strokeDp)), stroke);
    return d;
  }

  private void roundedField(EditText field) {
    StateListDrawable states = new StateListDrawable();
    GradientDrawable focused =
        roundedRect(Appearance.surfaceAlt(this), Appearance.accent(this), 2, 15);
    states.addState(new int[] {android.R.attr.state_focused}, focused);
    GradientDrawable idle =
        roundedRect(Appearance.surfaceAlt(this), Appearance.border(this), 1, 15);
    states.addState(new int[] {}, idle);
    field.setBackground(states);
    field.setTextColor(Appearance.ink(this));
    field.setHintTextColor(Appearance.inkMuted(this));
    field.setTextSize(15);
    field.setMinHeight(dp(50));
    field.setPadding(dp(14), dp(10), dp(14), dp(10));
  }

  private void showDialog(AlertDialog dialog) {
    dialog.show();
    if (dialog.getWindow() != null) {
      dialog
          .getWindow()
          .setBackgroundDrawable(
              new InsetDrawable(
                  roundedRect(Appearance.surface(this), Appearance.border(this), 1, 24), dp(14)));
    }
  }

  private LinearLayout card(LinearLayout parent) {
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(16), dp(16), dp(16), dp(14));
    box.setBackground(
        roundedRect(Appearance.surface(this), Appearance.border(this), 1, 22));
    box.setElevation(dp(1));
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.bottomMargin = dp(14);
    parent.addView(box, params);
    return box;
  }

  private TextView cardHeader(LinearLayout card, String title, TextView badgeOut) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    TextView heading = new TextView(this);
    heading.setText(title);
    heading.setTextColor(Appearance.ink(this));
    heading.setTextSize(19);
    heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    row.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
    if (badgeOut != null) {
      LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
      bp.setMarginStart(dp(8));
      row.addView(badgeOut, bp);
    }
    LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
    rp.bottomMargin = dp(4);
    card.addView(row, rp);
    return heading;
  }

  private TextView pillBadge(String text) {
    TextView tv = new TextView(this);
    tv.setText(text);
    tv.setTextSize(11);
    tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    tv.setPadding(dp(10), dp(4), dp(10), dp(4));
    tv.setSingleLine(true);
    return tv;
  }

  private void styleBadge(TextView badge, String text, int fill, int textColor) {
    if (badge == null) return;
    badge.setText(text);
    badge.setTextColor(textColor);
    badge.setBackground(roundedRect(fill, Appearance.withAlpha(textColor, 72), 1, 999));
  }

  private TextView subtitle(LinearLayout parent, String text) {
    TextView view = new TextView(this);
    view.setTextColor(Appearance.inkMuted(this));
    view.setTextSize(14);
    view.setLineSpacing(dp(2), 1f);
    view.setText(text);
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.bottomMargin = dp(12);
    parent.addView(view, params);
    return view;
  }

  private TextView statusNote(LinearLayout parent, String text) {
    TextView view = new TextView(this);
    view.setTextColor(Appearance.inkMuted(this));
    view.setTextSize(13);
    view.setText(text);
    view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.topMargin = dp(8);
    params.bottomMargin = dp(10);
    parent.addView(view, params);
    return view;
  }

  private Button primaryButton(LinearLayout parent, String name, Runnable click) {
    Button view = new Button(this);
    view.setAllCaps(false);
    view.setText(name);
    view.setOnClickListener(
        v -> {
          v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
          click.run();
        });
    view.setTextColor(Appearance.onAccent(this));
    view.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    view.setTextSize(15);
    view.setMinHeight(dp(50));
    view.setGravity(Gravity.CENTER);
    view.setPadding(dp(18), dp(8), dp(18), dp(8));
    view.setStateListAnimator(null);
    view.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(Appearance.withAlpha(0xffffffff, 64)),
            roundedRect(Appearance.accent(this), 0, 0, 16),
            null));
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.bottomMargin = dp(8);
    parent.addView(view, params);
    return view;
  }

  private Button tonalButton(LinearLayout parent, String name, int iconRes, Runnable click) {
    Button view = new Button(this);
    view.setAllCaps(false);
    view.setText(name);
    view.setSingleLine(true);
    view.setEllipsize(TextUtils.TruncateAt.END);
    view.setOnClickListener(
        v -> {
          v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
          click.run();
        });
    view.setTextColor(Appearance.ink(this));
    view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    view.setTextSize(14);
    view.setMinHeight(dp(46));
    view.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
    view.setPadding(dp(14), dp(8), dp(14), dp(8));
    view.setStateListAnimator(null);
    view.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(Appearance.accentSoft(this)),
            roundedRect(Appearance.surfaceAlt(this), Appearance.border(this), 1, 14),
            null));
    if (iconRes != 0) {
      Drawable d = getDrawable(iconRes);
      if (d != null) {
        d = d.mutate();
        d.setBounds(0, 0, dp(17), dp(17));
        d.setTint(Appearance.accent(this));
        view.setCompoundDrawablesRelative(d, null, null, null);
        view.setCompoundDrawablePadding(dp(8));
      }
    }
    LinearLayout.LayoutParams params;
    if (parent.getOrientation() == LinearLayout.HORIZONTAL) {
      params = new LinearLayout.LayoutParams(0, -2, 1f);
      if (parent.getChildCount() > 0) params.setMarginStart(dp(8));
      view.setGravity(Gravity.CENTER);
    } else {
      params = new LinearLayout.LayoutParams(-1, -2);
      params.bottomMargin = dp(7);
    }
    parent.addView(view, params);
    return view;
  }

  private Button dangerButton(LinearLayout parent, String name, Runnable click) {
    Button view = new Button(this);
    view.setAllCaps(false);
    view.setText(name);
    view.setOnClickListener(
        v -> {
          v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
          click.run();
        });
    int danger = Appearance.danger(this);
    view.setTextColor(danger);
    view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    view.setTextSize(14);
    view.setMinHeight(dp(44));
    view.setGravity(Gravity.CENTER);
    view.setPadding(dp(14), dp(6), dp(14), dp(6));
    view.setStateListAnimator(null);
    view.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(Appearance.dangerSoft(this)),
            roundedRect(Appearance.dangerSoft(this), Appearance.withAlpha(danger, 64), 1, 14),
            null));
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.bottomMargin = dp(6);
    parent.addView(view, params);
    return view;
  }

  private Switch cardSwitch(LinearLayout parent, String title, boolean checked) {
    Switch sw = new Switch(this);
    sw.setText(title);
    sw.setTextColor(Appearance.ink(this));
    sw.setTextSize(14);
    sw.setMinHeight(dp(46));
    sw.setChecked(checked);
    sw.setBackground(
        roundedRect(Appearance.surfaceAlt(this), Appearance.border(this), 1, 14));
    sw.setPadding(dp(14), dp(4), dp(14), dp(4));
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.bottomMargin = dp(7);
    parent.addView(sw, params);
    return sw;
  }

  @Override
  public void onCreate(Bundle state) {
    setTheme(Appearance.style(this));
    super.onCreate(state);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    Appearance.applySystemBars(this);
    credentials = new Credentials(this);

    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(Appearance.paper(this));
    scroll.setClipToPadding(false);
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
    page.setPadding(dp(16), dp(18), dp(16), dp(28));
    page.setFocusableInTouchMode(true);
    scroll.addView(page);
    setContentView(scroll);

    buildHeroHeader();
    buildReadinessAndSandboxCard();
    buildPreferencesCard();
    buildGroqCard();
    buildT3Card();
    buildAudioDiagnosticsCard();

    refreshStatusUi();
  }

  private void buildHeroHeader() {
    LinearLayout hero = new LinearLayout(this);
    hero.setOrientation(LinearLayout.HORIZONTAL);
    hero.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout.LayoutParams heroParams = new LinearLayout.LayoutParams(-1, -2);
    heroParams.bottomMargin = dp(16);
    hero.setPadding(dp(4), dp(4), dp(4), dp(4));

    ImageView mark = new ImageView(this);
    mark.setImageResource(R.drawable.soundmark);
    mark.setColorFilter(Appearance.accent(this));
    mark.setPadding(dp(11), dp(11), dp(11), dp(11));
    mark.setBackground(
        roundedRect(
            Appearance.accentSoft(this),
            Appearance.withAlpha(Appearance.accent(this), 72),
            1,
            16));
    LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(48), dp(48));
    markParams.setMarginEnd(dp(14));
    hero.addView(mark, markParams);

    LinearLayout titleCol = new LinearLayout(this);
    titleCol.setOrientation(LinearLayout.VERTICAL);

    LinearLayout titleLine = new LinearLayout(this);
    titleLine.setOrientation(LinearLayout.HORIZONTAL);
    titleLine.setGravity(Gravity.CENTER_VERTICAL);

    TextView title = new TextView(this);
    title.setText("Kotodama Pocket");
    title.setTextColor(Appearance.ink(this));
    title.setTextSize(25);
    title.setTypeface(Typeface.SERIF, Typeface.BOLD);
    titleLine.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

    TextView versionPill = pillBadge("v" + appVersionName());
    styleBadge(versionPill, "v" + appVersionName(), Appearance.accentSoft(this), Appearance.accent(this));
    titleLine.addView(versionPill);

    titleCol.addView(titleLine);

    TextView tagline = new TextView(this);
    tagline.setText("Private voice keyboard · Groq cleanup & T3 routing");
    tagline.setTextColor(Appearance.inkMuted(this));
    tagline.setTextSize(13);
    LinearLayout.LayoutParams tagParams = new LinearLayout.LayoutParams(-1, -2);
    tagParams.topMargin = dp(2);
    titleCol.addView(tagline, tagParams);

    hero.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));
    page.addView(hero, heroParams);
  }

  private void buildReadinessAndSandboxCard() {
    LinearLayout c = card(page);
    readinessBadge = pillBadge("Checking…");
    cardHeader(c, "Setup & Try Dictation", readinessBadge);
    subtitle(c, "Grant permissions, enable the keyboard, and test speech right here.");

    LinearLayout checksRow = new LinearLayout(this);
    checksRow.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams checksParams = new LinearLayout.LayoutParams(-1, -2);
    checksParams.bottomMargin = dp(12);

    micStatusPill = pillBadge("Mic");
    imeStatusPill = pillBadge("Keyboard");
    engineStatusPill = pillBadge("Engine");

    LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, -2, 1f);
    checksRow.addView(micStatusPill, p1);
    LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, -2, 1f);
    p2.setMarginStart(dp(6));
    checksRow.addView(imeStatusPill, p2);
    LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(0, -2, 1f);
    p3.setMarginStart(dp(6));
    checksRow.addView(engineStatusPill, p3);
    c.addView(checksRow, checksParams);

    LinearLayout setupButtons = new LinearLayout(this);
    setupButtons.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams sbParams = new LinearLayout.LayoutParams(-1, -2);
    sbParams.bottomMargin = dp(8);
    tonalButton(
        setupButtons,
        "Allow microphone",
        R.drawable.ic_mic,
        () -> {
          if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
              == PackageManager.PERMISSION_GRANTED) toast("Microphone access is enabled.");
          else requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
        });
    tonalButton(
        setupButtons,
        "Enable voice keyboard",
        R.drawable.ic_keyboard,
        () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
    c.addView(setupButtons, sbParams);

    if (Build.VERSION.SDK_INT >= 33) {
      notifBtn =
          tonalButton(
              c,
              "Allow recording notifications",
              R.drawable.ic_warning,
              () -> requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 2));
    }

    EditText sample = new EditText(this);
    sample.setHint("Try dictation");
    sample.setMinLines(2);
    sample.setMaxLines(4);
    sample.setGravity(Gravity.TOP | Gravity.START);
    roundedField(sample);
    LinearLayout.LayoutParams sampleParams = new LinearLayout.LayoutParams(-1, -2);
    sampleParams.topMargin = dp(2);
    sampleParams.bottomMargin = dp(8);
    c.addView(sample, sampleParams);

    tonalButton(
        c,
        "Choose keyboard",
        R.drawable.ic_keyboard,
        () -> getSystemService(InputMethodManager.class).showInputMethodPicker());
  }

  private void buildPreferencesCard() {
    LinearLayout c = card(page);
    cardHeader(c, "Preferences", null);
    subtitle(c, "Theme colors, output target, and transcription engine.");

    tonalButton(
        c,
        "Theme · " + Appearance.OPTIONS[Appearance.mode(this)],
        0,
        () ->
            showDialog(
                new AlertDialog.Builder(this)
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

    if (Build.VERSION.SDK_INT >= 31) {
      Switch colors = cardSwitch(c, "Use device colors", Appearance.dynamic(this));
      colors.setOnCheckedChangeListener(
          (v, checked) -> {
            getSharedPreferences("display", 0).edit().putBoolean("dynamic", checked).apply();
            recreate();
          });
    }

    Button destination = tonalButton(c, "Dictation output · " + Output.load(this).label, 0, () -> {});
    destination.setOnClickListener(
        v -> {
          v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
          Output[] modes = Output.values();
          String[] labels = new String[modes.length];
          for (int i = 0; i < modes.length; i++) labels[i] = modes[i].label;
          showDialog(
              new AlertDialog.Builder(this)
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
        tonalButton(
            c, "Transcription mode · " + TranscriptionMode.load(this).label, 0, () -> {});
    transcriptionMode.setOnClickListener(
        v -> {
          v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
          TranscriptionMode[] modes = TranscriptionMode.values();
          String[] labels = new String[modes.length];
          for (int i = 0; i < modes.length; i++) labels[i] = modes[i].label;
          showDialog(
              new AlertDialog.Builder(this)
                  .setTitle("Transcription mode")
                  .setSingleChoiceItems(
                      labels,
                      TranscriptionMode.load(this).ordinal(),
                      (dialog, index) -> {
                        modes[index].save(this);
                        transcriptionMode.setText("Transcription mode · " + modes[index].label);
                        refreshStatusUi();
                        dialog.dismiss();
                      })
                  .create());
        });
  }

  private void buildGroqCard() {
    LinearLayout c = card(page);
    groqBadge = pillBadge("Not set");
    cardHeader(c, "Groq Speech & Cleanup", groqBadge);
    subtitle(
        c,
        "Your recording goes to Groq for Whisper transcription and light cleanup. Usage counts"
            + " against your key.");

    key = new EditText(this);
    key.setSingleLine();
    key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    key.setImeOptions(EditorInfo.IME_ACTION_DONE);
    key.setSaveEnabled(false);
    key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    key.setHint("Groq API key");
    key.setOnEditorActionListener(
        (v, actionId, ev) -> {
          if (actionId == EditorInfo.IME_ACTION_DONE) {
            connect();
            return true;
          }
          return false;
        });
    roundedField(key);
    c.addView(key);

    status =
        statusNote(
            c,
            credentials.configured() ? "Key saved on this device." : "Enter your own API key.");

    save = primaryButton(c, "Test and save key", this::connect);

    LinearLayout secondary = new LinearLayout(this);
    secondary.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams secParams = new LinearLayout.LayoutParams(-1, -2);
    secParams.bottomMargin = dp(7);
    tonalButton(
        secondary,
        "Get a Groq key",
        0,
        () -> {
          try {
            startActivity(
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://console.groq.com/keys")));
          } catch (ActivityNotFoundException e) {
            status.setText(R.string.get_key_browser);
          }
        });
    tonalButton(secondary, "Choose models", 0, this::chooseModels);
    c.addView(secondary, secParams);

    dangerButton(
        c,
        "Forget saved key",
        () -> {
          generation++;
          boolean removed = credentials.clear();
          key.setText("");
          save.setEnabled(true);
          status.setText(removed ? R.string.key_removed : R.string.remove_failed);
          refreshStatusUi();
        });
  }

  private void buildT3Card() {
    LinearLayout c = card(page);
    t3Badge = pillBadge("Optional");
    cardHeader(c, "Connect T3 Code", t3Badge);
    subtitle(
        c,
        "Optional: pair with a remote T3 Code server (Tailscale or LAN) to send dictations as"
            + " tasks (VN:).");

    t3Url = new EditText(this);
    t3Url.setSingleLine();
    t3Url.setImeOptions(EditorInfo.IME_ACTION_NEXT);
    t3Url.setHint("T3 server URL or t3 pair link");
    t3Url.setText(credentials.readT3Url());
    roundedField(t3Url);
    LinearLayout.LayoutParams t3UrlParams = new LinearLayout.LayoutParams(-1, -2);
    t3UrlParams.bottomMargin = dp(8);
    c.addView(t3Url, t3UrlParams);

    t3Token = new EditText(this);
    t3Token.setSingleLine();
    t3Token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    t3Token.setImeOptions(EditorInfo.IME_ACTION_DONE);
    t3Token.setSaveEnabled(false);
    t3Token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    t3Token.setHint("Pairing or bearer token (optional if in URL)");
    t3Token.setOnEditorActionListener(
        (v, actionId, ev) -> {
          if (actionId == EditorInfo.IME_ACTION_DONE) {
            connectT3();
            return true;
          }
          return false;
        });
    roundedField(t3Token);
    c.addView(t3Token);

    t3Status = statusNote(c, "");
    t3Save = primaryButton(c, "Test and connect T3", this::connectT3);

    Button t3RouteBtn = tonalButton(c, "T3 routing · " + T3Route.load(this).label, R.drawable.ic_t3, () -> {});
    t3RouteBtn.setOnClickListener(
        v -> {
          v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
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
    t3ProjectBtn = tonalButton(c, "T3 project", 0, this::chooseT3Project);
    t3ChatBtn = tonalButton(c, "Kotodama pinned chat", 0, this::chooseT3Chat);
    tonalButton(c, "T3 model & picker timer", 0, this::configureT3Options);
    t3OutboxBtn = tonalButton(c, "Retry T3 outbox", 0, this::retryT3Outbox);
    t3Disconnect = dangerButton(c, "Disconnect T3", this::disconnectT3);
  }

  private void buildAudioDiagnosticsCard() {
    LinearLayout c = card(page);
    cardHeader(c, "Audio & Reliability", null);
    subtitle(c, "Local clip backup, failed transcription retries, and diagnostic logs.");

    Switch keepAudio = cardSwitch(c, "Keep source audio after success", AudioStore.keepAudio(this));
    keepAudio.setOnCheckedChangeListener(
        (v, checked) -> AudioStore.setKeepAudio(this, checked));

    retryFailed = tonalButton(c, "Retry failed dictations", 0, this::retryFailedDictations);
    clearArchive = tonalButton(c, "Clear archived audio", 0, this::clearArchivedAudio);
    tonalButton(c, "View failure log", 0, this::viewFailureLog);
  }

  private String appVersionName() {
    try {
      String name = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
      return name != null ? name : "1.5";
    } catch (Exception e) {
      return "1.5";
    }
  }

  private boolean isVoiceKeyboardEnabled() {
    try {
      InputMethodManager imm = getSystemService(InputMethodManager.class);
      if (imm == null) return false;
      String pkg = getPackageName();
      for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
        if (pkg.equals(info.getPackageName())) return true;
      }
    } catch (Exception ignored) {
    }
    return false;
  }

  private boolean isVoiceKeyboardDefault() {
    try {
      String def =
          Settings.Secure.getString(
              getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
      return def != null && def.startsWith(getPackageName() + "/");
    } catch (Exception ignored) {
      return false;
    }
  }

  @Override
  protected void onResume() {
    super.onResume();
    refreshStatusUi();
  }

  private void refreshStatusUi() {
    boolean micOk =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    boolean imeEnabled = isVoiceKeyboardEnabled();
    boolean imeDefault = isVoiceKeyboardDefault();
    boolean hasGroq = credentials != null && credentials.configured();
    TranscriptionMode txMode = TranscriptionMode.load(this);
    boolean engineOk =
        (txMode == TranscriptionMode.GROQ && hasGroq)
            || (txMode == TranscriptionMode.LOCAL && LocalSpeech.isAvailable(this))
            || (txMode == TranscriptionMode.AUTO && (hasGroq || LocalSpeech.isAvailable(this)));

    if (notifBtn != null && Build.VERSION.SDK_INT >= 33) {
      boolean notifGranted =
          checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
              == PackageManager.PERMISSION_GRANTED;
      notifBtn.setVisibility(notifGranted ? View.GONE : View.VISIBLE);
    }

    int okFill = Appearance.successSoft(this);
    int okInk = Appearance.success(this);
    int warnFill = Appearance.warningSoft(this);
    int warnInk = Appearance.warning(this);
    int mutedFill = Appearance.surfaceAlt(this);
    int mutedInk = Appearance.inkMuted(this);

    styleBadge(
        micStatusPill,
        micOk ? "✓ Mic OK" : "! Mic off",
        micOk ? okFill : warnFill,
        micOk ? okInk : warnInk);
    micStatusPill.setGravity(Gravity.CENTER);

    styleBadge(
        imeStatusPill,
        imeDefault ? "✓ Active IME" : (imeEnabled ? "✓ Enabled" : "! Enable IME"),
        imeEnabled ? okFill : warnFill,
        imeEnabled ? okInk : warnInk);
    imeStatusPill.setGravity(Gravity.CENTER);

    styleBadge(
        engineStatusPill,
        engineOk ? "✓ " + txMode.shortLabel : "! Engine",
        engineOk ? okFill : warnFill,
        engineOk ? okInk : warnInk);
    engineStatusPill.setGravity(Gravity.CENTER);

    boolean allReady = micOk && imeEnabled && engineOk;
    styleBadge(
        readinessBadge,
        allReady ? "Ready" : "Action needed",
        allReady ? okFill : warnFill,
        allReady ? okInk : warnInk);

    styleBadge(
        groqBadge,
        hasGroq ? "Connected" : (txMode == TranscriptionMode.LOCAL ? "Optional" : "No key"),
        hasGroq ? okFill : mutedFill,
        hasGroq ? okInk : mutedInk);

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
    boolean t3Ok = credentials != null && credentials.t3Configured();
    styleBadge(
        t3Badge,
        t3Ok ? "Paired" : "Optional",
        t3Ok ? Appearance.successSoft(this) : Appearance.surfaceAlt(this),
        t3Ok ? Appearance.success(this) : Appearance.inkMuted(this));
    if (t3Disconnect != null) {
      t3Disconnect.setVisibility(t3Ok ? View.VISIBLE : View.GONE);
    }
    if (t3Status != null) {
      if (t3Ok) {
        t3Status.setText("Connected to " + credentials.readT3Url());
        t3Status.setTextColor(Appearance.success(this));
      } else {
        t3Status.setText("Not paired. Captures stay in your field or clipboard.");
        t3Status.setTextColor(Appearance.inkMuted(this));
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
      t3Status.setTextColor(Appearance.danger(this));
      t3Status.setText(e.getMessage());
      return;
    }
    int attempt = ++t3Generation;
    t3Save.setEnabled(false);
    t3Status.setTextColor(Appearance.inkMuted(this));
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
                        refreshStatusUi();
                        toast("T3 Code connected.");
                      } catch (Exception e) {
                        t3Status.setTextColor(Appearance.danger(this));
                        t3Status.setText(R.string.storage_failed);
                      }
                      t3Save.setEnabled(true);
                    });
              } catch (Exception e) {
                runOnUiThread(
                    () -> {
                      if (attempt == t3Generation && !isDestroyed()) {
                        t3Status.setTextColor(Appearance.danger(this));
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
    refreshStatusUi();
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
                    String tag =
                        T3Config.isKotodamaProject(p) ? " (Kotodama)" : " (new chats only)";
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
    form.setPadding(dp(18), dp(8), dp(18), 0);
    form.setOrientation(LinearLayout.VERTICAL);
    EditText providerField =
        modelField(
            form, "Provider override (Kotodama default: antigravity)", config.overrideProvider());
    EditText modelField =
        modelField(form, "Model override (Kotodama default: gemini-4-neon)", config.overrideModel());
    EditText timeoutField =
        modelField(
            form,
            "Chat picker auto-new countdown (seconds, 0 = manual)",
            String.valueOf(config.pickerTimeoutSeconds()));
    timeoutField.setInputType(InputType.TYPE_CLASS_NUMBER);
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
                int sec =
                    rawSec.isEmpty()
                        ? T3Config.DEFAULT_PICKER_TIMEOUT_SECONDS
                        : Integer.parseInt(rawSec);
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
                refreshStatusUi();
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
                refreshStatusUi();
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
                if (!combined.isEmpty()) {
                  summary.append("\n\nCopied recovered text to clipboard.");
                }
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
    form.setPadding(dp(18), dp(8), dp(18), 0);
    form.setOrientation(LinearLayout.VERTICAL);
    EditText speech = modelField(form, "Speech-to-text model", active.speech);
    EditText cleanup = modelField(form, "Cleanup model", active.cleanup);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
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
    name.setTextColor(Appearance.inkMuted(this));
    name.setTextSize(13);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.topMargin = dp(8);
    lp.bottomMargin = dp(4);
    form.addView(name, lp);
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
    refreshStatusUi();
    if (request != 1) return;
    toast(
        results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED
            ? "Microphone enabled."
            : "Enable Microphone in Android Settings → Apps → Kotodama Pocket → Permissions.");
  }

  private void connect() {
    String token = key.getText().toString().trim();
    if (token.isEmpty()) {
      status.setTextColor(Appearance.warning(this));
      status.setText(R.string.enter_key);
      return;
    }
    int attempt = ++generation;
    save.setEnabled(false);
    status.setTextColor(Appearance.inkMuted(this));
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
                        status.setTextColor(Appearance.success(this));
                        status.setText(R.string.connected);
                        refreshStatusUi();
                      } catch (Exception e) {
                        status.setTextColor(Appearance.danger(this));
                        status.setText(R.string.storage_failed);
                      }
                      save.setEnabled(true);
                    });
              } catch (Exception e) {
                runOnUiThread(
                    () -> {
                      if (attempt == generation && !isDestroyed()) {
                        status.setTextColor(Appearance.danger(this));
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
