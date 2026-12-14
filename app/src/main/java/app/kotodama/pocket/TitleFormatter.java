package app.kotodama.pocket;

import java.util.regex.Pattern;

/** Builds short task-based T3 thread titles prefixed with "VN: ". */
final class TitleFormatter {
  static final String PREFIX = "VN: ";
  static final int MAX_LEN = 64;

  private static final Pattern EXISTING_PREFIX =
      Pattern.compile("^vn:\\s*", Pattern.CASE_INSENSITIVE);
  private static final Pattern SENTENCE_SPLIT = Pattern.compile("(?<=[.!?])\\s+");
  private static final Pattern LEADING_FILLER =
      Pattern.compile(
          "^(?:(?:hey|hi|okay|ok|so|um|uh|please)[,\\s]+)*"
              + "(?:(?:can you|could you|would you|will you|i want you to|i need you to|help me|please)\\s+)+",
          Pattern.CASE_INSENSITIVE);

  private TitleFormatter() {}

  static String makeDictationTitle(String text) {
    return makeDictationTitle(text, PREFIX, MAX_LEN);
  }

  static String makeDictationTitle(String text, String prefix, int maxLen) {
    String collapsed = collapseWhitespace(text);
    if (collapsed.isEmpty()) return prefix + "New task";

    String[] parts = SENTENCE_SPLIT.split(collapsed, 2);
    String candidate = parts.length > 0 && !parts[0].trim().isEmpty() ? parts[0].trim() : collapsed;

    candidate = EXISTING_PREFIX.matcher(candidate).replaceFirst("").trim();

    String trimmed = LEADING_FILLER.matcher(candidate).replaceFirst("").trim();
    if (trimmed.length() >= 6) candidate = trimmed;

    candidate = stripTrailingPunctuation(candidate);
    if (candidate.isEmpty()) return prefix + "New task";

    candidate = Character.toUpperCase(candidate.charAt(0)) + candidate.substring(1);

    int budget = Math.max(12, maxLen - prefix.length());
    if (candidate.length() > budget) {
      String slice = candidate.substring(0, budget - 1);
      int lastSpace = slice.lastIndexOf(' ');
      String cut = lastSpace > 0 ? stripTrailingPunctuation(slice.substring(0, lastSpace)) : "";
      candidate = (cut.isEmpty() ? slice : cut).trim() + "…";
    }

    return prefix + candidate;
  }

  private static String collapseWhitespace(String text) {
    if (text == null) return "";
    return text.trim().replaceAll("\\s+", " ");
  }

  private static String stripTrailingPunctuation(String text) {
    int end = text.length();
    while (end > 0) {
      char ch = text.charAt(end - 1);
      if (ch == '.' || ch == ',' || ch == ';' || ch == ':' || ch == '—' || ch == '-' || ch == ' ')
        end--;
      else break;
    }
    return text.substring(0, end).trim();
  }
}
