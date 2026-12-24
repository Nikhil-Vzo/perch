package local.c2.perch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.os.Process;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Perch 3.9.6: Real-time 60 fps live 3D keyboard companion (replaces choppy 2D PNG swaps).
 * - Layer 0 (KbdFxView): Grounded contact shadows & pastel tap ripple rings flush ON kbTop.
 * - Layer 1 (KbdGlView): Live 3D TextureView (PerchGlScene kbdPeekMode) with torso clipped
 *   BEHIND Gboard's border and BOTH 30-finger articulated 3D hands reaching ONTO the rim!
 * - Zero idle CPU/VRAM: EGL context lives strictly while keyboard is open; assets come
 *   pre-warmed straight from PerchAssetCache in milliseconds.
 */
final class PeekHandsView extends FrameLayout {
    static final int LIP_OVERLAP_PX = 26;

    private final KbdFxView fxView;
    private final KbdGlView glView;
    private final PerchGlScene scene;
    private String charId;
    private boolean tapLeft = false;
    private long lastTapMs = 0L;
    private long happyUntilMs = 0L;
    private int burstCount = 0;

    PeekHandsView(Context c, String rawCharId) {
        super(c);
        charId = PerchGlScene.CHAR_AVATAR_A.equals(rawCharId) ? PerchGlScene.CHAR_AVATAR_A : PerchGlScene.CHAR_COMPANION;
        scene = new PerchGlScene(c);
        scene.setKbdPeekMode(true, LIP_OVERLAP_PX);
        scene.setDrawBackdrop(false);
        scene.setEnergy(0.92f);
        scene.setCharacter(charId);
        scene.setPose("kbd_peek");

        fxView = new KbdFxView(c);
        glView = new KbdGlView(c);
        LayoutParams full = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER);
        addView(fxView, full);
        addView(glView, full);
    }

    void setCharacter(String rawCharId) {
        String norm = PerchGlScene.CHAR_AVATAR_A.equals(rawCharId) ? PerchGlScene.CHAR_AVATAR_A : PerchGlScene.CHAR_COMPANION;
        if (norm.equals(charId)) return;
        charId = norm;
        scene.setCharacter(norm);
        scene.setPose("kbd_peek");
    }

    void triggerLanding() {
        scene.triggerLanding();
    }

    /** Called by PerchA11y on real keystrokes (zero text/content — animation pulse only). */
    void onKeystroke() {
        long now = SystemClock.uptimeMillis();
        if (now - lastTapMs > 1600L) burstCount = 0;
        lastTapMs = now;
        tapLeft = !tapLeft;
        burstCount++;
        if (burstCount >= 10 && burstCount % 10 == 0) happyUntilMs = now + 650L;
        scene.triggerKbdTap(tapLeft);
        if (now < happyUntilMs) scene.triggerBlink();
        fxView.spawnRipple(scene.getKbdHandNormX(tapLeft), tapLeft, now);
    }

    void release() {
        fxView.stop();
        glView.release();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        fxView.start();
        glView.setActive(true);
    }

    @Override protected void onDetachedFromWindow() {
        fxView.stop();
        glView.release();
        super.onDetachedFromWindow();
    }

    /** Layer 0: Contact shadows + expanding pastel ripple rings directly ON the keyboard rim. */
    private final class KbdFxView extends View {
        private static final int MAX_RIP = 6;
        private final float[] rx = new float[MAX_RIP];
        private final long[] rAt = new long[MAX_RIP];
        private final int[] rCol = { 0xFFD0B2F5, 0xFFF5CC6A, 0xFFFFB8D2, 0xFFD0B2F5, 0xFFF5CC6A, 0xFFFFB8D2 };
        private int rNext = 0;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean running = false;
        private long lastAutoL = 0L, lastAutoR = 0L;
        private float prevPressL = 0f, prevPressR = 0f;

        private final Runnable tick = new Runnable() {
            @Override public void run() {
                if (!running) return;
                long now = SystemClock.uptimeMillis();
                float pL = scene.getKbdPress(true);
                float pR = scene.getKbdPress(false);
                // Auto-spawn subtle contact ripple on peak downward tap strikes!
                if (pL > 0.62f && prevPressL <= 0.62f && now - lastAutoL > 260L) {
                    lastAutoL = now;
                    spawnRipple(scene.getKbdHandNormX(true), true, now);
                }
                if (pR > 0.62f && prevPressR <= 0.62f && now - lastAutoR > 260L) {
                    lastAutoR = now;
                    spawnRipple(scene.getKbdHandNormX(false), false, now);
                }
                prevPressL = pL;
                prevPressR = pR;
                invalidate();
                postDelayed(this, 33L);
            }
        };

        KbdFxView(Context c) {
            super(c);
            fill.setStyle(Paint.Style.FILL);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(2.6f);
        }

        void spawnRipple(float normX, boolean left, long now) {
            int i = rNext;
            rNext = (rNext + 1) % MAX_RIP;
            rx[i] = normX > 0.05f ? normX : (left ? 0.28f : 0.72f);
            rAt[i] = now;
            invalidate();
        }

        void start() {
            running = true;
            removeCallbacks(tick);
            postDelayed(tick, 33L);
        }

        void stop() {
            running = false;
            removeCallbacks(tick);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float rimY = h - LIP_OVERLAP_PX;
            float lx = scene.getKbdHandNormX(true) * w;
            float rxPos = scene.getKbdHandNormX(false) * w;
            float pL = scene.getKbdPress(true);
            float pR = scene.getKbdPress(false);

            // Clip strictly ON Gboard's surface (y >= rimY) so shadows/ripples never bleed above the edge!
            c.save();
            c.clipRect(0f, rimY, w, h);
            drawContactShadow(c, lx, rimY + 12f, 40f - pL * 5f, 10f + pL * 3f, 0.16f + pL * 0.14f);
            drawContactShadow(c, rxPos, rimY + 12f, 40f - pR * 5f, 10f + pR * 3f, 0.16f + pR * 0.14f);

            // Expanding key-press ripples flush along Gboard's border directly under tapping fingertips
            long now = SystemClock.uptimeMillis();
            for (int i = 0; i < MAX_RIP; i++) {
                long age = now - rAt[i];
                if (rAt[i] == 0L || age < 0L || age > 380L) continue;
                float t = age / 380f;
                float alpha = (1f - t) * (1f - t);
                float cx = rx[i] * w;
                float radX = 12f + t * 32f;
                float radY = 4f + t * 9f;
                int rgb = rCol[i] & 0x00FFFFFF;
                ring.setColor(((int) (alpha * 210f) << 24) | rgb);
                c.drawOval(cx - radX, rimY + 10f - radY, cx + radX, rimY + 10f + radY, ring);
            }
            c.restore();
        }

        private void drawContactShadow(Canvas c, float cx, float cy, float rx, float ry, float alpha) {
            int a = Math.min(255, Math.max(0, (int) (alpha * 255f)));
            fill.setColor((a << 24) | 0x3D2E50);
            c.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, fill);
        }
    }

    /** Layer 1: Live 60 fps OpenGL ES 2.0 TextureView peeking over Gboard's rim. */
    private final class KbdGlView extends TextureView implements TextureView.SurfaceTextureListener, GlHost.Callbacks {
        private final GlHost gl;
        private boolean active = false;
        private boolean released = false;

        KbdGlView(Context c) {
            super(c);
            setOpaque(false);
            setSurfaceTextureListener(this);
            gl = new GlHost("PerchKbdGL", Process.THREAD_PRIORITY_URGENT_DISPLAY, true, this);
            gl.setMinFrameIntervalNs(0L); // silky locked 60 fps while typing!
        }

        void setActive(boolean on) {
            if (released || active == on) return;
            active = on;
            if (on) gl.resume();
            else gl.pause();
        }

        void release() {
            if (released) return;
            released = true;
            active = false;
            setSurfaceTextureListener(null);
            gl.release();
        }

        @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
            gl.setSurfaceTexture(st, Math.max(1, w), Math.max(1, h));
            if (active) gl.resume();
        }
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
            gl.setSurfaceTexture(st, Math.max(1, w), Math.max(1, h));
        }
        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
            gl.surfaceDestroyed();
            return true;
        }
        @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}

        @Override public void onGlCreated(int width, int height) {
            scene.onSurfaceCreated(width, height);
            scene.setPose("kbd_peek");
        }
        @Override public void onGlResized(int width, int height) {
            scene.onSurfaceChanged(width, height);
        }
        @Override public void onGlFrame(float dtSec, float timeSec) {
            scene.onFrame(dtSec, timeSec);
        }
        @Override public void onGlDestroyed() {
            scene.onDestroy();
        }
    }
}
