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
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.function.IntConsumer;

public final class Setup extends Activity {
  private static final String STATE_TAB = "active_tab";

  private Credentials credentials;
  private ScrollView scroll;
  private LinearLayout[] tabPanels;
  private TextView[] tabButtons;
  private int activeTab = 0;

  private EditText key, t3Url, t3Token;
  private TextView status, t3Status, t3UrlSummary;
  private TextView readinessBadge, groqBadge, t3Badge;
  private TextView micStatusPill, imeStatusPill, engineStatusPill;
  private LinearLayout permissionRow;
  private Button micBtn, imeBtn, notifBtn, save, groqForgetBtn;
  private Button t3Save, t3EditBtn, t3Disconnect;
  private TextView t3ProjectValue, t3ChatValue, t3ModelValue, t3OutboxValue;
  private Spinner outputSpinner, engineSpinner, routeSpinner;
  private LinearLayout t3FormBox, t3ConnectedBar, t3OutboxRow;
  private TextView speechModelsValue, retryFailedValue, clearArchiveValue;
  private LinearLayout retryFailedRow;
  private int generation, t3Generation;
  private boolean t3Editing = false;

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
    states.addState(
        new int[] {android.R.attr.state_focused},
        roundedRect(Appearance.surfaceAlt(this), Appearance.accent(this), 2, 14));
    states.addState(
        new int[] {},
        roundedRect(Appearance.surfaceAlt(this), Appearance.border(this), 1, 14));
    field.setBackground(states);
    field.setTextColor(Appearance.ink(this));
    field.setHintTextColor(Appearance.inkMuted(this));
    field.setTextSize(14);
    field.setMinHeight(dp(46));
    field.setPadding(dp(14), dp(9), dp(14), dp(9));
  }

  private void showDialog(AlertDialog dialog) {
    dialog.show();
    if (dialog.getWindow() != null) {
      dialog
          .getWindow()
          .setBackgroundDrawable(
              new InsetDrawable(
                  roundedRect(Appearance.surface(this), Appearance.border(this), 1, 22), dp(14)));
    }
  }

  private LinearLayout card(LinearLayout parent) {
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(16), dp(14), dp(16), dp(14));
    box.setBackground(roundedRect(Appearance.surface(this), Appearance.border(this), 1, 20));
    box.setElevation(dp(1));
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.bottomMargin = dp(12);
    parent.addView(box, params);
    return box;
  }

  private LinearLayout groupedList(LinearLayout parent) {
    LinearLayout group = new LinearLayout(this);
    group.setOrientation(LinearLayout.VERTICAL);
    group.setBackground(roundedRect(Appearance.surfaceAlt(this), Appearance.border(this), 1, 15));
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.topMargin = dp(4);
    parent.addView(group, params);
    return group;
  }

  private View addDividerIfNeeded(LinearLayout group) {
    if (group.getChildCount() == 0) return null;
    View line = new View(this);
    line.setBackgroundColor(Appearance.border(this));
    group.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
    return line;
  }

  private TextView cardTitle(LinearLayout card, String title, TextView badgeOut) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    TextView heading = new TextView(this);
    heading.setText(title);
    heading.setTextColor(Appearance.ink(this));
    heading.setTextSize(17);
    heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    row.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
    if (badgeOut != null) {
      LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
      bp.setMarginStart(dp(8));
      row.addView(badgeOut, bp);
    }
    LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
    rp.bottomMargin = dp(10);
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

  private TextView statusNote(LinearLayout parent, String text) {
    TextView view = new TextView(this);
    view.setTextColor(Appearance.inkMuted(this));
    view.setTextSize(12.5f);
    view.setText(text);
    view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.topMargin = dp(6);
    params.bottomMargin = dp(8);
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
    view.setTextSize(14);
    view.setMinHeight(dp(46));
    view.setGravity(Gravity.CENTER);
    view.setPadding(dp(16), dp(6), dp(16), dp(6));
    view.setStateListAnimator(null);
    view.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(Appearance.withAlpha(0xffffffff, 64)),
            roundedRect(Appearance.accent(this), 0, 0, 14),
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
    view.setTextSize(13.5f);
    view.setMinHeight(dp(42));
    view.setMinWidth(0);
    view.setMinimumWidth(0);
    view.setGravity(Gravity.CENTER);
    view.setPadding(dp(12), dp(6), dp(12), dp(6));
    view.setStateListAnimator(null);
    view.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(Appearance.accentSoft(this)),
            roundedRect(Appearance.surfaceAlt(this), Appearance.border(this), 1, 13),
            null));
    if (iconRes != 0) {
      Drawable d = getDrawable(iconRes);
      if (d != null) {
        d = d.mutate();
        d.setBounds(0, 0, dp(16), dp(16));
        d.setTint(Appearance.accent(this));
        view.setCompoundDrawablesRelative(d, null, null, null);
        view.setCompoundDrawablePadding(dp(6));
      }
    }
    LinearLayout.LayoutParams params;
    if (parent.getOrientation() == LinearLayout.HORIZONTAL) {
      params = new LinearLayout.LayoutParams(0, -2, 1f);
      if (parent.getChildCount() > 0) params.setMarginStart(dp(8));
    } else {
      params = new LinearLayout.LayoutParams(-1, -2);
      params.bottomMargin = dp(8);
    }
    parent.addView(view, params);
    return view;
  }

  private Button dangerButton(LinearLayout parent, String name, Runnable click) {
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
    int danger = Appearance.danger(this);
    view.setTextColor(danger);
    view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    view.setTextSize(13.5f);
    view.setMinHeight(dp(42));
    view.setMinWidth(0);
    view.setMinimumWidth(0);
    view.setGravity(Gravity.CENTER);
    view.setPadding(dp(12), dp(6), dp(12), dp(6));
    view.setStateListAnimator(null);
    view.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(Appearance.dangerSoft(this)),
            roundedRect(Appearance.dangerSoft(this), Appearance.withAlpha(danger, 64), 1, 13),
            null));
    LinearLayout.LayoutParams params;
    if (parent.getOrientation() == LinearLayout.HORIZONTAL) {
      params = new LinearLayout.LayoutParams(0, -2, 1f);
      if (parent.getChildCount() > 0) params.setMarginStart(dp(8));
    } else {
      params = new LinearLayout.LayoutParams(-1, -2);
      params.bottomMargin = dp(6);
    }
    parent.addView(view, params);
    return view;
  }

  private LinearLayout rowShell(LinearLayout group) {
    View divider = addDividerIfNeeded(group);
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(dp(48));
    row.setPadding(dp(14), dp(8), dp(12), dp(8));
    row.setTag(divider);
    group.addView(row, new LinearLayout.LayoutParams(-1, -2));
    return row;
  }

  private TextView rowLabel(LinearLayout row, String label) {
    TextView tv = new TextView(this);
    tv.setText(label);
    tv.setTextColor(Appearance.ink(this));
    tv.setTextSize(14);
    tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    tv.setSingleLine(true);
    tv.setEllipsize(TextUtils.TruncateAt.END);
    row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
    return tv;
  }

  private ImageView chevronView() {
    ImageView iv = new ImageView(this);
    iv.setImageResource(R.drawable.ic_chevron_down);
    iv.setColorFilter(Appearance.inkMuted(this));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(18), dp(18));
    lp.setMarginStart(dp(2));
    iv.setLayoutParams(lp);
    return iv;
  }

  private ArrayAdapter<String> dropdownAdapter(String[] items, boolean rightSelectedText) {
    return new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
      @Override
      public View getView(int position, View convertView, ViewGroup parent) {
        TextView tv =
            convertView instanceof TextView ? (TextView) convertView : new TextView(Setup.this);
        tv.setLayoutParams(new ViewGroup.LayoutParams(-1, -2));
        tv.setText(items[position]);
        tv.setTextColor(Appearance.accent(Setup.this));
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setGravity(
            (rightSelectedText ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(dp(4), dp(4), dp(2), dp(4));
        return tv;
      }

      @Override
      public View getDropDownView(int position, View convertView, ViewGroup parent) {
        TextView tv =
            convertView instanceof TextView ? (TextView) convertView : new TextView(Setup.this);
        tv.setText(items[position]);
        tv.setTextColor(Appearance.ink(Setup.this));
        tv.setTextSize(14);
        tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
        tv.setMinHeight(dp(44));
        return tv;
      }
    };
  }

  private Spinner dropdownRow(
      LinearLayout group,
      String label,
      String[] items,
      int selectedIndex,
      IntConsumer onSelect) {
    LinearLayout row = rowShell(group);
    row.setBackground(
        new RippleDrawable(ColorStateList.valueOf(Appearance.accentSoft(this)), null, null));
    rowLabel(row, label);

    Spinner spinner = new Spinner(this, Spinner.MODE_DROPDOWN);
    spinner.setBackground(null);
    spinner.setPadding(0, 0, 0, 0);
    spinner.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    spinner.setDropDownVerticalOffset(dp(4));
    spinner.setPopupBackgroundDrawable(
        roundedRect(Appearance.surface(this), Appearance.border(this), 1, 14));
    spinner.setAdapter(dropdownAdapter(items, true));

    int safeIndex = Math.max(0, Math.min(items.length - 1, selectedIndex));
    int[] current = {safeIndex};
    spinner.setTag(current);
    spinner.setSelection(safeIndex, false);
    spinner.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          @Override
          public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
            if (pos == current[0]) return;
            current[0] = pos;
            row.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            onSelect.accept(pos);
          }

          @Override
          public void onNothingSelected(AdapterView<?> parent) {}
        });

    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
    sp.setMarginStart(dp(8));
    row.addView(spinner, sp);

    row.addView(chevronView());

    row.setOnClickListener(
        v -> {
          v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
          spinner.performClick();
        });
    return spinner;
  }

  private static void syncDropdown(Spinner spinner, int index) {
    if (spinner == null || spinner.getAdapter() == null) return;
    int safe = Math.max(0, Math.min(spinner.getAdapter().getCount() - 1, index));
    if (spinner.getTag() instanceof int[]) {
      ((int[]) spinner.getTag())[0] = safe;
    }
    if (spinner.getSelectedItemPosition() != safe) {
      spinner.setSelection(safe, false);
    }
  }

  private TextView actionRow(
      LinearLayout group, String label, String initialValue, boolean dropdownChevron, Runnable onClick) {
    LinearLayout row = rowShell(group);
    row.setBackground(
        new RippleDrawable(ColorStateList.valueOf(Appearance.accentSoft(this)), null, null));
    rowLabel(row, label);

    TextView value = new TextView(this);
    value.setText(initialValue);
    value.setTextColor(Appearance.inkMuted(this));
    value.setTextSize(13.5f);
    value.setSingleLine(true);
    value.setEllipsize(TextUtils.TruncateAt.END);
    value.setMaxWidth(dp(170));
    value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-2, -2);
    vp.setMarginStart(dp(8));
    row.addView(value, vp);

    if (dropdownChevron) {
      row.addView(chevronView());
    }

    row.setOnClickListener(
        v -> {
          v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
          onClick.run();
        });
    return value;
  }

  private void switchRow(
      LinearLayout group,
      String label,
      boolean checked,
      android.widget.CompoundButton.OnCheckedChangeListener listener) {
    LinearLayout row = rowShell(group);
    rowLabel(row, label);
    Switch sw = new Switch(this);
    sw.setChecked(checked);
    sw.setOnCheckedChangeListener(listener);
    row.addView(sw);
    row.setOnClickListener(v -> sw.toggle());
  }

  private void showAnchoredDropdown(
      View anchor, String[] items, IntConsumer onSelect) {
    if (isDestroyed() || !anchor.isAttachedToWindow()) return;
    ListPopupWindow popup = new ListPopupWindow(this);
    popup.setAnchorView(anchor);
    popup.setModal(true);
    popup.setWidth(Math.max(dp(220), anchor.getWidth()));
    popup.setVerticalOffset(dp(2));
    popup.setBackgroundDrawable(
        roundedRect(Appearance.surface(this), Appearance.border(this), 1, 14));
    popup.setAdapter(
        new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, items) {
          @Override
          public View getView(int pos, View convertView, ViewGroup parent) {
            TextView tv =
                convertView instanceof TextView
                    ? (TextView) convertView
                    : new TextView(Setup.this);
            tv.setText(items[pos]);
            tv.setTextColor(Appearance.ink(Setup.this));
            tv.setTextSize(14);
            tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            tv.setPadding(dp(16), dp(12), dp(16), dp(12));
            tv.setMinHeight(dp(44));
            return tv;
          }
        });
    popup.setOnItemClickListener(
        (parent, view, pos, id) -> {
          popup.dismiss();
          onSelect.accept(pos);
        });
    popup.show();
  }

  @Override
  public void onCreate(Bundle state) {
    setTheme(Appearance.style(this));
    super.onCreate(state);
    if (state != null) activeTab = Math.max(0, Math.min(2, state.getInt(STATE_TAB, 0)));
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    credentials = new Credentials(this);

    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(Appearance.paper(this));
    root.setFocusableInTouchMode(true);
    root.setOnApplyWindowInsetsListener(
        (v, i) -> {
          v.setPadding(
              i.getSystemWindowInsetLeft(),
              i.getSystemWindowInsetTop(),
              i.getSystemWindowInsetRight(),
              i.getSystemWindowInsetBottom());
          return i.consumeSystemWindowInsets();
        });

    buildTopBar(root);
    buildTabBar(root);

    scroll = new ScrollView(this);
    scroll.setClipToPadding(false);
    LinearLayout body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(dp(16), dp(4), dp(16), dp(24));
    scroll.addView(body);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
    setContentView(root);
    Appearance.applySystemBars(this);

    tabPanels = new LinearLayout[3];
    for (int i = 0; i < 3; i++) {
      tabPanels[i] = new LinearLayout(this);
      tabPanels[i].setOrientation(LinearLayout.VERTICAL);
      body.addView(tabPanels[i], new LinearLayout.LayoutParams(-1, -2));
    }

    buildDictateTab(tabPanels[0]);
    buildConnectTab(tabPanels[1]);
    buildSettingsTab(tabPanels[2]);

    selectTab(activeTab);
    refreshStatusUi();
  }

  @Override
  protected void onSaveInstanceState(Bundle outState) {
    super.onSaveInstanceState(outState);
    outState.putInt(STATE_TAB, activeTab);
  }

  private void buildTopBar(LinearLayout root) {
    LinearLayout bar = new LinearLayout(this);
    bar.setOrientation(LinearLayout.HORIZONTAL);
    bar.setGravity(Gravity.CENTER_VERTICAL);
    bar.setPadding(dp(16), dp(14), dp(16), dp(10));

    ImageView mark = new ImageView(this);
    mark.setImageResource(R.drawable.soundmark);
    mark.setColorFilter(Appearance.accent(this));
    mark.setPadding(dp(8), dp(8), dp(8), dp(8));
    mark.setBackground(
        roundedRect(
            Appearance.accentSoft(this),
            Appearance.withAlpha(Appearance.accent(this), 64),
            1,
            12));
    LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(36), dp(36));
    markParams.setMarginEnd(dp(10));
    bar.addView(mark, markParams);

    TextView title = new TextView(this);
    title.setText("Kotodama Pocket");
    title.setTextColor(Appearance.ink(this));
    title.setTextSize(20);
    title.setTypeface(Typeface.SERIF, Typeface.BOLD);
    bar.addView(title);

    TextView versionPill = pillBadge("v" + appVersionName());
    styleBadge(
        versionPill,
        "v" + appVersionName(),
        Appearance.surfaceAlt(this),
        Appearance.inkMuted(this));
    LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-2, -2);
    vp.setMarginStart(dp(8));
    bar.addView(versionPill, vp);

    View spacer = new View(this);
    bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

    readinessBadge = pillBadge("…");
    readinessBadge.setOnClickListener(v -> selectTab(0));
    bar.addView(readinessBadge);

    root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
  }

  private void buildTabBar(LinearLayout root) {
    LinearLayout strip = new LinearLayout(this);
    strip.setOrientation(LinearLayout.HORIZONTAL);
    strip.setPadding(dp(4), dp(4), dp(4), dp(4));
    strip.setBackground(roundedRect(Appearance.surfaceAlt(this), Appearance.border(this), 1, 16));
    LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(-1, -2);
    stripParams.setMargins(dp(16), 0, dp(16), dp(10));

    String[] names = {"Dictate", "Connect", "Settings"};
    tabButtons = new TextView[names.length];
    for (int i = 0; i < names.length; i++) {
      final int idx = i;
      TextView tab = new TextView(this);
      tab.setText(names[i]);
      tab.setTextSize(13.5f);
      tab.setGravity(Gravity.CENTER);
      tab.setPadding(dp(8), dp(9), dp(8), dp(9));
      tab.setSingleLine(true);
      tab.setOnClickListener(
          v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            selectTab(idx);
          });
      strip.addView(tab, new LinearLayout.LayoutParams(0, -2, 1f));
      tabButtons[i] = tab;
    }
    root.addView(strip, stripParams);
  }

  private void selectTab(int index) {
    activeTab = index;
    for (int i = 0; i < tabPanels.length; i++) {
      boolean active = i == index;
      tabPanels[i].setVisibility(active ? View.VISIBLE : View.GONE);
      TextView btn = tabButtons[i];
      btn.setTextColor(active ? Appearance.ink(this) : Appearance.inkMuted(this));
      btn.setTypeface(
          Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
      btn.setBackground(
          active ? roundedRect(Appearance.surface(this), Appearance.border(this), 1, 12) : null);
      btn.setElevation(active ? dp(1) : 0);
    }
    if (scroll != null) scroll.scrollTo(0, 0);
  }

  private void buildDictateTab(LinearLayout parent) {
    // Compact status + setup actions card
    LinearLayout statusCard = card(parent);
    LinearLayout checksRow = new LinearLayout(this);
    checksRow.setOrientation(LinearLayout.HORIZONTAL);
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
    statusCard.addView(checksRow, new LinearLayout.LayoutParams(-1, -2));

    permissionRow = new LinearLayout(this);
    permissionRow.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams permParams = new LinearLayout.LayoutParams(-1, -2);
    permParams.topMargin = dp(10);
    micBtn =
        tonalButton(
            permissionRow,
            "Allow microphone",
            R.drawable.ic_mic,
            () -> requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1));
    imeBtn =
        tonalButton(
            permissionRow,
            "Enable keyboard",
            R.drawable.ic_keyboard,
            () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
    statusCard.addView(permissionRow, permParams);

    if (Build.VERSION.SDK_INT >= 33) {
      notifBtn =
          tonalButton(
              statusCard,
              "Allow recording notifications",
              R.drawable.ic_warning,
              () -> requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 2));
      LinearLayout.LayoutParams np = (LinearLayout.LayoutParams) notifBtn.getLayoutParams();
      np.topMargin = dp(8);
      np.bottomMargin = 0;
    }

    // Sandbox & Quick Dropdowns Card
    LinearLayout c = card(parent);
    cardTitle(c, "Test & Route", null);

    EditText sample = new EditText(this);
    sample.setHint("Try dictation");
    sample.setMinLines(2);
    sample.setMaxLines(4);
    sample.setGravity(Gravity.TOP | Gravity.START);
    roundedField(sample);
    LinearLayout.LayoutParams sampleParams = new LinearLayout.LayoutParams(-1, -2);
    sampleParams.bottomMargin = dp(10);
    c.addView(sample, sampleParams);

    LinearLayout quickGroup = groupedList(c);
    Output[] outputs = Output.values();
    String[] outLabels = new String[outputs.length];
    for (int i = 0; i < outputs.length; i++) outLabels[i] = outputs[i].shortLabel;
    outputSpinner =
        dropdownRow(
            quickGroup,
            "Output",
            outLabels,
            Output.load(this).ordinal(),
            pos -> outputs[pos].save(this));

    TranscriptionMode[] txModes = TranscriptionMode.values();
    String[] txLabels = new String[txModes.length];
    for (int i = 0; i < txModes.length; i++) txLabels[i] = txModes[i].shortLabel;
    engineSpinner =
        dropdownRow(
            quickGroup,
            "Engine",
            txLabels,
            TranscriptionMode.load(this).ordinal(),
            pos -> {
              txModes[pos].save(this);
              refreshStatusUi();
            });

    Button switchIme =
        tonalButton(
            c,
            "Choose keyboard",
            0,
            () -> getSystemService(InputMethodManager.class).showInputMethodPicker());
    LinearLayout.LayoutParams sp = (LinearLayout.LayoutParams) switchIme.getLayoutParams();
    sp.topMargin = dp(10);
    sp.bottomMargin = 0;
  }

  private void buildConnectTab(LinearLayout parent) {
    // Groq Card
    LinearLayout groqCard = card(parent);
    groqBadge = pillBadge("—");
    cardTitle(groqCard, "Groq", groqBadge);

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
    LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(-1, -2);
    keyParams.bottomMargin = dp(8);
    groqCard.addView(key, keyParams);

    status =
        statusNote(
            groqCard, credentials.configured() ? getString(R.string.connected) : "");
    save = primaryButton(groqCard, "Test and save key", this::connect);

    LinearLayout groqActions = new LinearLayout(this);
    groqActions.setOrientation(LinearLayout.HORIZONTAL);
    tonalButton(
        groqActions,
        "Get key",
        0,
        () -> {
          try {
            startActivity(
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://console.groq.com/keys")));
          } catch (ActivityNotFoundException e) {
            status.setVisibility(View.VISIBLE);
            status.setText(R.string.get_key_browser);
          }
        });
    tonalButton(groqActions, "Models", 0, this::chooseModels);
    groqForgetBtn =
        dangerButton(
            groqActions,
            "Forget",
            () -> {
              generation++;
              boolean removed = credentials.clear();
              key.setText("");
              save.setEnabled(true);
              status.setVisibility(View.VISIBLE);
              status.setText(removed ? R.string.key_removed : R.string.remove_failed);
              refreshStatusUi();
            });
    groqCard.addView(groqActions, new LinearLayout.LayoutParams(-1, -2));

    // T3 Code Card
    LinearLayout t3Card = card(parent);
    t3Badge = pillBadge("Optional");
    cardTitle(t3Card, "T3 Code", t3Badge);

    t3ConnectedBar = new LinearLayout(this);
    t3ConnectedBar.setOrientation(LinearLayout.VERTICAL);
    LinearLayout urlRow = new LinearLayout(this);
    urlRow.setOrientation(LinearLayout.HORIZONTAL);
    urlRow.setGravity(Gravity.CENTER_VERTICAL);
    t3UrlSummary = new TextView(this);
    t3UrlSummary.setTextColor(Appearance.ink(this));
    t3UrlSummary.setTextSize(13.5f);
    t3UrlSummary.setSingleLine(true);
    t3UrlSummary.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    urlRow.addView(t3UrlSummary, new LinearLayout.LayoutParams(0, -2, 1f));
    t3ConnectedBar.addView(urlRow, new LinearLayout.LayoutParams(-1, -2));

    LinearLayout connBtns = new LinearLayout(this);
    connBtns.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams cbp = new LinearLayout.LayoutParams(-1, -2);
    cbp.topMargin = dp(8);
    cbp.bottomMargin = dp(8);
    t3EditBtn =
        tonalButton(
            connBtns,
            "Re-pair",
            0,
            () -> {
              t3Editing = !t3Editing;
              t3EditBtn.setText(t3Editing ? "Hide" : "Re-pair");
              refreshT3Ui();
            });
    t3Disconnect = dangerButton(connBtns, "Disconnect", this::disconnectT3);
    t3ConnectedBar.addView(connBtns, cbp);
    t3Card.addView(t3ConnectedBar, new LinearLayout.LayoutParams(-1, -2));

    t3FormBox = new LinearLayout(this);
    t3FormBox.setOrientation(LinearLayout.VERTICAL);
    t3Url = new EditText(this);
    t3Url.setSingleLine();
    t3Url.setImeOptions(EditorInfo.IME_ACTION_NEXT);
    t3Url.setHint("Server URL or t3:// pair link");
    t3Url.setText(credentials.readT3Url());
    roundedField(t3Url);
    LinearLayout.LayoutParams t3UrlParams = new LinearLayout.LayoutParams(-1, -2);
    t3UrlParams.bottomMargin = dp(8);
    t3FormBox.addView(t3Url, t3UrlParams);

    t3Token = new EditText(this);
    t3Token.setSingleLine();
    t3Token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    t3Token.setImeOptions(EditorInfo.IME_ACTION_DONE);
    t3Token.setSaveEnabled(false);
    t3Token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    t3Token.setHint("Pairing code or token");
    t3Token.setOnEditorActionListener(
        (v, actionId, ev) -> {
          if (actionId == EditorInfo.IME_ACTION_DONE) {
            connectT3();
            return true;
          }
          return false;
        });
    roundedField(t3Token);
    LinearLayout.LayoutParams t3TokParams = new LinearLayout.LayoutParams(-1, -2);
    t3TokParams.bottomMargin = dp(8);
    t3FormBox.addView(t3Token, t3TokParams);

    t3Status = statusNote(t3FormBox, "");
    t3Save = primaryButton(t3FormBox, "Connect T3", this::connectT3);
    t3Card.addView(t3FormBox, new LinearLayout.LayoutParams(-1, -2));

    // T3 routing & target dropdown group
    LinearLayout t3Group = groupedList(t3Card);
    T3Route[] routes = T3Route.values();
    String[] routeLabels = new String[routes.length];
    for (int i = 0; i < routes.length; i++) routeLabels[i] = routes[i].shortLabel;
    routeSpinner =
        dropdownRow(
            t3Group,
            "Route",
            routeLabels,
            T3Route.load(this).ordinal(),
            pos -> routes[pos].save(this));

    t3ProjectValue = actionRow(t3Group, "Project", "Latest", true, this::chooseT3Project);
    t3ChatValue = actionRow(t3Group, "Pinned chat", "Auto", true, this::chooseT3Chat);
    t3ModelValue = actionRow(t3Group, "Model & timer", "Default", false, this::configureT3Options);

    t3OutboxValue =
        actionRow(t3Group, "Pending outbox", "0", false, this::retryT3Outbox);
    t3OutboxRow = (LinearLayout) t3OutboxValue.getParent();
  }

  private void buildSettingsTab(LinearLayout parent) {
    LinearLayout displayCard = card(parent);
    cardTitle(displayCard, "Display", null);

    LinearLayout displayGroup = groupedList(displayCard);
    dropdownRow(
        displayGroup,
        "Theme",
        Appearance.OPTIONS,
        Appearance.mode(this),
        pos -> {
          Appearance.select(this, pos);
          recreate();
        });

    if (Build.VERSION.SDK_INT >= 31) {
      switchRow(
          displayGroup,
          "Device colors",
          Appearance.dynamic(this),
          (v, checked) -> {
            getSharedPreferences("display", 0).edit().putBoolean("dynamic", checked).apply();
            recreate();
          });
    }

    speechModelsValue =
        actionRow(displayGroup, "Speech models", Models.load(this).speech, false, this::chooseModels);

    LinearLayout audioCard = card(parent);
    cardTitle(audioCard, "Audio & Logs", null);

    LinearLayout audioGroup = groupedList(audioCard);
    switchRow(
        audioGroup,
        "Keep source audio",
        AudioStore.keepAudio(this),
        (v, checked) -> AudioStore.setKeepAudio(this, checked));

    retryFailedValue = actionRow(audioGroup, "Retry failed", "None", false, this::retryFailedDictations);
    retryFailedRow = (LinearLayout) retryFailedValue.getParent();
    clearArchiveValue = actionRow(audioGroup, "Archived audio", "None", false, this::clearArchivedAudio);
    actionRow(audioGroup, "Failure log", "View", false, this::viewFailureLog);
  }

  private String appVersionName() {
    try {
      String name = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
      return name != null ? name : "1.6";
    } catch (Exception e) {
      return "1.6";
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

    if (micBtn != null) micBtn.setVisibility(micOk ? View.GONE : View.VISIBLE);
    if (imeBtn != null) imeBtn.setVisibility(imeEnabled ? View.GONE : View.VISIBLE);
    if (permissionRow != null) {
      permissionRow.setVisibility(!micOk || !imeEnabled ? View.VISIBLE : View.GONE);
    }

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
        micOk ? "✓ Mic" : "! Mic",
        micOk ? okFill : warnFill,
        micOk ? okInk : warnInk);
    micStatusPill.setGravity(Gravity.CENTER);

    styleBadge(
        imeStatusPill,
        imeDefault ? "✓ Active" : (imeEnabled ? "✓ Enabled" : "! Enable"),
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
        allReady ? "Ready" : "Setup",
        allReady ? okFill : warnFill,
        allReady ? okInk : warnInk);

    styleBadge(
        groqBadge,
        hasGroq ? "Connected" : (txMode == TranscriptionMode.LOCAL ? "Optional" : "Required"),
        hasGroq ? okFill : mutedFill,
        hasGroq ? okInk : mutedInk);

    if (groqForgetBtn != null) {
      groqForgetBtn.setVisibility(hasGroq ? View.VISIBLE : View.GONE);
    }
    if (status != null) {
      boolean empty = TextUtils.isEmpty(status.getText());
      status.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    refreshAudioButtons();
  }

  private void refreshAudioButtons() {
    AudioStore store = AudioStore.fromContext(this);
    int waiting = store.countWaitingRetry();
    int archived = store.listArchived().size();
    if (retryFailedValue != null) {
      retryFailedValue.setText(waiting == 0 ? "None" : waiting + " clip(s)");
      retryFailedValue.setTextColor(
          waiting > 0 ? Appearance.warning(this) : Appearance.inkMuted(this));
    }
    if (clearArchiveValue != null) {
      clearArchiveValue.setText(archived == 0 ? "Empty" : "Clear (" + archived + ")");
      clearArchiveValue.setTextColor(
          archived > 0 ? Appearance.accent(this) : Appearance.inkMuted(this));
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

    if (t3ConnectedBar != null) t3ConnectedBar.setVisibility(t3Ok ? View.VISIBLE : View.GONE);
    if (t3FormBox != null) t3FormBox.setVisibility(!t3Ok || t3Editing ? View.VISIBLE : View.GONE);
    if (t3UrlSummary != null && t3Ok) t3UrlSummary.setText(credentials.readT3Url());

    if (t3Status != null) {
      boolean empty = TextUtils.isEmpty(t3Status.getText());
      t3Status.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    if (t3ProjectValue != null) t3ProjectValue.setText(config.targetSummary());
    syncDropdown(outputSpinner, Output.load(this).ordinal());
    syncDropdown(engineSpinner, TranscriptionMode.load(this).ordinal());
    syncDropdown(routeSpinner, T3Route.load(this).ordinal());
    if (t3ChatValue != null) {
      String pinnedTitle = config.pinnedThreadTitle();
      String pinnedId = config.pinnedThreadId();
      t3ChatValue.setText(
          pinnedId.isEmpty()
              ? "Auto"
              : (!pinnedTitle.isEmpty()
                  ? pinnedTitle
                  : pinnedId.substring(0, Math.min(8, pinnedId.length()))));
    }
    if (t3ModelValue != null) {
      String model =
          config.overrideModel().isEmpty()
              ? T3Config.DEFAULT_KOTODAMA_MODEL
              : config.overrideModel();
      t3ModelValue.setText(model + " · " + config.pickerTimeoutSeconds() + "s");
    }
    if (t3OutboxRow != null && t3OutboxValue != null) {
      int outboxCount = T3Outbox.fromContext(this).count();
      int vis = outboxCount > 0 ? View.VISIBLE : View.GONE;
      t3OutboxRow.setVisibility(vis);
      if (t3OutboxRow.getTag() instanceof View) ((View) t3OutboxRow.getTag()).setVisibility(vis);
      t3OutboxValue.setText(outboxCount + " queued");
      t3OutboxValue.setTextColor(Appearance.warning(this));
    }
  }

  private void connectT3() {
    String urlText = t3Url.getText().toString().trim();
    String tokenText = t3Token.getText().toString().trim();
    T3Client.PairingInput parsed;
    try {
      parsed = T3Client.parsePairingInput(urlText, tokenText);
    } catch (T3Client.T3Exception e) {
      t3Status.setVisibility(View.VISIBLE);
      t3Status.setTextColor(Appearance.danger(this));
      t3Status.setText(e.getMessage());
      return;
    }
    int attempt = ++t3Generation;
    t3Save.setEnabled(false);
    t3Status.setVisibility(View.VISIBLE);
    t3Status.setTextColor(Appearance.inkMuted(this));
    t3Status.setText("Connecting…");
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
                        t3Status.setText("");
                        t3Editing = false;
                        if (t3EditBtn != null) t3EditBtn.setText("Re-pair");
                        refreshStatusUi();
                        toast("T3 Code connected.");
                      } catch (Exception e) {
                        t3Status.setVisibility(View.VISIBLE);
                        t3Status.setTextColor(Appearance.danger(this));
                        t3Status.setText(R.string.storage_failed);
                      }
                      t3Save.setEnabled(true);
                    });
              } catch (Exception e) {
                runOnUiThread(
                    () -> {
                      if (attempt == t3Generation && !isDestroyed()) {
                        t3Status.setVisibility(View.VISIBLE);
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
    t3Editing = false;
    credentials.clearT3();
    new T3Config(this).clearPinnedThread();
    t3Url.setText("");
    t3Token.setText("");
    t3Status.setText("");
    t3Save.setEnabled(true);
    refreshStatusUi();
    toast("T3 Code disconnected.");
  }

  private void chooseT3Project() {
    if (!credentials.t3Configured()) {
      toast("Connect T3 first.");
      return;
    }
    View anchor = (View) t3ProjectValue.getParent();
    t3ProjectValue.setText("Loading…");
    DictationService.WORKER.submit(
        () -> {
          try {
            T3Client client = new T3Client(credentials.readT3Url(), credentials.readT3Token());
            java.util.List<T3Client.Project> projects = client.listProjects();
            runOnUiThread(
                () -> {
                  if (isDestroyed()) return;
                  refreshT3Ui();
                  T3Config config = new T3Config(this);
                  String[] labels = new String[projects.size() + 1];
                  labels[0] = "★ Latest active";
                  for (int i = 0; i < projects.size(); i++) {
                    T3Client.Project p = projects.get(i);
                    labels[i + 1] =
                        p.title + (T3Config.isKotodamaProject(p) ? " (Kotodama)" : "");
                  }
                  showAnchoredDropdown(
                      anchor,
                      labels,
                      index -> {
                        if (index == 0) {
                          config.useLatestProject();
                        } else {
                          config.selectProject(projects.get(index - 1));
                        }
                        refreshT3Ui();
                      });
                });
          } catch (Exception e) {
            runOnUiThread(
                () -> {
                  if (!isDestroyed()) {
                    refreshT3Ui();
                    toast(e.getMessage() != null ? e.getMessage() : "Could not list projects.");
                  }
                });
          }
        });
  }

  private void chooseT3Chat() {
    if (!credentials.t3Configured()) {
      toast("Connect T3 first.");
      return;
    }
    View anchor = (View) t3ChatValue.getParent();
    t3ChatValue.setText("Loading…");
    DictationService.WORKER.submit(
        () -> {
          try {
            T3Client client = new T3Client(credentials.readT3Url(), credentials.readT3Token());
            T3Config config = new T3Config(this);
            java.util.List<T3Client.Project> projects = client.listProjects();
            T3Client.Project target = config.targetProject(projects);
            if (target == null) throw new T3Client.T3Exception("No T3 projects found.", 0, false);
            java.util.List<T3Client.ThreadInfo> threads = client.listThreads(target.id);
            runOnUiThread(
                () -> {
                  if (isDestroyed()) return;
                  refreshT3Ui();
                  String pinnedId = config.pinnedThreadId();
                  String[] labels = new String[threads.size() + 1];
                  labels[0] = "+ Auto / fresh chat";
                  for (int i = 0; i < threads.size(); i++) {
                    T3Client.ThreadInfo t = threads.get(i);
                    String prefix = t.id.equals(pinnedId) ? "★ " : "";
                    String suffix =
                        "running".equalsIgnoreCase(t.status) || "waiting".equalsIgnoreCase(t.status)
                            ? " · " + t.status
                            : "";
                    labels[i + 1] = prefix + t.title + suffix;
                  }
                  showAnchoredDropdown(
                      anchor,
                      labels,
                      index -> {
                        if (index == 0) {
                          config.clearPinnedThread();
                        } else {
                          T3Client.ThreadInfo chosen = threads.get(index - 1);
                          config.setPinnedThread(chosen.id, chosen.title);
                          T3Route cur = T3Route.load(this);
                          if (cur == T3Route.NEW_CHAT || cur == T3Route.OFF) {
                            T3Route.ACTIVE.save(this);
                          }
                        }
                        refreshT3Ui();
                      });
                });
          } catch (Exception e) {
            runOnUiThread(
                () -> {
                  if (!isDestroyed()) {
                    refreshT3Ui();
                    toast(e.getMessage() != null ? e.getMessage() : "Could not load chats.");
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
        modelField(form, "Provider (" + T3Config.DEFAULT_KOTODAMA_PROVIDER + ")", config.overrideProvider());
    EditText modelField =
        modelField(form, "Model (" + T3Config.DEFAULT_KOTODAMA_MODEL + ")", config.overrideModel());
    EditText timeoutField =
        modelField(form, "Picker countdown (s, 0 = manual)", String.valueOf(config.pickerTimeoutSeconds()));
    timeoutField.setInputType(InputType.TYPE_CLASS_NUMBER);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("T3 Model & Picker")
            .setView(form)
            .setPositiveButton("Save", null)
            .setNeutralButton(
                "Defaults",
                (d, w) -> {
                  config.setModelOverride("", "");
                  config.setPickerTimeoutSeconds(T3Config.DEFAULT_PICKER_TIMEOUT_SECONDS);
                  refreshT3Ui();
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
                toast("Enter a valid number.");
                return;
              }
              refreshT3Ui();
              dialog.dismiss();
            });
  }

  private void retryT3Outbox() {
    if (!credentials.t3Configured()) {
      toast("Connect T3 first.");
      return;
    }
    T3Outbox outbox = T3Outbox.fromContext(this);
    if (outbox.count() == 0) {
      toast("Outbox empty.");
      return;
    }
    t3OutboxValue.setText("Sending…");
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
                refreshStatusUi();
                StringBuilder msg = new StringBuilder("Sent: ").append(res.sent);
                if (res.failed > 0) msg.append("\nPending: ").append(res.failed);
                if (res.lastError != null) msg.append("\nError: ").append(res.lastError);
                showDialog(
                    new AlertDialog.Builder(this)
                        .setTitle("T3 Outbox")
                        .setMessage(msg.toString())
                        .setPositiveButton("OK", null)
                        .create());
              });
        });
  }

  private void clearArchivedAudio() {
    int removed = AudioStore.fromContext(this).clearArchive();
    refreshAudioButtons();
    toast(removed == 0 ? "No archived clips." : "Removed " + removed + " clip(s).");
  }

  private void retryFailedDictations() {
    AudioStore store = AudioStore.fromContext(this);
    java.util.List<java.io.File> queue = new java.util.ArrayList<>();
    queue.addAll(store.listFailed());
    queue.addAll(store.listPending());
    if (queue.isEmpty()) {
      toast("No failed clips.");
      return;
    }
    retryFailedRow.setEnabled(false);
    retryFailedValue.setText("Retrying…");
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
                retryFailedRow.setEnabled(true);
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
                if (errText != null) summary.append("\nError: ").append(errText);
                if (!combined.isEmpty()) summary.append("\n\nCopied to clipboard.");
                showDialog(
                    new AlertDialog.Builder(this)
                        .setTitle("Retry")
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
            .setTitle("Failure Log")
            .setMessage(message)
            .setNeutralButton(
                "Clear",
                (d, w) -> {
                  log.clear();
                  toast("Log cleared.");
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
    EditText speech = modelField(form, "Speech model", active.speech);
    EditText cleanup = modelField(form, "Cleanup model", active.cleanup);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Groq Models")
            .setView(form)
            .setPositiveButton("Save", null)
            .setNeutralButton(
                "Defaults",
                (d, w) -> {
                  new Models("", "").save(this);
                  if (speechModelsValue != null) {
                    speechModelsValue.setText(Models.load(this).speech);
                  }
                })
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
                toast("Enter a valid model ID.");
                return;
              }
              chosen.save(this);
              if (speechModelsValue != null) speechModelsValue.setText(chosen.speech);
              dialog.dismiss();
            });
  }

  private EditText modelField(LinearLayout form, String title, String value) {
    TextView name = new TextView(this);
    name.setText(title);
    name.setTextColor(Appearance.inkMuted(this));
    name.setTextSize(12.5f);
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
            : "Enable Microphone in Android Settings.");
  }

  private void connect() {
    String token = key.getText().toString().trim();
    if (token.isEmpty()) {
      status.setVisibility(View.VISIBLE);
      status.setTextColor(Appearance.warning(this));
      status.setText(R.string.enter_key);
      return;
    }
    int attempt = ++generation;
    save.setEnabled(false);
    status.setVisibility(View.VISIBLE);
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
                        status.setVisibility(View.VISIBLE);
                        status.setTextColor(Appearance.success(this));
                        status.setText(R.string.connected);
                        refreshStatusUi();
                      } catch (Exception e) {
                        status.setVisibility(View.VISIBLE);
                        status.setTextColor(Appearance.danger(this));
                        status.setText(R.string.storage_failed);
                      }
                      save.setEnabled(true);
                    });
              } catch (Exception e) {
                runOnUiThread(
                    () -> {
                      if (attempt == generation && !isDestroyed()) {
                        status.setVisibility(View.VISIBLE);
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
