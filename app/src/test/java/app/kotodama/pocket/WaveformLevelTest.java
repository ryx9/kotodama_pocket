package app.kotodama.pocket;

import static org.junit.Assert.*;

import org.junit.Test;

public final class WaveformLevelTest {
  @Test
  public void silenceNormalizesToZero() {
    short[] quiet = new short[256];
    assertEquals(0f, WaveformView.normalizePcm(quiet, quiet.length), 0.0001f);
    assertEquals(0f, WaveformView.normalizePcm(null, 10), 0.0001f);
    assertEquals(0f, WaveformView.normalizePcm(quiet, 0), 0.0001f);
  }

  @Test
  public void louderSpeechProducesHigherNormalizedLevelWithinUnitRange() {
    short[] soft = new short[256];
    short[] loud = new short[256];
    for (int i = 0; i < 256; i++) {
      soft[i] = (short) ((i % 2 == 0 ? 1 : -1) * 600);
      loud[i] = (short) ((i % 2 == 0 ? 1 : -1) * 9000);
    }
    float s = WaveformView.normalizePcm(soft, soft.length);
    float l = WaveformView.normalizePcm(loud, loud.length);
    assertTrue(s > 0.05f && s < l);
    assertTrue(l <= 1f && l > 0.6f);
  }

  @Test
  public void rmsDbAndClampStayBounded() {
    assertEquals(0.05f, WaveformView.normalizeRmsDb(Float.NaN), 0.0001f);
    assertEquals(0.05f, WaveformView.normalizeRmsDb(-6f), 0.0001f);
    assertEquals(1f, WaveformView.normalizeRmsDb(25f), 0.0001f);
    float mid = WaveformView.normalizeRmsDb(4f);
    assertEquals(0.5f, mid, 0.001f);

    assertEquals(0f, WaveformView.clamp01(-0.3f), 0.0001f);
    assertEquals(0f, WaveformView.clamp01(Float.NaN), 0.0001f);
    assertEquals(1f, WaveformView.clamp01(1.8f), 0.0001f);
  }
}
