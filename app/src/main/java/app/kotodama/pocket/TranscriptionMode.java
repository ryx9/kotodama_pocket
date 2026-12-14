package app.kotodama.pocket;

import android.content.Context;

enum TranscriptionMode {
  AUTO("Auto (Groq, local fallback)"),
  GROQ("Groq only"),
  LOCAL("Local on-device");

  final String label;

  TranscriptionMode(String label) {
    this.label = label;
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
}
