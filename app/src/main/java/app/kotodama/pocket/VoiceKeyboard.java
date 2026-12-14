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
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Chronometer;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import app.kotodama.pocket.DictationService.State;
import java.util.List;
import java.util.function.IntConsumer;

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

  private LinearLayout t3TargetBar;
  private Button projectBtn, chatBtn;
  private ImageButton peekBtn;

  private LinearLayout chatPreviewCard;
  private TextView chatPreviewTitle;
  private ScrollView chatPreviewScroll;
  private LinearLayout chatPreviewBody;
  private boolean chatPreviewOpen;
  private boolean chatPreviewLoading;
  private String chatPreviewThreadId = "";
  private T3Client.ThreadSnapshot chatPreviewSnapshot;
  private String chatPreviewError = "";

  private LinearLayout pickerContainer;
  private ScrollView pickerScroll;
  private LinearLayout pickerList;

  private Button action, cancel;
  private GradientDrawable actionShape;

  private Object editor;
  private String currentPackage;
  private int drawnPickerTicket = -1;
  private boolean loadingProjects;
  private boolean loadingChats;
  private int dropdownTicket;
  private ListPopupWindow activeDropdown;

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
    timerBg =
        cardDrawable(
            Appearance.dangerSoft(this), Appearance.withAlpha(Appearance.danger(this), 90), 12);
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

    pickerProgress = new ProgressBar(themed, null, android.R.attr.progressBarStyleHorizontal);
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

    // Quick-control dropdown strip (Engine, Output, T3 Route, Pending)
    quickStrip = new HorizontalScrollView(themed);
    quickStrip.setHorizontalScrollBarEnabled(false);
    quickStrip.setOverScrollMode(View.OVER_SCROLL_NEVER);
    LinearLayout quickRow = new LinearLayout(themed);
    quickRow.setOrientation(LinearLayout.HORIZONTAL);
    quickRow.setGravity(Gravity.CENTER_VERTICAL);

    modeChip = compactChip(themed, "", R.drawable.soundmark, true);
    modeChip.setOnClickListener(
        v -> {
          haptic(v);
          showModeDropdown(v);
        });
    quickRow.addView(modeChip);

    outputChip = compactChip(themed, "", 0, true);
    outputChip.setOnClickListener(
        v -> {
          haptic(v);
          showOutputDropdown(v);
        });
    LinearLayout.LayoutParams outChipParams = new LinearLayout.LayoutParams(-2, -2);
    outChipParams.setMarginStart(dp(6));
    quickRow.addView(outputChip, outChipParams);

    t3Chip = compactChip(themed, "", R.drawable.ic_t3, true);
    t3Chip.setOnClickListener(
        v -> {
          haptic(v);
          showT3RouteDropdown(v);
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

    // T3 Project + Chat dropdown bar (visible in READY when T3 is connected & active)
    t3TargetBar = new LinearLayout(themed);
    t3TargetBar.setOrientation(LinearLayout.HORIZONTAL);
    t3TargetBar.setGravity(Gravity.CENTER_VERTICAL);

    projectBtn = dropdownPill(themed, "Project", R.drawable.ic_t3, true);
    projectBtn.setOnClickListener(
        v -> {
          haptic(v);
          openProjectDropdown();
        });
    LinearLayout.LayoutParams projParams = new LinearLayout.LayoutParams(0, -2, 0.42f);
    t3TargetBar.addView(projectBtn, projParams);

    chatBtn = dropdownPill(themed, "Chat", 0, true);
    chatBtn.setOnClickListener(
        v -> {
          haptic(v);
          openChatDropdown();
        });
    LinearLayout.LayoutParams chatParams = new LinearLayout.LayoutParams(0, -2, 0.58f);
    chatParams.setMarginStart(dp(6));
    t3TargetBar.addView(chatBtn, chatParams);

    peekBtn = iconSquareButton(themed, R.drawable.ic_chat, "View chat messages");
    peekBtn.setOnClickListener(
        v -> {
          haptic(v);
          toggleChatPreview();
        });
    LinearLayout.LayoutParams peekParams = new LinearLayout.LayoutParams(dp(38), dp(38));
    peekParams.setMarginStart(dp(6));
    t3TargetBar.addView(peekBtn, peekParams);

    LinearLayout.LayoutParams targetBarParams = new LinearLayout.LayoutParams(-1, -2);
    targetBarParams.bottomMargin = dp(8);
    panel.addView(t3TargetBar, targetBarParams);

    // Collapsible recent chat preview card (opened via peekBtn)
    chatPreviewCard = buildChatPreviewCard(themed);
    LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(-1, -2);
    previewParams.bottomMargin = dp(8);
    panel.addView(chatPreviewCard, previewParams);

    // In-keyboard post-dictation chat picker (State.PICK_CHAT)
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

  private LinearLayout buildChatPreviewCard(Context themed) {
    LinearLayout card = new LinearLayout(themed);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(dp(12), dp(10), dp(12), dp(10));
    card.setBackground(cardDrawable(Appearance.surface(this), Appearance.border(this), 16));
    card.setVisibility(View.GONE);

    LinearLayout header = new LinearLayout(themed);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);

    chatPreviewTitle = new TextView(themed);
    chatPreviewTitle.setTextColor(Appearance.ink(this));
    chatPreviewTitle.setTextSize(13);
    chatPreviewTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    chatPreviewTitle.setSingleLine(true);
    chatPreviewTitle.setEllipsize(TextUtils.TruncateAt.END);
    header.addView(chatPreviewTitle, new LinearLayout.LayoutParams(0, -2, 1f));

    Button refreshBtn = miniHeaderButton(themed, "↻ Refresh", () -> loadChatPreview(true));
    header.addView(refreshBtn);

    Button closeBtn =
        miniHeaderButton(
            themed,
            "✕",
            () -> {
              chatPreviewOpen = false;
              draw();
            });
    LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(-2, -2);
    closeParams.setMarginStart(dp(6));
    header.addView(closeBtn, closeParams);

    LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(-1, -2);
    headerParams.bottomMargin = dp(6);
    card.addView(header, headerParams);

    chatPreviewScroll = new ScrollView(themed);
    chatPreviewScroll.setVerticalScrollBarEnabled(true);
    chatPreviewBody = new LinearLayout(themed);
    chatPreviewBody.setOrientation(LinearLayout.VERTICAL);
    chatPreviewScroll.addView(chatPreviewBody);
    card.addView(chatPreviewScroll, new LinearLayout.LayoutParams(-1, dp(150)));
    return card;
  }

  private Button miniHeaderButton(Context themed, String text, Runnable onClick) {
    Button b = new Button(themed);
    b.setText(text);
    b.setAllCaps(false);
    b.setTextSize(11.5f);
    b.setTextColor(Appearance.accent(this));
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    GradientDrawable bg = cardDrawable(Appearance.accentSoft(this), Appearance.withAlpha(Appearance.accent(this), 70), 10);
    b.setBackground(new RippleDrawable(ColorStateList.valueOf(Appearance.accentSoft(this)), bg, null));
    b.setPadding(dp(8), dp(2), dp(8), dp(2));
    b.setMinHeight(dp(28));
    b.setMinimumHeight(dp(28));
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setStateListAnimator(null);
    b.setOnClickListener(
        v -> {
          haptic(v);
          onClick.run();
        });
    return b;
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

  private Button secondaryButton(LinearLayout parent, String text, int iconRes, Runnable run) {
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
        new RippleDrawable(ColorStateList.valueOf(Appearance.accentSoft(this)), shape, null));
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

  private Button compactChip(Context themed, String text, int iconRes, boolean dropdown) {
    return styledPill(
        themed,
        text,
        Appearance.surface(this),
        Appearance.border(this),
        Appearance.ink(this),
        iconRes,
        dropdown,
        dp(34),
        12,
        12);
  }

  private Button dropdownPill(Context themed, String text, int iconRes, boolean dropdown) {
    return styledPill(
        themed,
        text,
        Appearance.surfaceAlt(this),
        Appearance.border(this),
        Appearance.ink(this),
        iconRes,
        dropdown,
        dp(38),
        13,
        12.5f);
  }

  private Button warningChip(Context themed, String text) {
    return styledPill(
        themed,
        text,
        Appearance.warningSoft(this),
        Appearance.withAlpha(Appearance.warning(this), 96),
        Appearance.warning(this),
        R.drawable.ic_warning,
        false,
        dp(34),
        12,
        12);
  }

  private Button styledPill(
      Context themed,
      String text,
      int fill,
      int stroke,
      int inkColor,
      int iconRes,
      boolean chevronEnd,
      int minHeightPx,
      int radiusDp,
      float textSp) {
    Button b = new Button(themed);
    b.setText(text);
    b.setAllCaps(false);
    b.setSingleLine(true);
    b.setEllipsize(TextUtils.TruncateAt.END);
    GradientDrawable shape = cardDrawable(fill, stroke, radiusDp);
    b.setBackground(
        new RippleDrawable(ColorStateList.valueOf(Appearance.accentSoft(this)), shape, null));
    b.setTextColor(inkColor);
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    b.setTextSize(textSp);
    b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
    b.setPadding(dp(10), dp(4), dp(chevronEnd ? 8 : 12), dp(4));
    b.setMinHeight(minHeightPx);
    b.setMinimumHeight(minHeightPx);
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setStateListAnimator(null);

    Drawable startIcon = null;
    if (iconRes != 0) {
      startIcon = getDrawable(iconRes);
      if (startIcon != null) {
        startIcon = startIcon.mutate();
        startIcon.setBounds(0, 0, dp(14), dp(14));
        startIcon.setTint(inkColor == Appearance.ink(this) ? Appearance.accent(this) : inkColor);
      }
    }
    Drawable endIcon = null;
    if (chevronEnd) {
      endIcon = getDrawable(R.drawable.ic_chevron_down);
      if (endIcon != null) {
        endIcon = endIcon.mutate();
        endIcon.setBounds(0, 0, dp(15), dp(15));
        endIcon.setTint(Appearance.inkMuted(this));
      }
    }
    if (startIcon != null || endIcon != null) {
      b.setCompoundDrawablesRelative(startIcon, null, endIcon, null);
      b.setCompoundDrawablePadding(dp(5));
    }
    return b;
  }

  private ImageButton iconSquareButton(Context themed, int iconRes, String contentDescription) {
    ImageButton b = new ImageButton(themed);
    b.setImageResource(iconRes);
    b.setColorFilter(Appearance.accent(this));
    b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    b.setContentDescription(contentDescription);
    int pad = dp(8);
    b.setPadding(pad, pad, pad, pad);
    GradientDrawable shape =
        cardDrawable(
            Appearance.accentSoft(this), Appearance.withAlpha(Appearance.accent(this), 88), 13);
    b.setBackground(
        new RippleDrawable(ColorStateList.valueOf(Appearance.accentSoft(this)), shape, null));
    b.setStateListAnimator(null);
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
    dismissDropdown();
    startActivity(new Intent(this, Setup.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  }

  private int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  private void back() {
    dismissDropdown();
    if (!switchToPreviousInputMethod())
      getSystemService(InputMethodManager.class).showInputMethodPicker();
  }

  private void dismissDropdown() {
    dropdownTicket++;
    if (activeDropdown != null) {
      try {
        activeDropdown.dismiss();
      } catch (Exception ignored) {
      }
      activeDropdown = null;
    }
  }

  private void showModeDropdown(View anchor) {
    TranscriptionMode[] modes = TranscriptionMode.values();
    String[] labels = new String[modes.length];
    int currentIdx = TranscriptionMode.load(this).ordinal();
    for (int i = 0; i < modes.length; i++) labels[i] = modes[i].label;
    showDropdown(
        anchor,
        labels,
        currentIdx,
        dp(220),
        pos -> {
          modes[pos].save(this);
          draw();
        });
  }

  private void showOutputDropdown(View anchor) {
    Output[] outputs = Output.values();
    String[] labels = new String[outputs.length];
    int currentIdx = Output.load(this).ordinal();
    for (int i = 0; i < outputs.length; i++) labels[i] = outputs[i].action;
    showDropdown(
        anchor,
        labels,
        currentIdx,
        dp(200),
        pos -> {
          outputs[pos].save(this);
          draw();
        });
  }

  private void showT3RouteDropdown(View anchor) {
    T3Route[] routes = T3Route.values();
    String[] labels = new String[routes.length];
    int currentIdx = T3Route.load(this).ordinal();
    for (int i = 0; i < routes.length; i++) labels[i] = routes[i].label;
    showDropdown(
        anchor,
        labels,
        currentIdx,
        dp(240),
        pos -> {
          routes[pos].save(this);
          if (routes[pos] == T3Route.OFF) chatPreviewOpen = false;
          draw();
        });
  }

  private void openProjectDropdown() {
    Credentials creds = new Credentials(this);
    if (!creds.t3Configured()) {
      openSetup();
      return;
    }
    if (loadingProjects) return;
    int ticket = ++dropdownTicket;
    loadingProjects = true;
    draw();
    DictationService.WORKER.submit(
        () -> {
          try {
            T3Client client = new T3Client(creds.readT3Url(), creds.readT3Token());
            List<T3Client.Project> projects = client.listProjects();
            if (statusCard != null) {
              statusCard.post(
                  () -> {
                    loadingProjects = false;
                    draw();
                    if (ticket != dropdownTicket
                        || !isInputViewShown()
                        || !t3TargetBar.isAttachedToWindow()) return;
                    T3Config config = new T3Config(this);
                    String selectedId = config.selectedProjectId();
                    String[] labels = new String[projects.size() + 1];
                    labels[0] = "★ Latest active";
                    int checked = selectedId.isEmpty() ? 0 : -1;
                    for (int i = 0; i < projects.size(); i++) {
                      T3Client.Project p = projects.get(i);
                      labels[i + 1] =
                          p.title + (T3Config.isKotodamaProject(p) ? " (Kotodama)" : "");
                      if (p.id.equals(selectedId)) checked = i + 1;
                    }
                    int width = Math.max(dp(260), statusCard.getWidth());
                    showDropdown(
                        statusCard,
                        labels,
                        checked,
                        width,
                        index -> {
                          if (index == 0) {
                            config.useLatestProject();
                          } else {
                            config.selectProject(projects.get(index - 1));
                          }
                          chatPreviewOpen = false;
                          chatPreviewSnapshot = null;
                          chatPreviewThreadId = "";
                          draw();
                        });
                  });
            }
          } catch (Exception e) {
            if (statusCard != null) {
              statusCard.post(
                  () -> {
                    loadingProjects = false;
                    draw();
                    DictationService.showNotice(
                        e.getMessage() != null ? e.getMessage() : "Could not load T3 projects.");
                  });
            }
          }
        });
  }

  private void openChatDropdown() {
    Credentials creds = new Credentials(this);
    if (!creds.t3Configured()) {
      openSetup();
      return;
    }
    if (loadingChats) return;
    int ticket = ++dropdownTicket;
    loadingChats = true;
    draw();
    DictationService.WORKER.submit(
        () -> {
          try {
            T3Client client = new T3Client(creds.readT3Url(), creds.readT3Token());
            T3Config config = new T3Config(this);
            List<T3Client.Project> projects = client.listProjects();
            T3Client.Project target = config.targetProject(projects);
            if (target == null) {
              throw new T3Client.T3Exception("No T3 projects found.", 0, false);
            }
            config.rememberProject(target);
            List<T3Client.ThreadInfo> threads = client.listThreads(target.id);

            String pinnedId = config.pinnedThreadId();
            if (!pinnedId.isEmpty()) {
              boolean found = false;
              for (T3Client.ThreadInfo info : threads) {
                if (pinnedId.equals(info.id)) {
                  config.setPinnedThread(info.id, info.title);
                  found = true;
                  break;
                }
              }
              if (!found && !client.threadExists(pinnedId)) {
                config.clearPinnedThread();
              }
            }

            if (statusCard != null) {
              statusCard.post(
                  () -> {
                    loadingChats = false;
                    draw();
                    if (ticket != dropdownTicket
                        || !isInputViewShown()
                        || !statusCard.isAttachedToWindow()) return;

                    T3Route route = T3Route.load(this);
                    String activePinnedId = config.pinnedThreadId();
                    String[] labels = new String[threads.size() + 2];
                    labels[0] = "Ask before sending";
                    labels[1] = "+ Start new chat";
                    int checked =
                        route == T3Route.PROMPT ? 0 : (route == T3Route.NEW_CHAT ? 1 : -1);
                    for (int i = 0; i < threads.size(); i++) {
                      T3Client.ThreadInfo t = threads.get(i);
                      String statusSuffix =
                          "running".equalsIgnoreCase(t.status)
                                  || "waiting".equalsIgnoreCase(t.status)
                              ? " · " + t.status
                              : "";
                      labels[i + 2] = t.title + statusSuffix;
                      if (t.id.equals(activePinnedId) && checked == -1) {
                        checked = i + 2;
                      }
                    }

                    int width = Math.max(dp(260), statusCard.getWidth());
                    showDropdown(
                        statusCard,
                        labels,
                        checked,
                        width,
                        index -> {
                          if (index == 0) {
                            T3Route.PROMPT.save(this);
                          } else if (index == 1) {
                            config.clearPinnedThread();
                            T3Route.NEW_CHAT.save(this);
                            chatPreviewOpen = false;
                            chatPreviewSnapshot = null;
                            chatPreviewThreadId = "";
                          } else {
                            T3Client.ThreadInfo chosen = threads.get(index - 2);
                            config.setPinnedThread(chosen.id, chosen.title);
                            T3Route.ACTIVE.save(this);
                            if (chatPreviewOpen) loadChatPreview(true);
                          }
                          draw();
                        });
                  });
            }
          } catch (Exception e) {
            if (statusCard != null) {
              statusCard.post(
                  () -> {
                    loadingChats = false;
                    draw();
                    DictationService.showNotice(
                        e.getMessage() != null ? e.getMessage() : "Could not load T3 chats.");
                  });
            }
          }
        });
  }

  private void toggleChatPreview() {
    T3Config config = new T3Config(this);
    if (config.pinnedThreadId().isEmpty()) {
      chatPreviewOpen = false;
      draw();
      return;
    }
    chatPreviewOpen = !chatPreviewOpen;
    if (chatPreviewOpen) {
      loadChatPreview(false);
    }
    draw();
  }

  private void loadChatPreview(boolean force) {
    T3Config config = new T3Config(this);
    String threadId = config.pinnedThreadId();
    if (threadId.isEmpty()) {
      chatPreviewOpen = false;
      draw();
      return;
    }
    if (!force && threadId.equals(chatPreviewThreadId) && chatPreviewSnapshot != null) {
      draw();
      return;
    }
    Credentials creds = new Credentials(this);
    if (!creds.t3Configured()) return;
    chatPreviewLoading = true;
    chatPreviewError = "";
    chatPreviewThreadId = threadId;
    draw();
    DictationService.WORKER.submit(
        () -> {
          try {
            T3Client client = new T3Client(creds.readT3Url(), creds.readT3Token());
            T3Client.ThreadSnapshot snap = client.readThreadSnapshot(threadId, 8);
            if (statusCard != null) {
              statusCard.post(
                  () -> {
                    chatPreviewLoading = false;
                    if (threadId.equals(new T3Config(this).pinnedThreadId())) {
                      chatPreviewSnapshot = snap;
                      chatPreviewError = "";
                      draw();
                    }
                  });
            }
          } catch (Exception e) {
            if (statusCard != null) {
              statusCard.post(
                  () -> {
                    chatPreviewLoading = false;
                    chatPreviewError =
                        e.getMessage() != null ? e.getMessage() : "Could not load chat messages.";
                    draw();
                  });
            }
          }
        });
  }

  private void showDropdown(
      View anchor, String[] items, int checkedIndex, int widthPx, IntConsumer onSelect) {
    if (!isInputViewShown() || !anchor.isAttachedToWindow()) return;
    dismissDropdown();
    Context themed = new android.view.ContextThemeWrapper(this, Appearance.style(this));
    ListPopupWindow popup = new ListPopupWindow(themed);
    popup.setAnchorView(anchor);
    popup.setModal(false);
    popup.setDropDownGravity(Gravity.START);
    popup.setWidth(widthPx);
    popup.setVerticalOffset(dp(4));
    if (items.length > 4) {
      popup.setHeight(Math.min(dp(224), items.length * dp(44) + dp(8)));
    }
    popup.setBackgroundDrawable(
        cardDrawable(Appearance.surface(this), Appearance.border(this), 14));
    popup.setAdapter(
        new ArrayAdapter<String>(themed, android.R.layout.simple_list_item_1, items) {
          @Override
          public View getView(int pos, View convertView, ViewGroup parent) {
            TextView tv =
                convertView instanceof TextView ? (TextView) convertView : new TextView(themed);
            boolean selected = pos == checkedIndex;
            tv.setText((selected ? "✓  " : "") + items[pos]);
            tv.setTextColor(selected ? Appearance.accent(VoiceKeyboard.this) : Appearance.ink(VoiceKeyboard.this));
            tv.setTypeface(
                Typeface.create(
                    "sans-serif-medium", selected ? Typeface.BOLD : Typeface.NORMAL));
            tv.setTextSize(13.5f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            tv.setPadding(dp(14), dp(10), dp(14), dp(10));
            tv.setMinHeight(dp(42));
            return tv;
          }
        });
    popup.setOnItemClickListener(
        (parent, view, pos, id) -> {
          haptic(view);
          popup.dismiss();
          if (activeDropdown == popup) activeDropdown = null;
          onSelect.accept(pos);
        });
    popup.setOnDismissListener(
        () -> {
          if (activeDropdown == popup) activeDropdown = null;
        });
    activeDropdown = popup;
    popup.show();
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
    dismissDropdown();
    editor = null;
    super.onFinishInputView(finishing);
  }

  @Override
  public void onFinishInput() {
    dismissDropdown();
    editor = null;
    currentPackage = null;
    super.onFinishInput();
  }

  @Override
  public void onDestroy() {
    dismissDropdown();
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

    if (!ready) {
      dismissDropdown();
    }

    int accent = Appearance.accent(this);
    int danger = Appearance.danger(this);
    int warning = Appearance.warning(this);
    int ink = Appearance.ink(this);

    message.setText(protectedField && ready ? "Dictation unavailable in this field" : notice);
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

    boolean t3Connected = new Credentials(this).t3Configured();
    T3Route route = T3Route.load(this);
    T3Config config = new T3Config(this);
    boolean t3Focused = isT3FocusedEditor();

    if (quickStrip != null) {
      quickStrip.setVisibility(ready ? View.VISIBLE : View.GONE);
      if (ready) {
        modeChip.setText("Engine: " + TranscriptionMode.load(this).shortLabel);
        outputChip.setText("Output: " + Output.load(this).shortLabel);
        if (t3Connected) {
          t3Chip.setVisibility(View.VISIBLE);
          t3Chip.setText(t3Focused ? "T3: Direct insert" : "T3: " + route.shortLabel);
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

    boolean showT3Bar = ready && t3Connected && route != T3Route.OFF && !t3Focused;
    if (t3TargetBar != null) {
      t3TargetBar.setVisibility(showT3Bar ? View.VISIBLE : View.GONE);
      if (showT3Bar) {
        projectBtn.setText(loadingProjects ? "Loading…" : config.targetSummary());
        String chatSummary = config.chatSummary();
        String chatLabel;
        if (loadingChats) {
          chatLabel = "Loading chats…";
        } else if (route == T3Route.NEW_CHAT) {
          chatLabel = "+ New chat";
        } else if (route == T3Route.PROMPT) {
          chatLabel = !chatSummary.isEmpty() ? "Ask · ★ " + chatSummary : "Ask before sending";
        } else {
          chatLabel = !chatSummary.isEmpty() ? "★ " + chatSummary : "+ New chat";
        }
        chatBtn.setText(chatLabel);
        boolean hasPinned = !config.pinnedThreadId().isEmpty();
        peekBtn.setVisibility(hasPinned ? View.VISIBLE : View.GONE);
        if (!hasPinned) chatPreviewOpen = false;
      }
    }

    if (chatPreviewCard != null) {
      boolean showPreview = showT3Bar && chatPreviewOpen && !config.pinnedThreadId().isEmpty();
      chatPreviewCard.setVisibility(showPreview ? View.VISIBLE : View.GONE);
      if (showPreview) {
        renderChatPreview(config);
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

  private void renderChatPreview(T3Config config) {
    String title = config.chatSummary();
    if (chatPreviewSnapshot != null && !chatPreviewSnapshot.title.isEmpty()) {
      title = chatPreviewSnapshot.title;
    }
    String statusTag =
        chatPreviewSnapshot != null && !chatPreviewSnapshot.status.isEmpty()
            ? " (" + chatPreviewSnapshot.status + ")"
            : "";
    chatPreviewTitle.setText("★ " + title + statusTag);

    chatPreviewBody.removeAllViews();
    Context themed = chatPreviewBody.getContext();
    if (chatPreviewLoading) {
      TextView loading = new TextView(themed);
      loading.setText("Loading recent messages…");
      loading.setTextColor(Appearance.inkMuted(this));
      loading.setTextSize(12.5f);
      chatPreviewBody.addView(loading);
      return;
    }
    if (!chatPreviewError.isEmpty()) {
      TextView err = new TextView(themed);
      err.setText(chatPreviewError);
      err.setTextColor(Appearance.danger(this));
      err.setTextSize(12.5f);
      chatPreviewBody.addView(err);
      return;
    }
    if (chatPreviewSnapshot == null || chatPreviewSnapshot.messages.isEmpty()) {
      TextView empty = new TextView(themed);
      empty.setText("No messages yet in this chat.");
      empty.setTextColor(Appearance.inkMuted(this));
      empty.setTextSize(12.5f);
      chatPreviewBody.addView(empty);
      return;
    }

    for (T3Client.ThreadMessage msg : chatPreviewSnapshot.messages) {
      boolean isUser = "user".equalsIgnoreCase(msg.role);
      LinearLayout bubble = new LinearLayout(themed);
      bubble.setOrientation(LinearLayout.VERTICAL);
      bubble.setPadding(dp(10), dp(7), dp(10), dp(7));
      bubble.setBackground(
          cardDrawable(
              isUser ? Appearance.accentSoft(this) : Appearance.surfaceAlt(this),
              isUser
                  ? Appearance.withAlpha(Appearance.accent(this), 72)
                  : Appearance.border(this),
              11));

      TextView roleView = new TextView(themed);
      roleView.setText(isUser ? "You" : (msg.role.isEmpty() ? "T3" : msg.role));
      roleView.setTextColor(isUser ? Appearance.accent(this) : Appearance.inkMuted(this));
      roleView.setTextSize(11);
      roleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      bubble.addView(roleView);

      TextView bodyView = new TextView(themed);
      bodyView.setText(msg.text);
      bodyView.setTextColor(Appearance.ink(this));
      bodyView.setTextSize(12.5f);
      bodyView.setMaxLines(4);
      bodyView.setEllipsize(TextUtils.TruncateAt.END);
      bubble.addView(bodyView);

      LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
      bp.bottomMargin = dp(6);
      chatPreviewBody.addView(bubble, bp);
    }
    chatPreviewScroll.post(() -> chatPreviewScroll.fullScroll(View.FOCUS_DOWN));
  }

  private void rebuildPicker(DictationService service) {
    pickerList.removeAllViews();
    Context themed = pickerList.getContext();
    int accent = Appearance.accent(this);
    int warning = Appearance.warning(this);
    String projName =
        service.pickerProject != null && !service.pickerProject.title.isEmpty()
            ? service.pickerProject.title
            : "T3";

    addPickerOption(
        themed,
        "+ New " + projName + " chat (default)",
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
      if (shown >= 30) break;
      String statusSuffix =
          "running".equalsIgnoreCase(thread.status) || "waiting".equalsIgnoreCase(thread.status)
              ? " · " + thread.status
              : "";
      addPickerOption(
          themed,
          "• " + thread.title + statusSuffix,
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
    dismissDropdown();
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
