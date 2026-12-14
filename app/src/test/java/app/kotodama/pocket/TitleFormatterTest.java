package app.kotodama.pocket;

import static org.junit.Assert.*;

import org.junit.Test;

public class TitleFormatterTest {
  @Test
  public void stripsConversationalLeadInAndFormatsTaskTitle() {
    assertEquals(
        "VN: Fix the floating terminal picker timeout?",
        TitleFormatter.makeDictationTitle(
            "Hey, can you please fix the floating terminal picker timeout?"));
  }

  @Test
  public void prefersFirstSentence() {
    assertEquals(
        "VN: Refactor the auth middleware",
        TitleFormatter.makeDictationTitle(
            "Refactor the auth middleware. Also update the README."));
  }

  @Test
  public void truncatesLongTitleAtWordBoundaryWithinBudget() {
    String title =
        TitleFormatter.makeDictationTitle(
            "Create a PDF with two columns: one for the ticket and the other for the student name"
                + " to whom the ticket is assigned.");
    assertTrue(title.startsWith("VN: Create a PDF with two columns"));
    assertTrue(title.endsWith("…"));
    assertTrue(title.length() <= TitleFormatter.MAX_LEN);
  }

  @Test
  public void handlesEmptyAndDuplicatePrefix() {
    assertEquals("VN: New task", TitleFormatter.makeDictationTitle("   "));
    assertEquals("VN: New task", TitleFormatter.makeDictationTitle(null));
    assertEquals("VN: Ship the patch", TitleFormatter.makeDictationTitle("vn: ship the patch."));
  }
}
