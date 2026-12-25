package local.c2.perch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.os.Process;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Perch 3.9.7: Solid live 60 fps 3D keyboard companion with dialogue carried down from top bar!
 * - Layer 0 (KbdFxView): Contact shadows + real-keystroke ripples clipped strictly ON Gboard (y >= rimY).
 * - Layer 1 (KbdGlView): Solid opaque 3D TextureView (ZERO View.setAlpha transitions, ZERO black-flash!).
 * - Layer 2 (KbdBubbleView): Frosted speech bubble right above her head so her dialogue travels WITH her.
 */
final class PeekHandsView extends FrameLayout {
    static final int LIP_OVERLAP_PX = 48;

    private static final String[] TYPING_LINES = {
        "Mai tumse fast typing kar sakti hoon!",
        "Mai bhi likhungi! Start!",
        "Let's see kiski typing fast hai!",
        "Ohhh, itni fast typing?!",
        "Main peeche nahi rahungi!",
        "Dekhte hain kaun jeetega!"
    };
    private int typingLineIdx = 0;

    private final KbdFxView fxView;
    private final KbdGlView glView;
    private final KbdBubbleView bubbleView;
    private final PerchGlScene scene;
    private String charId;
    private String dialogue = "";
    private long bubbleAtMs = 0L;
    private boolean tapLeft = false;
    private long lastTapMs = 0L;
    private int burstCount = 0;

    PeekHandsView(Context c, String rawCharId) {
        super(c);
        charId = PerchGlScene.CHAR_AVATAR_A.equals(rawCharId) ? PerchGlScene.CHAR_AVATAR_A : PerchGlScene.CHAR_COMPANION;
        scene = new PerchGlScene(c);
        scene.setKbdPeekMode(true, LIP_OVERLAP_PX);
        scene.setDrawBackdrop(false);
        scene.setEnergy(0.95f);
        scene.setCharacter(charId);
        scene.setPose("kbd_peek");

        fxView = new KbdFxView(c);
        glView = new KbdGlView(c);
        bubbleView = new KbdBubbleView(c);
        int glH = (int) (120 * c.getResources().getDisplayMetrics().density);
        LayoutParams bottomGl = new LayoutParams(LayoutParams.MATCH_PARENT, glH, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        LayoutParams full = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER);
        addView(fxView, bottomGl);
        addView(glView, bottomGl);
        addView(bubbleView, full);
    }

    void setCharacter(String rawCharId) {
        String norm = PerchGlScene.CHAR_AVATAR_A.equals(rawCharId) ? PerchGlScene.CHAR_AVATAR_A : PerchGlScene.CHAR_COMPANION;
        if (norm.equals(charId)) return;
        charId = norm;
        scene.setCharacter(norm);
        scene.setPose("kbd_peek");
    }

    void setDialogue(String msg) {
        String clean = msg == null ? "" : msg;
        if (clean.equals(dialogue)) return;
        dialogue = clean;
        bubbleAtMs = SystemClock.uptimeMillis();
        bubbleView.invalidate();
    }

    void triggerLanding() {
        scene.triggerLanding();
        setTranslationY(18f);
        animate().translationY(0f).setDuration(240L).start();
    }

    /** Called strictly by PerchA11y on real keystrokes (zero text/content — animation pulse only). */
    void onKeystroke() {
        long now = SystemClock.uptimeMillis();
        if (now - lastTapMs > 1600L) {
            burstCount = 0;
            // Entering a fresh typing burst: pop an energetic race/typing line!
            setDialogue(TYPING_LINES[typingLineIdx++ % TYPING_LINES.length]);
        }
        lastTapMs = now;
        tapLeft = !tapLeft;
        burstCount++;
        scene.triggerKbdTap(tapLeft);
        if (burstCount % 14 == 0) {
            scene.triggerBlink();
            setDialogue(TYPING_LINES[typingLineIdx++ % TYPING_LINES.length]);
        }
        fxView.spawnRipple(scene.getKbdHandNormX(tapLeft), tapLeft, now);
    }

    void release() {
        animate().cancel();
        fxView.stop();
        glView.release();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        fxView.start();
        glView.setActive(true);
    }

    @Override protected void onDetachedFromWindow() {
        animate().cancel();
        fxView.stop();
        glView.release();
        super.onDetachedFromWindow();
    }

    /** Layer 0: Contact shadows + real-keystroke ripples strictly ON Gboard (y >= rimY). */
    private final class KbdFxView extends View {
        private static final int MAX_RIP = 6;
        private final float[] rx = new float[MAX_RIP];
        private final long[] rAt = new long[MAX_RIP];
        private final int[] rCol = { 0xFFC59BF5, 0xFFF5C451, 0xFFFF9EC2, 0xFFC59BF5, 0xFFF5C451, 0xFFFF9EC2 };
        private int rNext = 0;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean running = false;

        private final Runnable tick = new Runnable() {
            @Override public void run() {
                if (!running) return;
                invalidate();
                long now = SystemClock.uptimeMillis();
                boolean hasRipple = false;
                for (int i = 0; i < MAX_RIP; i++) {
                    if (rAt[i] > 0L && now - rAt[i] < 400L) { hasRipple = true; break; }
                }
                postDelayed(this, hasRipple ? 33L : 100L);
            }
        };

