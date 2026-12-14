package app.kotodama.pocket;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** Compact animated equalizer bar view for active voice capture and processing states. */
final class WaveformView extends View {
  enum Mode {
    IDLE,
    RECORDING,
    PROCESSING
  }

  interface LevelSource {
    float readLevel();
  }

  private static final int BAR_COUNT = 22;
  private static final long FRAME_MS = 33L;

  private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF barRect = new RectF();
  private final float[] bars = new float[BAR_COUNT];
  private final float[] ring = new float[BAR_COUNT];

  private Mode mode = Mode.IDLE;
  private LevelSource levelSource;
  private int ringHead;
  private float phase;
  private int accentColor;
  private int activeColor;
  private int mutedColor;
  private boolean scheduled;

  private final Runnable tick =
      new Runnable() {
        @Override
        public void run() {
          scheduled = false;
          if (!shouldAnimate()) return;
          stepFrame();
          invalidate();
          scheduleNext();
        }
      };

  WaveformView(Context context) {
    super(context);
    barPaint.setStyle(Paint.Style.FILL);
    refreshPalette();
  }

  void refreshPalette() {
    Context c = getContext();
    accentColor = Appearance.accent(c);
    activeColor = Appearance.danger(c);
    mutedColor = Appearance.withAlpha(Appearance.inkMuted(c), 96);
    invalidate();
  }

  void setLevelSource(LevelSource source) {
    this.levelSource = source;
  }

  void setMode(Mode next) {
    if (this.mode == next) return;
    this.mode = next;
    if (next == Mode.IDLE) {
      for (int i = 0; i < BAR_COUNT; i++) {
        bars[i] = 0f;
        ring[i] = 0f;
      }
      stopLoop();
    } else {
      startLoop();
    }
    invalidate();
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    if (shouldAnimate()) startLoop();
  }

  @Override
  protected void onDetachedFromWindow() {
    stopLoop();
    super.onDetachedFromWindow();
  }

  @Override
  public void setVisibility(int visibility) {
    super.setVisibility(visibility);
    if (shouldAnimate()) startLoop();
    else stopLoop();
  }

  private boolean shouldAnimate() {
    return isAttachedToWindow() && getVisibility() == VISIBLE && mode != Mode.IDLE;
  }

  private void startLoop() {
    if (!scheduled && shouldAnimate()) {
      scheduled = true;
      postOnAnimation(tick);
    }
  }

  private void stopLoop() {
    removeCallbacks(tick);
    scheduled = false;
  }

  private void scheduleNext() {
    if (!scheduled && shouldAnimate()) {
      scheduled = true;
      postDelayed(tick, FRAME_MS);
    }
  }

  private void stepFrame() {
    phase += 0.24f;
    if (mode == Mode.RECORDING) {
      float raw = levelSource != null ? clamp01(levelSource.readLevel()) : 0f;
      // Subtle ambient breath when mic is quiet so the live indicator clearly pulses.
      float breath = 0.08f + 0.05f * (float) Math.sin(phase * 0.7f);
      float sample = Math.max(raw, breath);
      ringHead = (ringHead + 1) % BAR_COUNT;
      ring[ringHead] = sample;

      float center = (BAR_COUNT - 1) * 0.5f;
      for (int i = 0; i < BAR_COUNT; i++) {
        int dist = Math.round(Math.abs(i - center));
        int idx = (ringHead - dist + BAR_COUNT * 2) % BAR_COUNT;
        float envelope = 1f - 0.52f * (Math.abs(i - center) / center);
        float ripple = 0.88f + 0.12f * (float) Math.sin(phase + i * 0.55f);
        float target = clamp01(ring[idx] * envelope * ripple);
        bars[i] += (target - bars[i]) * 0.42f;
      }
    } else if (mode == Mode.PROCESSING) {
      float t = (SystemClock.uptimeMillis() % 1800L) / 1800f * (float) (Math.PI * 2.0);
      for (int i = 0; i < BAR_COUNT; i++) {
        float wave = 0.5f + 0.5f * (float) Math.sin(t - i * 0.45f);
        float target = 0.16f + 0.56f * wave;
        bars[i] += (target - bars[i]) * 0.30f;
      }
    }
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    int w = getWidth() - getPaddingLeft() - getPaddingRight();
    int h = getHeight() - getPaddingTop() - getPaddingBottom();
    if (w <= 0 || h <= 0) return;

    float slot = (float) w / BAR_COUNT;
    float barW = Math.max(2f, slot * 0.48f);
    float radius = barW * 0.5f;
    float minH = Math.max(barW, h * 0.14f);
    float centerY = getPaddingTop() + h * 0.5f;
    float centerIdx = (BAR_COUNT - 1) * 0.5f;

    int baseColor =
        mode == Mode.RECORDING ? activeColor : (mode == Mode.PROCESSING ? accentColor : mutedColor);

    for (int i = 0; i < BAR_COUNT; i++) {
      float energy = mode == Mode.IDLE ? 0.08f : clamp01(bars[i]);
      float barH = minH + (h - minH) * energy;
      float left = getPaddingLeft() + i * slot + (slot - barW) * 0.5f;
      float edgeFade = 1f - 0.35f * (Math.abs(i - centerIdx) / centerIdx);
      int alpha = mode == Mode.IDLE ? 90 : Math.round((155 + 100 * energy) * edgeFade);
      barPaint.setColor(Appearance.withAlpha(baseColor, alpha));
      barRect.set(left, centerY - barH * 0.5f, left + barW, centerY + barH * 0.5f);
      canvas.drawRoundRect(barRect, radius, radius, barPaint);
    }
  }

  static float normalizePcm(short[] samples, int count) {
    if (samples == null || count <= 0) return 0f;
    int len = Math.min(samples.length, count);
    double sumSq = 0.0;
    int peak = 0;
    for (int i = 0; i < len; i++) {
      int s = Math.abs((int) samples[i]);
      if (s > peak) peak = s;
      sumSq += (double) s * s;
    }
    double rms = Math.sqrt(sumSq / len) / 32768.0;
    double pk = peak / 32768.0;
    // Compress quiet speech gently while preventing clipping at normal speaking volume.
    double combined = Math.min(1.0, rms * 3.4 + pk * 0.45);
    return clamp01((float) Math.pow(combined, 0.62));
  }

  static float normalizeRmsDb(float rmsdB) {
    if (Float.isNaN(rmsdB) || rmsdB <= -2f) return 0.05f;
    return clamp01((rmsdB + 2f) / 12f);
  }

  static float clamp01(float v) {
    if (Float.isNaN(v) || v <= 0f) return 0f;
    return Math.min(1f, v);
  }
}
