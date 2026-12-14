package app.kotodama.pocket;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.inputmethodservice.InputMethodService;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.Chronometer;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import app.kotodama.pocket.DictationService.State;

public final class VoiceKeyboard extends InputMethodService {
  static VoiceKeyboard current;
  private boolean drawnDark, drawnDynamic, protectedField = true;
  private int drawnAccent;

  private LinearLayout statusCard;
  private GradientDrawable statusCardBg, timerBg;
  private ImageView statusIcon;
  private TextView message;
  private Chronometer timer;
  private WaveformView waveform;
  private ProgressBar pickerProgress;

  private HorizontalScrollView quickStrip;
  private Button modeChip, outputChip, t3Chip, issueChip;

  private LinearLayout pickerContainer;
  private ScrollView pickerScroll;
  private LinearLayout pickerList;

  private Button action, cancel;
  private GradientDrawable actionShape;

  private Object editor;
  private String currentPackage;
  private int drawnPickerTicket = -1;

  @Override
  public void onCreate() {
    super.onCreate();
    current = this;
  }

  @Override
  public View onCreateInputView() {
    drawnAccent = Appearance.accent(this);
    drawnDark = Appearance.dark(this);
    drawnDynamic = Appearance.dynamic(this);
    Context themed = new android.view.ContextThemeWrapper(this, Appearance.style(this));

    LinearLayout panel = new LinearLayout(themed);
    panel.setOrientation(LinearLayout.VERTICAL);
    panel.setPadding(dp(14), dp(12), dp(14), dp(26));
    panel.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          int bottomInset = insets.getSystemWindowInsetBottom();
          if (android.os.Build.VERSION.SDK_INT >= 30) {
            bottomInset =
                Math.max(
                    bottomInset,
                    insets.getInsets(
                            android.view.WindowInsets.Type.navigationBars()
                                | android.view.WindowInsets.Type.displayCutout())
                        .bottom);
          }
          v.setPadding(dp(14), dp(12), dp(14), Math.max(dp(26), bottomInset + dp(12)));
          return insets;
        });
    panel.addOnAttachStateChangeListener(
        new View.OnAttachStateChangeListener() {
          @Override
          public void onViewAttachedToWindow(View v) {
            v.requestApplyInsets();
          }

          @Override
          public void onViewDetachedFromWindow(View v) {}
        });
    // DeviceChecks verifies ((ColorDrawable) action.getParent().getBackground()).getColor() == paper.
    panel.setBackgroundColor(Appearance.paper(this));

    // Top status & live visualizer card
    statusCard = new LinearLayout(themed);
    statusCard.setOrientation(LinearLayout.VERTICAL);
    statusCard.setPadding(dp(14), dp(10), dp(14), dp(10));
    statusCardBg = cardDrawable(Appearance.surfaceAlt(this), Appearance.border(this), 18);
    statusCard.setBackground(statusCardBg);

    LinearLayout headerRow = new LinearLayout(themed);
    headerRow.setGravity(Gravity.CENTER_VERTICAL);

    statusIcon = new ImageView(themed);
    statusIcon.setImageResource(R.drawable.soundmark);
    statusIcon.setColorFilter(Appearance.accent(this));
    LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(20), dp(20));
    iconParams.setMarginEnd(dp(10));
    headerRow.addView(statusIcon, iconParams);

    message = new TextView(themed);
    message.setTextColor(Appearance.ink(this));
    message.setTextSize(17);
    message.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    message.setMaxLines(2);
    message.setEllipsize(TextUtils.TruncateAt.END);
    message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    headerRow.addView(message, new LinearLayout.LayoutParams(0, -2, 1f));

    timer = new Chronometer(themed);
    timer.setTextSize(14);
    timer.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
    timer.setPadding(dp(10), dp(4), dp(10), dp(4));
    timerBg = cardDrawable(Appearance.dangerSoft(this), Appearance.withAlpha(Appearance.danger(this), 90), 12);
    timer.setBackground(timerBg);
    LinearLayout.LayoutParams timerParams = new LinearLayout.LayoutParams(-2, -2);
    timerParams.setMarginStart(dp(8));
    headerRow.addView(timer, timerParams);

    statusCard.addView(headerRow);

    waveform = new WaveformView(themed);
    waveform.setLevelSource(
        () -> DictationService.active != null ? DictationService.active.audioLevel() : 0f);
    LinearLayout.LayoutParams waveParams = new LinearLayout.LayoutParams(-1, dp(26));
    waveParams.topMargin = dp(8);
    waveform.setVisibility(View.GONE);
    statusCard.addView(waveform, waveParams);

    pickerProgress =
        new ProgressBar(themed, null, android.R.attr.progressBarStyleHorizontal);
    pickerProgress.setIndeterminate(false);
    pickerProgress.setMax(8);
    pickerProgress.setProgress(8);
    styleHorizontalProgress(pickerProgress);
    LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(-1, dp(4));
    progressParams.topMargin = dp(8);
    pickerProgress.setVisibility(View.GONE);
    statusCard.addView(pickerProgress, progressParams);

    LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
    cardParams.bottomMargin = dp(8);
    panel.addView(statusCard, cardParams);

    // Quick-control pill bar (Engine cycler, Output cycler, T3 route cycler, pending badge)
    quickStrip = new HorizontalScrollView(themed);
    quickStrip.setHorizontalScrollBarEnabled(false);
    quickStrip.setOverScrollMode(View.OVER_SCROLL_NEVER);
    LinearLayout quickRow = new LinearLayout(themed);
    quickRow.setOrientation(LinearLayout.HORIZONTAL);
    quickRow.setGravity(Gravity.CENTER_VERTICAL);

    modeChip = compactChip(themed, "");
    modeChip.setOnClickListener(
        v -> {
          haptic(v);
          TranscriptionMode next = TranscriptionMode.load(this).next();
          next.save(this);
          draw();
        });
    quickRow.addView(modeChip);

    outputChip = compactChip(themed, "", 0);
    outputChip.setOnClickListener(
        v -> {
          haptic(v);
          Output next = Output.load(this).next();
          next.save(this);
          draw();
        });
    LinearLayout.LayoutParams outChipParams = new LinearLayout.LayoutParams(-2, -2);
    outChipParams.setMarginStart(dp(6));
    quickRow.addView(outputChip, outChipParams);

    t3Chip = compactChip(themed, "", R.drawable.ic_t3);
    t3Chip.setOnClickListener(
        v -> {
          haptic(v);
          T3Route next = T3Route.load(this).next();
          next.save(this);
          draw();
        });
    LinearLayout.LayoutParams t3ChipParams = new LinearLayout.LayoutParams(-2, -2);
    t3ChipParams.setMarginStart(dp(6));
    quickRow.addView(t3Chip, t3ChipParams);

    issueChip = warningChip(themed, "");
    issueChip.setOnClickListener(
        v -> {
          haptic(v);
          openSetup();
        });
    LinearLayout.LayoutParams issueParams = new LinearLayout.LayoutParams(-2, -2);
    issueParams.setMarginStart(dp(6));
    quickRow.addView(issueChip, issueParams);

    quickStrip.addView(quickRow);
    LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(-1, -2);
    stripParams.bottomMargin = dp(8);
    panel.addView(quickStrip, stripParams);

    // In-keyboard Kotodama chat picker (State.PICK_CHAT)
    pickerContainer = new LinearLayout(themed);
    pickerContainer.setOrientation(LinearLayout.VERTICAL);
    pickerContainer.setPadding(dp(8), dp(8), dp(8), dp(4));
    pickerContainer.setBackground(
        cardDrawable(Appearance.surface(this), Appearance.border(this), 18));

    pickerScroll = new ScrollView(themed);
    pickerScroll.setVerticalScrollBarEnabled(true);
    pickerScroll.setOnTouchListener(
        (v, ev) -> {
          if (DictationService.active != null) DictationService.active.disarmPickerTimer();
          return false;
        });
    pickerList = new LinearLayout(themed);
    pickerList.setOrientation(LinearLayout.VERTICAL);
    pickerScroll.addView(pickerList);
    pickerContainer.addView(pickerScroll, new LinearLayout.LayoutParams(-1, dp(194)));

    LinearLayout.LayoutParams pickerParams = new LinearLayout.LayoutParams(-1, -2);
    pickerParams.bottomMargin = dp(8);
    panel.addView(pickerContainer, pickerParams);

    // Primary dictation CTA MUST remain direct child of panel for DeviceChecks theme assertion.
    action = createPrimaryButton(panel);

    // Bottom secondary bar: Cancel, Back to typing, Setup
    LinearLayout row = new LinearLayout(themed);
    row.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
    rowParams.topMargin = dp(8);
    panel.addView(row, rowParams);

    cancel = secondaryButton(row, "Cancel", 0, () -> DictationService.cancelSession());
    secondaryButton(row, "Back to typing", R.drawable.ic_keyboard, this::back);
    secondaryButton(row, "Setup", 0, this::openSetup);

    drawnPickerTicket = -1;
    draw();
    return panel;
  }

  private Button createPrimaryButton(LinearLayout panel) {
    Button b = new Button(panel.getContext());
    b.setAllCaps(false);
    b.setText("🎙 Record");
    b.setOnClickListener(
        v -> {
          haptic(v);
          act();
        });
    actionShape = new GradientDrawable();
    actionShape.setCornerRadius(dp(22));
    actionShape.setColor(Appearance.accent(this));
    b.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(Appearance.withAlpha(0xffffffff, 64)), actionShape, null));
    b.setTextColor(Appearance.onAccent(this));
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    b.setTextSize(18);
    b.setPadding(dp(14), dp(6), dp(14), dp(6));
    b.setMinHeight(dp(60));
    b.setStateListAnimator(null);
    b.setElevation(dp(2));
    panel.addView(b, new LinearLayout.LayoutParams(-1, -2));
    return b;
  }

  private Button secondaryButton(
      LinearLayout parent, String text, int iconRes, Runnable run) {
    Button b = new Button(parent.getContext());
    b.setText(text);
    b.setAllCaps(false);
    b.setSingleLine(true);
    b.setEllipsize(TextUtils.TruncateAt.END);
    b.setOnClickListener(
        v -> {
          haptic(v);
          run.run();
        });
    GradientDrawable shape = cardDrawable(Appearance.surface(this), Appearance.border(this), 15);
    b.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(Appearance.accentSoft(this)), shape, null));
    b.setTextColor(Appearance.ink(this));
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    b.setTextSize(12.5f);
    b.setPadding(dp(8), dp(4), dp(8), dp(4));
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setMinHeight(dp(44));
    b.setStateListAnimator(null);
    if (iconRes != 0) {
      Drawable icon = getDrawable(iconRes);
      if (icon != null) {
        icon = icon.mutate();
        icon.setBounds(0, 0, dp(14), dp(14));
        icon.setTint(Appearance.inkMuted(this));
        b.setCompoundDrawablesRelative(icon, null, null, null);
        b.setCompoundDrawablePadding(dp(4));
      }
    }
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
    if (parent.getChildCount() > 0) params.setMarginStart(dp(6));
    parent.addView(b, params);
    return b;
  }

  private Button compactChip(Context themed, String text) {
    return compactChip(themed, text, R.drawable.soundmark);
  }

  private Button compactChip(Context themed, String text, int iconRes) {
    return styledChip(
        themed,
        text,
        Appearance.surface(this),
        Appearance.border(this),
        Appearance.ink(this),
        iconRes);
  }

  private Button warningChip(Context themed, String text) {
    return styledChip(
        themed,
        text,
        Appearance.warningSoft(this),
        Appearance.withAlpha(Appearance.warning(this), 96),
        Appearance.warning(this),
        R.drawable.ic_warning);
  }

  private Button styledChip(
      Context themed, String text, int fill, int stroke, int inkColor, int iconRes) {
    Button b = new Button(themed);
    b.setText(text);
    b.setAllCaps(false);
    b.setSingleLine(true);
    b.setEllipsize(TextUtils.TruncateAt.END);
    GradientDrawable shape = cardDrawable(fill, stroke, 12);
    b.setBackground(
        new RippleDrawable(ColorStateList.valueOf(Appearance.accentSoft(this)), shape, null));
    b.setTextColor(inkColor);
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    b.setTextSize(12);
    b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
    b.setPadding(dp(10), dp(4), dp(12), dp(4));
    b.setMinHeight(dp(34));
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setStateListAnimator(null);
    if (iconRes != 0) {
      Drawable icon = getDrawable(iconRes);
      if (icon != null) {
        icon = icon.mutate();
        icon.setBounds(0, 0, dp(14), dp(14));
        icon.setTint(inkColor == Appearance.ink(this) ? Appearance.accent(this) : inkColor);
        b.setCompoundDrawablesRelative(icon, null, null, null);
        b.setCompoundDrawablePadding(dp(6));
      }
    }
    return b;
  }

  private Button pickerItemButton(
      Context themed, String text, int fill, int stroke, int textColor, int iconRes) {
    Button b = new Button(themed);
    b.setText(text);
    b.setAllCaps(false);
    b.setSingleLine(true);
    b.setEllipsize(TextUtils.TruncateAt.END);
    GradientDrawable shape = cardDrawable(fill, stroke, 13);
    b.setBackground(
        new RippleDrawable(ColorStateList.valueOf(Appearance.accentSoft(this)), shape, null));
    b.setTextColor(textColor);
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    b.setTextSize(13);
    b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
    b.setPadding(dp(12), dp(6), dp(12), dp(6));
    b.setMinHeight(dp(40));
    b.setStateListAnimator(null);
    if (iconRes != 0) {
      Drawable icon = getDrawable(iconRes);
      if (icon != null) {
        icon = icon.mutate();
        icon.setBounds(0, 0, dp(16), dp(16));
        icon.setTint(textColor);
        b.setCompoundDrawablesRelative(icon, null, null, null);
        b.setCompoundDrawablePadding(dp(8));
      }
    }
    return b;
  }

  private GradientDrawable cardDrawable(int fill, int stroke, int radiusDp) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(fill);
    d.setCornerRadius(dp(radiusDp));
    d.setStroke(Math.max(1, dp(1)), stroke);
    return d;
  }

  private void styleHorizontalProgress(ProgressBar bar) {
    GradientDrawable track = new GradientDrawable();
    track.setColor(Appearance.withAlpha(Appearance.ink(this), 26));
    track.setCornerRadius(dp(3));

    GradientDrawable fill = new GradientDrawable();
    fill.setColor(Appearance.accent(this));
    fill.setCornerRadius(dp(3));
    android.graphics.drawable.ClipDrawable clip =
        new android.graphics.drawable.ClipDrawable(
            fill, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);

    LayerDrawable layers = new LayerDrawable(new Drawable[] {track, clip});
    layers.setId(0, android.R.id.background);
    layers.setId(1, android.R.id.progress);
    bar.setProgressDrawable(layers);
  }

  private void haptic(View v) {
    if (v != null) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
  }

  private void openSetup() {
    startActivity(new Intent(this, Setup.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  }

  private int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  private void back() {
    if (!switchToPreviousInputMethod())
      getSystemService(InputMethodManager.class).showInputMethodPicker();
  }

  static boolean sensitive(int type) {
    int kind = type & InputType.TYPE_MASK_CLASS;
    int variation = type & InputType.TYPE_MASK_VARIATION;
    return type == InputType.TYPE_NULL
        || (kind == InputType.TYPE_CLASS_NUMBER
            && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        || (kind == InputType.TYPE_CLASS_TEXT
            && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD));
  }

  static boolean isT3Package(String packageName) {
    if (packageName == null) return false;
    String pkg = packageName.trim().toLowerCase(java.util.Locale.US);
    return pkg.contains("t3tools")
        || pkg.contains("t3code")
        || pkg.contains("t3.code")
        || pkg.contains("t3_code");
  }

  boolean isT3FocusedEditor() {
    return isT3Package(currentPackage);
  }

  @Override
  public void onStartInput(EditorInfo field, boolean restarting) {
    super.onStartInput(field, restarting);
    protectedField = field == null || sensitive(field.inputType);
    currentPackage = field != null ? field.packageName : null;
    editor = new Object();
    draw();
  }

  @Override
  public void onStartInputView(EditorInfo field, boolean restarting) {
    super.onStartInputView(field, restarting);
    currentPackage = field != null ? field.packageName : currentPackage;
    if (message != null
        && (drawnDark != Appearance.dark(this)
            || drawnAccent != Appearance.accent(this)
            || drawnDynamic != Appearance.dynamic(this))) {
      setInputView(onCreateInputView());
    }
    if (editor == null) editor = new Object();
    draw();
  }

  @Override
  public void onFinishInputView(boolean finishing) {
    editor = null;
    super.onFinishInputView(finishing);
  }

  @Override
  public void onFinishInput() {
    editor = null;
    currentPackage = null;
    super.onFinishInput();
  }

  @Override
  public void onDestroy() {
    editor = null;
    if (current == this) current = null;
    super.onDestroy();
  }

  @Override
  public void onUpdateSelection(int oldStart, int oldEnd, int start, int end, int a, int b) {
    super.onUpdateSelection(oldStart, oldEnd, start, end, a, b);
    DictationService service = DictationService.active;
    if (service != null && (start != oldStart || end != oldEnd)) service.selectionMoved = true;
  }

  Object target() {
    return !protectedField && isInputViewShown() && getCurrentInputConnection() != null
        ? editor
        : null;
  }

  void draw() {
    if (message == null || action == null || cancel == null) return;
    DictationService service = DictationService.active;
    State state = service == null ? State.READY : service.state;
    String notice = service == null ? DictationService.notice : service.status;

    boolean recording = state == State.RECORDING;
    boolean processing = state == State.PROCESSING || state == State.STOPPING;
    boolean retrying = state == State.RETRY;
    boolean picking = state == State.PICK_CHAT;
    boolean ready = state == State.READY;

    int accent = Appearance.accent(this);
    int danger = Appearance.danger(this);
    int warning = Appearance.warning(this);
    int ink = Appearance.ink(this);

    message.setText(
        protectedField && ready ? "Dictation unavailable in this field" : notice);
    message.setTextColor(recording ? danger : (retrying ? warning : ink));

    // Status card colors & icon
    if (recording) {
      statusCardBg.setColor(Appearance.dangerSoft(this));
      statusCardBg.setStroke(dp(1), Appearance.withAlpha(danger, 110));
      statusIcon.setImageResource(R.drawable.ic_mic);
      statusIcon.setColorFilter(danger);
    } else if (retrying) {
      statusCardBg.setColor(Appearance.warningSoft(this));
      statusCardBg.setStroke(dp(1), Appearance.withAlpha(warning, 110));
      statusIcon.setImageResource(R.drawable.ic_warning);
      statusIcon.setColorFilter(warning);
    } else if (picking) {
      statusCardBg.setColor(Appearance.accentSoft(this));
      statusCardBg.setStroke(dp(1), Appearance.withAlpha(accent, 96));
      statusIcon.setImageResource(R.drawable.ic_t3);
      statusIcon.setColorFilter(accent);
    } else if (processing) {
      statusCardBg.setColor(Appearance.surfaceAlt(this));
      statusCardBg.setStroke(dp(1), Appearance.withAlpha(accent, 96));
      statusIcon.setImageResource(R.drawable.soundmark);
      statusIcon.setColorFilter(accent);
    } else {
      statusCardBg.setColor(Appearance.surfaceAlt(this));
      statusCardBg.setStroke(dp(1), Appearance.border(this));
      statusIcon.setImageResource(protectedField ? R.drawable.ic_warning : R.drawable.soundmark);
      statusIcon.setColorFilter(protectedField ? Appearance.inkMuted(this) : accent);
    }

    timer.setTextColor(danger);
    timer.setVisibility(recording ? View.VISIBLE : View.GONE);
    if (recording) {
      timer.setBase(service.recordingStart);
      timer.start();
    } else {
      timer.stop();
    }

    if (waveform != null) {
      if (recording) {
        waveform.setVisibility(View.VISIBLE);
        waveform.setMode(WaveformView.Mode.RECORDING);
      } else if (processing) {
        waveform.setVisibility(View.VISIBLE);
        waveform.setMode(WaveformView.Mode.PROCESSING);
      } else {
        waveform.setMode(WaveformView.Mode.IDLE);
        waveform.setVisibility(View.GONE);
      }
    }

    if (pickerProgress != null) {
      boolean showCountdown = picking && service != null && !service.pickerTimerDisarmed;
      pickerProgress.setVisibility(showCountdown ? View.VISIBLE : View.GONE);
      if (showCountdown) {
        int total = Math.max(1, new T3Config(this).pickerTimeoutSeconds());
        pickerProgress.setMax(total);
        pickerProgress.setProgress(Math.max(0, Math.min(total, service.pickerSecondsRemaining)));
      }
    }

    // Quick-control pills (only shown in READY state for clean single-focus states during capture)
    boolean t3Connected = new Credentials(this).t3Configured();
    if (quickStrip != null) {
      quickStrip.setVisibility(ready ? View.VISIBLE : View.GONE);
      if (ready) {
        TranscriptionMode mode = TranscriptionMode.load(this);
        modeChip.setText("Engine: " + mode.shortLabel);
        outputChip.setText("Output: " + Output.load(this).shortLabel);
        if (t3Connected) {
          t3Chip.setVisibility(View.VISIBLE);
          T3Route route = T3Route.load(this);
          String target = new T3Config(this).targetSummary();
          t3Chip.setText(
              isT3FocusedEditor()
                  ? "T3 focused · Direct insert"
                  : "T3: " + route.shortLabel + " · " + target);
        } else {
          t3Chip.setVisibility(View.GONE);
        }
        int pendingCount =
            AudioStore.fromContext(this).countWaitingRetry()
                + T3Outbox.fromContext(this).count();
        if (pendingCount > 0) {
          issueChip.setVisibility(View.VISIBLE);
          issueChip.setText(pendingCount + " pending");
        } else {
          issueChip.setVisibility(View.GONE);
        }
      }
    }

    if (pickerContainer != null) {
      pickerContainer.setVisibility(picking ? View.VISIBLE : View.GONE);
      if (picking && service != null) {
        int ticket = System.identityHashCode(service.pickerThreads);
        if (drawnPickerTicket != ticket) {
          drawnPickerTicket = ticket;
          rebuildPicker(service);
        }
      } else {
        drawnPickerTicket = -1;
      }
    }

    action.setVisibility(picking ? View.GONE : View.VISIBLE);
    action.setKeepScreenOn(recording);
    int buttonColor = recording ? danger : (retrying ? warning : accent);
    actionShape.setColor(buttonColor);
    action.setBackgroundTintList(ColorStateList.valueOf(buttonColor));
    action.setText(
        recording
            ? "■  Stop and transcribe"
            : retrying
                ? "Retry transcription"
                : state == State.REVIEW
                    ? service.reviewAction()
                    : state == State.PROCESSING
                        ? "Processing…"
                        : state == State.STOPPING ? "Stopping…" : "🎙 Record");
    boolean actionEnabled =
        !DictationService.starting
            && (!protectedField || !ready)
            && state != State.STOPPING
            && state != State.PROCESSING;
    action.setEnabled(actionEnabled);
    action.setAlpha(actionEnabled ? 1f : 0.56f);
    action.setElevation(actionEnabled ? dp(2) : 0);

    cancel.setEnabled(!ready);
    cancel.setAlpha(cancel.isEnabled() ? 1f : 0.42f);
  }

  private void rebuildPicker(DictationService service) {
    pickerList.removeAllViews();
    Context themed = pickerList.getContext();
    int accent = Appearance.accent(this);
    int warning = Appearance.warning(this);

    addPickerOption(
        themed,
        "+ New Kotodama chat (default)",
        Appearance.accentSoft(this),
        Appearance.withAlpha(accent, 96),
        accent,
        R.drawable.ic_t3,
        () -> service.selectPickerChoice("new", null));

    String pinnedId = service.pickerPinnedId;
    if (pinnedId != null && !pinnedId.isEmpty()) {
      String label =
          "★ " + (service.pickerPinnedTitle.isEmpty() ? "Pinned chat" : service.pickerPinnedTitle);
      addPickerOption(
          themed,
          label,
          Appearance.warningSoft(this),
          Appearance.withAlpha(warning, 96),
          Appearance.ink(this),
          0,
          () -> service.selectPickerChoice("active", pinnedId));
    }

    int shown = 0;
    for (T3Client.ThreadInfo thread : service.pickerThreads) {
      if (thread.id.equals(pinnedId)) continue;
      if (shown >= 10) break;
      addPickerOption(
          themed,
          "• " + thread.title,
          Appearance.surfaceAlt(this),
          Appearance.border(this),
          Appearance.ink(this),
          0,
          () -> service.selectPickerChoice("active", thread.id));
      shown++;
    }

    addPickerOption(
        themed,
        "✗ Clipboard / field only (skip T3)",
        Appearance.surface(this),
        Appearance.border(this),
        Appearance.inkMuted(this),
        0,
        () -> service.selectPickerChoice("skip", null));
  }

  private void addPickerOption(
      Context themed,
      String label,
      int fill,
      int stroke,
      int textColor,
      int iconRes,
      Runnable onTap) {
    Button option = pickerItemButton(themed, label, fill, stroke, textColor, iconRes);
    option.setOnClickListener(
        v -> {
          haptic(v);
          if (DictationService.active != null) DictationService.active.disarmPickerTimer();
          onTap.run();
        });
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.bottomMargin = dp(6);
    pickerList.addView(option, params);
  }

  private void act() {
    DictationService service = DictationService.active;
    if (service != null) {
      service.act();
      return;
    }
    if (target() == null || DictationService.starting) return;
    TranscriptionMode mode = TranscriptionMode.load(this);
    boolean hasKey = new Credentials(this).configured();
    if (mode == TranscriptionMode.GROQ && !hasKey) {
      DictationService.showNotice("Open Setup to connect your Groq account.");
      return;
    }
    if (mode != TranscriptionMode.GROQ && !hasKey && !LocalSpeech.isAvailable(this)) {
      DictationService.showNotice(
          "Connect Groq in Setup or enable Android speech recognition.");
      return;
    }
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        != PackageManager.PERMISSION_GRANTED) {
      DictationService.showNotice("Open Setup to allow microphone access.");
      return;
    }
    DictationService.start(this, editor);
  }
}
