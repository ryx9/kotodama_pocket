package app.kotodama.pocket;

import android.content.Context;

enum T3Route {
  PROMPT("Ask which Kotodama chat (8s default)", "Ask chat"),
  ACTIVE("Pinned / active Kotodama chat", "Active chat"),
  NEW_CHAT("Always start a new T3 chat", "New chat"),
  OFF("Off (keyboard / clipboard only)", "Off");

  final String label;
  final String shortLabel;

  T3Route(String label, String shortLabel) {
    this.label = label;
    this.shortLabel = shortLabel;
  }

  static T3Route load(Context c) {
    String raw = c.getSharedPreferences("t3_config", 0).getString("t3_route", PROMPT.name());
    for (T3Route route : values()) {
      if (route.name().equals(raw)) return route;
    }
    return PROMPT;
  }

  void save(Context c) {
    c.getSharedPreferences("t3_config", 0).edit().putString("t3_route", name()).apply();
  }

  T3Route next() {
    T3Route[] all = values();
    return all[(ordinal() + 1) % all.length];
  }
}
