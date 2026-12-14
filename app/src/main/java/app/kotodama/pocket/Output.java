package app.kotodama.pocket;

import android.content.*;

enum Output {
  INSERT("Insert into field", "Insert text", "Insert"),
  COPY("Copy to clipboard", "Copy text", "Copy"),
  BOTH("Insert and copy", "Insert and copy", "Insert+Copy");
  final String label, action, shortLabel;

  Output(String label, String action, String shortLabel) {
    this.label = label;
    this.action = action;
    this.shortLabel = shortLabel;
  }

  static Output load(Context c) {
    String choice = c.getSharedPreferences("output", 0).getString("destination", INSERT.name());
    for (Output o : values()) if (o.name().equals(choice)) return o;
    return INSERT;
  }

  void save(Context c) {
    c.getSharedPreferences("output", 0).edit().putString("destination", name()).apply();
  }

  Output next() {
    Output[] all = values();
    return all[(ordinal() + 1) % all.length];
  }
}

