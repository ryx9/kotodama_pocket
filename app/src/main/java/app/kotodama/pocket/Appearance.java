package app.kotodama.pocket;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;

final class Appearance {
  static final String[] OPTIONS = {"System default", "Light", "Dark"};

  static int mode(Context c) {
    return c.getSharedPreferences("display", 0).getInt("mode", 0);
  }

  static void select(Context c, int mode) {
    c.getSharedPreferences("display", 0).edit().putInt("mode", mode).apply();
  }

  static boolean dark(Context c) {
    int mode = mode(c);
    return mode == 2
        || (mode == 0
            && (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES);
  }

  static int style(Context c) {
    if (dynamic(c)) return dark(c) ? R.style.PocketDarkDynamic : R.style.PocketLightDynamic;
    return dark(c) ? R.style.PocketDark : R.style.PocketLight;
  }

  static boolean dynamic(Context c) {
    return Build.VERSION.SDK_INT >= 31
        && c.getSharedPreferences("display", 0).getBoolean("dynamic", true);
  }

  static int accent(Context c) {
    if (dynamic(c))
      return c.getColor(
          dark(c) ? android.R.color.system_accent1_200 : android.R.color.system_accent1_700);
    return dark(c) ? 0xff8ce0c5 : 0xff1b6354;
  }

  static int paper(Context c) {
    if (dynamic(c))
      return c.getColor(
          dark(c) ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_50);
    return dark(c) ? 0xff111d19 : 0xfff8f5ee;
  }

  static int surface(Context c) {
    if (dynamic(c)) {
      return dark(c)
          ? blend(paper(c), 0xffffffff, 0.06f)
          : c.getColor(android.R.color.system_neutral1_0);
    }
    return dark(c) ? 0xff1a2b26 : 0xffffffff;
  }

  static int surfaceAlt(Context c) {
    return blend(paper(c), accent(c), dark(c) ? 0.11f : 0.07f);
  }

  static int border(Context c) {
    return withAlpha(ink(c), dark(c) ? 32 : 24);
  }

  static int ink(Context c) {
    if (dynamic(c))
      return c.getColor(
          dark(c) ? android.R.color.system_neutral1_50 : android.R.color.system_neutral1_900);
    return dark(c) ? 0xffe4f0eb : 0xff15342d;
  }

  static int inkMuted(Context c) {
    return blend(ink(c), paper(c), dark(c) ? 0.34f : 0.38f);
  }

  static int onAccent(Context c) {
    return dark(c) ? 0xff0d1b17 : 0xffffffff;
  }

  static int accentSoft(Context c) {
    return withAlpha(accent(c), dark(c) ? 44 : 26);
  }

  static int danger(Context c) {
    return dark(c) ? 0xffff8f87 : 0xffb4232c;
  }

  static int dangerSoft(Context c) {
    return withAlpha(danger(c), dark(c) ? 44 : 24);
  }

  static int success(Context c) {
    return dark(c) ? 0xff7ee2b8 : 0xff166b4e;
  }

  static int successSoft(Context c) {
    return withAlpha(success(c), dark(c) ? 40 : 24);
  }

  static int warning(Context c) {
    return dark(c) ? 0xffffca7a : 0xff9a5a00;
  }

  static int warningSoft(Context c) {
    return withAlpha(warning(c), dark(c) ? 40 : 24);
  }

  static int blend(int from, int to, float amount) {
    float t = Math.max(0f, Math.min(1f, amount));
    return Color.rgb(
        Math.round(Color.red(from) * (1f - t) + Color.red(to) * t),
        Math.round(Color.green(from) * (1f - t) + Color.green(to) * t),
        Math.round(Color.blue(from) * (1f - t) + Color.blue(to) * t));
  }

  static int withAlpha(int color, int alpha) {
    return Color.argb(
        Math.max(0, Math.min(255, alpha)),
        Color.red(color),
        Color.green(color),
        Color.blue(color));
  }

  @SuppressWarnings("deprecation")
  static void applySystemBars(Activity activity) {
    Window window = activity.getWindow();
    if (window == null) return;
    int bg = paper(activity);
    boolean light = !dark(activity);
    window.setStatusBarColor(bg);
    window.setNavigationBarColor(bg);
    window.getDecorView();
    if (Build.VERSION.SDK_INT >= 30) {
      WindowInsetsController controller = window.getInsetsController();
      if (controller != null) {
        int flags =
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        controller.setSystemBarsAppearance(light ? flags : 0, flags);
      }
    } else {
      View decor = window.getDecorView();
      int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
      int current = decor.getSystemUiVisibility();
      decor.setSystemUiVisibility(light ? (current | flags) : (current & ~flags));
    }
  }
}