        KbdFxView(Context c) {
            super(c);
            fill.setStyle(Paint.Style.FILL);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(2.8f);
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

            c.save();
            c.clipRect(0f, rimY, w, h);
            // Soft tiny shadow directly beneath fingertips ON Gboard (never peeking above wrists!)
            drawContactShadow(c, lx, rimY + 28f, 24f - pL * 3f, 7f + pL * 2f, 0.10f + pL * 0.14f);
            drawContactShadow(c, rxPos, rimY + 28f, 24f - pR * 3f, 7f + pR * 2f, 0.10f + pR * 0.14f);

            long now = SystemClock.uptimeMillis();
            for (int i = 0; i < MAX_RIP; i++) {
                long age = now - rAt[i];
                if (rAt[i] == 0L || age < 0L || age > 380L) continue;
                float t = age / 380f;
                float alpha = (1f - t) * (1f - t);
                float cx = rx[i] * w;
                float radX = 12f + t * 34f;
                float radY = 4f + t * 10f;
                int rgb = rCol[i] & 0x00FFFFFF;
                ring.setColor(((int) (alpha * 225f) << 24) | rgb);
                c.drawOval(cx - radX, rimY + 26f - radY, cx + radX, rimY + 26f + radY, ring);
            }
            c.restore();
        }

        private void drawContactShadow(Canvas c, float cx, float cy, float rx, float ry, float alpha) {
            int a = Math.min(255, Math.max(0, (int) (alpha * 255f)));
            fill.setColor((a << 24) | 0x3D2E50);
            c.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, fill);
        }
    }

    /** Layer 1: Solid 60 fps OpenGL ES 2.0 TextureView peeking over Gboard's rim. */
    private final class KbdGlView extends TextureView implements TextureView.SurfaceTextureListener, GlHost.Callbacks {
        private final GlHost gl;
        private boolean active = false;
        private boolean released = false;

        KbdGlView(Context c) {
            super(c);
            setOpaque(false);
            setSurfaceTextureListener(this);
            gl = new GlHost("PerchKbdGL", Process.THREAD_PRIORITY_URGENT_DISPLAY, true, this);
            gl.setMinFrameIntervalNs(0L);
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

    /** Layer 2: Cute frosted speech bubble travelling right above her head on the keyboard! */
    private final class KbdBubbleView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path tail = new Path();

        KbdBubbleView(Context c) {
            super(c);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2.2f);
            textP.setTypeface(Typeface.DEFAULT_BOLD);
            textP.setTextAlign(Paint.Align.CENTER);
            textP.setTextSize(23f);
            textP.setColor(0xFF3B2C44);
        }

        @Override protected void onDraw(Canvas c) {
            String msg = dialogue;
            if (msg == null || msg.isEmpty()) return;
            float w = getWidth(), h = getHeight();
            if (w <= 0f || h <= 0f) return;

            long age = SystemClock.uptimeMillis() - bubbleAtMs;
            float pop = 1f;
            if (age >= 0L && age < 220L) {
                float u = age / 220f;
                pop = 0.72f + 0.28f * (1f + 2.2f * (float) Math.pow(u - 1f, 3.0) + 1.2f * (float) Math.pow(u - 1f, 2.0));
                postInvalidateDelayed(20L);
            }

            float maxW = w - 40f;
            float tw = textP.measureText(msg);
            float padX = 24f;
            float bubW = Math.min(maxW, Math.max(140f, tw + padX * 2f));
            String line1 = msg, line2 = null;
            if (tw > maxW - padX * 2f) {
                int mid = msg.lastIndexOf(' ', msg.length() / 2 + 4);
                if (mid > 3 && mid < msg.length() - 2) {
                    line1 = msg.substring(0, mid).trim();
                    line2 = msg.substring(mid + 1).trim();
                }
            }
            float bubH = line2 == null ? 54f : 80f;
            float cx = w * 0.5f;
            float top = Math.max(8f, 18f);
            float bot = top + bubH;

            c.save();
            c.scale(pop, pop, cx, bot);
            // Soft plum drop shadow
            fill.setColor(0x223E2D52);
            rect.set(cx - bubW * 0.5f, top + 4f, cx + bubW * 0.5f, bot + 4f);
            c.drawRoundRect(rect, 28f, 28f, fill);

            // Frosted pearl pill + pointer tail aiming down at her head
            fill.setColor(0xF6FFFFFF);
            stroke.setColor(0x99BFA7E2);
            rect.set(cx - bubW * 0.5f, top, cx + bubW * 0.5f, bot);
            tail.reset();
            tail.moveTo(cx - 10f, bot - 2f);
            tail.lineTo(cx, bot + 13f);
            tail.lineTo(cx + 10f, bot - 2f);
            tail.close();
            c.drawRoundRect(rect, 28f, 28f, fill);
            c.drawPath(tail, fill);
            c.drawRoundRect(rect, 28f, 28f, stroke);

            if (line2 == null) {
                c.drawText(line1, cx, top + bubH * 0.5f + 8f, textP);
            } else {
                c.drawText(line1, cx, top + 34f, textP);
                c.drawText(line2, cx, top + 62f, textP);
            }
            c.restore();
        }
    }
}
