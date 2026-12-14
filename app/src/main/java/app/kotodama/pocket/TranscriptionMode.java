package app.kotodama.pocket;

import android.content.Context;

enum TranscriptionMode {
  AUTO("Auto (Groq, local fallback)", "Auto"),
  GROQ("Groq only", "Groq"),
  LOCAL("Local on-device", "Local");

  final String label;
  final String shortLabel;

  TranscriptionMode(String label, String shortLabel) {
    this.label = label;
    this.shortLabel = shortLabel;
  }

  static TranscriptionMode load(Context context) {
    String value =
        context
            .getSharedPreferences("transcription", 0)
            .getString("mode", AUTO.name());
    for (TranscriptionMode mode : values()) {
      if (mode.name().equalsIgnoreCase(value)) return mode;
    }
    return AUTO;
  }

  void save(Context context) {
    context.getSharedPreferences("transcription", 0).edit().putString("mode", name()).apply();
  }

  TranscriptionMode next() {
    TranscriptionMode[] all = values();
    return all[(ordinal() + 1) % all.length];
  }
}

