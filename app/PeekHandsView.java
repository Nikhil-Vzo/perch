package local.c2.perch;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

import java.io.InputStream;

/**
 * Perch 3.5: Custom 3D keyboard typing overlay with character-swap parity.
 * Shows the active VRM model (companion or avatar_a) peeking behind the keyboard wall
 * with BOTH articulated 3D hands raised visibly above the border — alternating LEFT/RIGHT
 * tapping poses, micro hand bounce, and tiny pastel key-tap sparkles!
 * Non-touchable overlay; zero GPU context contention; pauses completely when detached.
 */
final class PeekHandsView extends View {
    private static final String[] SUFFIXES = {
        "idle", "blink", "type_l", "type_r", "happy", "curious"
    };
    private static final int F_IDLE = 0, F_BLINK = 1, F_TYPE_L = 2, F_TYPE_R = 3, F_HAPPY = 4, F_CURIOUS = 5;

    private final Bitmap[] bitmaps = new Bitmap[SUFFIXES.length];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final float d;

    private String loadedChar = "";
    private long startMs = 0L;
    private boolean running = false;
    private int frameIdx = F_IDLE;

    // Live keystroke impulse (pure timestamp/counter in RAM — zero text ever!)
    private long lastKeystrokeMs = 0L;
    private long tapAnimStartMs = 0L;
    private boolean tapLeft = false;
    private int burstCount = 0;
    private long happyUntilMs = 0L;

    // Tiny key-tap sparkle pool (4 slots, zero GC)
    private final float[] spX = new float[4];
    private final float[] spY = new float[4];
    private final long[] spAt = new long[4];
    private final int[] spCol = { 0xFFF5CC6A, 0xFFD0B2F5, 0xFFFFB8D2, 0xFFF5CC6A };
    private int spNext = 0;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long now = SystemClock.uptimeMillis();
            boolean liveTyping = lastKeystrokeMs > 0L && (now - lastKeystrokeMs) < 950L;

            if (now < happyUntilMs) {
                frameIdx = F_HAPPY;
            } else if (liveTyping) {
                // Responsive live typing: hold each L/R tap briefly then relax while watching keys
                if (now - tapAnimStartMs < 240L) frameIdx = tapLeft ? F_TYPE_L : F_TYPE_R;
                else frameIdx = F_IDLE;
            } else {
                // Natural automatic keyboard-open cycle: gentle typing bursts + blink + smile + watch!
                long cyc = (now - startMs) % 7200L;
                if (cyc < 1100L) frameIdx = ((cyc / 220L) % 2L == 0L) ? F_TYPE_L : F_TYPE_R;
                else if (cyc >= 2300L && cyc < 2480L) frameIdx = F_BLINK;
                else if (cyc >= 3200L && cyc < 4100L) frameIdx = ((cyc / 240L) % 2L == 0L) ? F_TYPE_R : F_TYPE_L;
                else if (cyc >= 4500L && cyc < 5400L) frameIdx = F_HAPPY;
                else if (cyc >= 5900L && cyc < 6600L) frameIdx = F_CURIOUS;
                else frameIdx = F_IDLE;
                // Spawn gentle auto-sparkle when auto-typing hands alternate
                if ((frameIdx == F_TYPE_L || frameIdx == F_TYPE_R) && (now - spAt[(spNext + 3) % 4]) > 260L) {
                    spawnSparkle(frameIdx == F_TYPE_L, now);
                }
            }
            invalidate();
            postDelayed(this, (frameIdx == F_TYPE_L || frameIdx == F_TYPE_R || liveTyping) ? 75L : 130L);
        }
    };

    PeekHandsView(Context c, String charId) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        sparkPaint.setStyle(Paint.Style.FILL);
        setCharacter(charId);
    }

    void setCharacter(String rawCharId) {
        String norm = PerchGlScene.CHAR_AVATAR_A.equals(rawCharId) ? PerchGlScene.CHAR_AVATAR_A : PerchGlScene.CHAR_COMPANION;
        if (norm.equals(loadedChar)) return;
        loadedChar = norm;
        Context c = getContext();
        for (int i = 0; i < SUFFIXES.length; i++) {
            Bitmap old = bitmaps[i];
            bitmaps[i] = null;
            if (old != null) old.recycle();
            String path = "kbd_" + norm + "_" + SUFFIXES[i] + ".png";
            try (InputStream is = c.getAssets().open(path)) {
                bitmaps[i] = BitmapFactory.decodeStream(is);
            } catch (Exception ignored) {}
        }
        invalidate();
    }

    /** Called by PerchA11y on real keystrokes (zero text/content — animation pulse only). */
    void onKeystroke() {
        long now = SystemClock.uptimeMillis();
        if (now - lastKeystrokeMs > 1600L) burstCount = 0;
        lastKeystrokeMs = now;
        tapAnimStartMs = now;
        tapLeft = !tapLeft;
        burstCount++;
        if (burstCount >= 10 && burstCount % 10 == 0) {
            happyUntilMs = now + 680L;
        }
        spawnSparkle(tapLeft, now);
        frameIdx = now < happyUntilMs ? F_HAPPY : (tapLeft ? F_TYPE_L : F_TYPE_R);
        invalidate();
    }

    private void spawnSparkle(boolean leftSide, long now) {
        int i = spNext;
        spNext = (spNext + 1) & 3;
        spX[i] = leftSide ? (0.14f + (now % 9L) * 0.014f) : (0.76f + (now % 9L) * 0.014f);
        spY[i] = 0.72f;
        spAt[i] = now;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        startMs = SystemClock.uptimeMillis();
        frameIdx = F_IDLE;
        removeCallbacks(tick);
        postDelayed(tick, 90L);
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0f || h <= 0f) return;
        Bitmap bm = bitmaps[frameIdx];
        if (bm == null) bm = bitmaps[F_IDLE];
        if (bm == null) return;

        long now = SystemClock.uptimeMillis();
        float bob = (float) Math.sin((now - startMs) / 480.0) * 1.4f * d;
        float tapDip = 0f;
        if (frameIdx == F_TYPE_L || frameIdx == F_TYPE_R) {
            long age = now - tapAnimStartMs;
            if (age >= 0L && age < 140L) tapDip = (float) Math.sin((age / 140.0) * Math.PI) * 2.2f * d;
        }
        float topShift = Math.max(0f, bob) + tapDip;

        float aspect = (float) bm.getWidth() / Math.max(1, bm.getHeight());
        float drawH = h;
        float drawW = drawH * aspect;
        if (drawW > w) {
            drawW = w;
            drawH = drawW / aspect;
        }
        float left = (w - drawW) * 0.5f;
        float top = h - drawH + topShift;
        src.set(0, 0, bm.getWidth(), bm.getHeight());
        dst.set(left, top, left + drawW, h + topShift);
        c.drawBitmap(bm, src, dst, paint);

        // Draw delicate rising key-tap sparkle dots above tapping fingers
        for (int i = 0; i < 4; i++) {
            long age = now - spAt[i];
            if (spAt[i] == 0L || age < 0L || age > 420L) continue;
            float t = age / 420f;
            float alpha = (1f - t);
            float cx = left + drawW * spX[i];
            float cy = h * (spY[i] - t * 0.28f);
            float r = (2.6f + (1f - t) * 2.0f) * d;
            int rgb = spCol[i] & 0x00FFFFFF;
            sparkPaint.setColor(((int) (alpha * 220f) << 24) | rgb);
            c.drawCircle(cx, cy, r, sparkPaint);
        }
    }
}
