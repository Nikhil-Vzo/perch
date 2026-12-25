package local.c2.perch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * Perch 3.15.0 — shared entrance definitions + touch-transparent painterly wind vortex.
 * Used by the Companion Studio app-open entrance AND the interactive lockscreen entrance
 * (separate SharedPreferences: appEntranceStyle vs lockEntranceStyle).
 *
 * All SVGs/petals are drawn procedurally with zero per-frame allocations; views are
 * View.GONE whenever idle so CPU usage is 0% after the ~2.2 s entrance completes.
 */
final class PerchEntranceFx {
    static final int KIND_TSHAPE_SAKURA = 0;
    static final int KIND_CORKSCREW_STAR = 1;
    static final int KIND_DOUBLE_PEACE_DROP = 2;
    static final int KIND_BALLET_PIROUETTE = 3;
    static final int KIND_SIDE_GLIDE = 4;

    static final String STYLE_RANDOM = "Random";
    static final String STYLE_OFF = "Off";
    /** Visual pills / pref values for both App Open Entrance & Lockscreen Entrance Animation. */
    static final String[] STYLE_NAMES = {
        "Random", "T-Shape Sakura", "Corkscrew Star", "Double Peace", "Ballet", "Side Glide", "Off"
    };
    /** Unlock greeting pose preference (More → Lockscreen). */
    static final String[] UNLOCK_POSE_NAMES = {
        "Random", "Double Peace", "Wave", "Happy", "Wink + Waist", "Peace"
    };
    static final String[] UNLOCK_POSE_IDS = {
        "", "doublepeace", "wave", "happy", "wink_waist", "peace"
    };
    static final String PREF_APP_ENTRANCE = "appEntranceStyle";
    static final String PREF_LOCK_ENTRANCE = "lockEntranceStyle";
    static final String PREF_PETALS = "entrancePetals";
    static final String PREF_UNLOCK_POSE = "unlockGreetingPose";

    static final int PAL_SAKURA = 0, PAL_STAR = 1, PAL_LAVENDER = 2;
    private static final int[][] PALETTES = {
        { 0xFFFFF0F6, 0xFFFFD4E6, 0xFFFFB5D3, 0xFFFF96C0, 0xFFF7BCE0 },
        { 0xFFFFF4DC, 0xFFFFD5E5, 0xFFFFE6A8, 0xFFFFB7D5, 0xFFF8D0FF },
        { 0xFFF5ECFF, 0xFFE3C8FF, 0xFFFFCBE5, 0xFFCDB4FF, 0xFFFFDDF0 }
    };
    static final long ENTRANCE_FLIGHT_MS = 1320L;
    static final long ENTRANCE_TOTAL_MS = 2200L;

    private PerchEntranceFx() {}

    static int styleIndex(String label) {
        if (label == null) return 0;
        for (int i = 0; i < STYLE_NAMES.length; i++) {
            if (STYLE_NAMES[i].equals(label)) return i;
        }
        return 0;
    }

    static int paletteForKind(int kind) {
        if (kind == KIND_CORKSCREW_STAR) return PAL_STAR;
        if (kind == KIND_BALLET_PIROUETTE) return PAL_LAVENDER;
        return PAL_SAKURA;
    }

    /**
     * Resolve a pref label into a concrete 0..4 entrance kind.
     * Returns -1 for Off. Random never repeats lastKind twice in a row.
     */
    static int resolveKind(String styleLabel, int lastKind, Random rng) {
        int idx = styleIndex(styleLabel);
        if (idx == STYLE_NAMES.length - 1) return -1; // Off
        if (idx >= 1) return idx - 1;                 // fixed style
        if (rng == null) rng = new Random();
        int kind = rng.nextInt(5);
        if (kind == lastKind) kind = (kind + 1) % 5;
        return kind;
    }

    static String flyPoseForKind(int kind) {
        switch (kind) {
            case KIND_CORKSCREW_STAR: return "fly";
            case KIND_DOUBLE_PEACE_DROP: return "doublepeace";
            case KIND_BALLET_PIROUETTE: return "wave";
            case KIND_SIDE_GLIDE: return "wink_waist";
            default: return "flyspin";
        }
    }

    /** Fixed unlock greeting pose id, or "" when Random. */
    static String unlockPoseId(String pref) {
        if (pref == null || pref.isEmpty() || STYLE_RANDOM.equals(pref)) return "";
        for (int i = 1; i < UNLOCK_POSE_NAMES.length; i++) {
            if (UNLOCK_POSE_NAMES[i].equals(pref)) return UNLOCK_POSE_IDS[i];
        }
        return "";
    }

    /** Convenience alias: labels look nicer as arrays; kept header-only for UI callers. */
    static int dp(View v, float n) {
        return Math.round(n * v.getResources().getDisplayMetrics().density);
    }

    /**
     * Shared 3D-layered petal / star / lavender wind vortex.
     * Touch-transparent (never intercepts unlocks, PIN, calls, or UI taps) and auto-GONE at rest.
     */
    static final class VortexView extends View {
        private static final int COUNT = 40;
        private final boolean frontLayer;
        private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pWind = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path petalPath = new Path();
        private final Path windPath = new Path();
        private final float[] theta = new float[COUNT];
        private final float[] rad = new float[COUNT];
        private final float[] yOff = new float[COUNT];
        private final float[] size = new float[COUNT];
        private final float[] spd = new float[COUNT];
        private final float[] spin = new float[COUNT];
        private final int[] color = new int[COUNT];
        private final boolean[] blossom = new boolean[COUNT];

        private boolean running = false;
        private long startMs = 0L;
        private long durationMs = ENTRANCE_TOTAL_MS;
        private float density = 1f;

        VortexView(Context c, boolean front) {
            super(c);
            this.frontLayer = front;
            setClickable(false);
            setFocusable(false);
            setVisibility(GONE);
            density = c.getResources().getDisplayMetrics().density;
            pWind.setStyle(Paint.Style.STROKE);
            pWind.setStrokeCap(Paint.Cap.ROUND);

            long seed = 0x5A1C07A1L;
            for (int i = 0; i < COUNT; i++) {
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                float r0 = ((seed >>> 33) & 0xFFFF) / 65535f;
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                float r1 = ((seed >>> 33) & 0xFFFF) / 65535f;
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                float r2 = ((seed >>> 33) & 0xFFFF) / 65535f;
                theta[i] = r0 * 6.2831853f;
                rad[i] = 0.14f + r1 * 0.34f;
                yOff[i] = -0.34f + r2 * 0.62f;
                size[i] = 8f + r1 * 11f;
                spd[i] = 3.4f + r2 * 2.8f;
                spin[i] = r0 * 6.2831853f;
                blossom[i] = (i % 6 == 0);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) { return false; }
        @Override public boolean dispatchTouchEvent(MotionEvent e) { return false; }

        boolean isRunning() { return running; }

        void start(long nowMs, long durMs, int palette) {
            this.startMs = nowMs;
            this.durationMs = Math.max(400L, durMs);
            int[] pal = PALETTES[Math.max(0, Math.min(PALETTES.length - 1, palette))];
            for (int i = 0; i < COUNT; i++) color[i] = pal[i % pal.length];
            running = true;
            setVisibility(VISIBLE);
            invalidate();
        }

        void stop() {
            running = false;
            setVisibility(GONE);
        }

        private float dp(float n) { return n * density; }

        @Override protected void onDraw(Canvas canvas) {
            if (!running) return;
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float tSec = (android.os.SystemClock.uptimeMillis() - startMs) * 0.001f;
            if (tSec < 0f) tSec = 0f;
            float totalSec = durationMs * 0.001f;
            float life = Math.min(1f, tSec / totalSec);
            float env = life < 0.14f ? (life / 0.14f) : (life > 0.68f ? (1f - (life - 0.68f) / 0.32f) : 1f);
            env = Math.max(0f, Math.min(1f, env));
            if (env <= 0.01f) return;

            float cx = w * 0.44f;
            float cy = h * 0.36f;

            // Back-layer soft luminous aura (zero-allocation: layered translucent circles, no per-frame shader).
            if (!frontLayer) {
                float auraEnv = env * (1f - life * 0.55f);
                int a1 = (int) (auraEnv * 62f);
                if (a1 > 0) {
                    pFill.setColor((a1 << 24) | 0xFFD6E8);
                    canvas.drawCircle(cx, cy, w * 0.42f, pFill);
                    pFill.setColor(((int) (auraEnv * 40f) << 24) | 0xFFFFE8F4);
                    canvas.drawCircle(cx, cy, w * 0.30f, pFill);
                    pFill.setColor(((int) (auraEnv * 24f) << 24) | 0xFFFFF6FA);
                    canvas.drawCircle(cx, cy, w * 0.18f, pFill);
                }
            }

            // Gossamer swirling wind-ribbon arcs circling her body!
            float windEnv = life < 0.72f ? env * (1f - life * 0.75f) : 0f;
            if (windEnv > 0.04f) {
                for (int ri = 0; ri < 3; ri++) {
                    boolean isFrontArc = (ri % 2 == 0);
                    if (isFrontArc != frontLayer) continue;
                    float rx = w * (0.26f + ri * 0.09f + life * 0.16f);
                    float ry = rx * 0.30f;
                    float yMid = cy + dp((ri - 1) * 44f - 28f * life);
                    float ang = tSec * (4.2f - ri * 0.6f) + ri * 2.1f;
                    float x0 = cx + (float) Math.cos(ang) * rx;
                    float y0 = yMid + (float) Math.sin(ang) * ry;
                    float xm = cx + (float) Math.cos(ang + 1.0f) * rx * 1.06f;
                    float ym = yMid + (float) Math.sin(ang + 1.0f) * ry * 1.06f;
                    float x1 = cx + (float) Math.cos(ang + 2.0f) * rx;
                    float y1 = yMid + (float) Math.sin(ang + 2.0f) * ry;
                    windPath.reset();
                    windPath.moveTo(x0, y0);
                    windPath.quadTo(xm, ym, x1, y1);
                    pWind.setStrokeWidth(dp(2.6f - ri * 0.4f));
                    int wa = (int) (windEnv * (155 - ri * 25));
                    pWind.setColor((wa << 24) | (ri == 1 ? 0xFFFFFF : 0xFFE0EE));
                    canvas.drawPath(windPath, pWind);
                }
            }

            // Sculpted notched pink Japanese sakura petals & 5-petal blossoms in 3D helical wind vortex!
            for (int i = 0; i < COUNT; i++) {
                float th = theta[i] + tSec * spd[i] * (1f - 0.32f * life);
                float depth = (float) Math.sin(th);
                boolean isFront = depth >= 0f;
                if (isFront != frontLayer) continue;

                float spread = 1f + life * 0.85f;
                float r = w * rad[i] * spread;
                float px = cx + (float) Math.cos(th) * r;
                float py = cy + h * yOff[i] * (0.65f + 0.45f * life)
                    + depth * dp(32f)
                    + (float) Math.sin(tSec * 3.1f + spin[i]) * dp(12f)
                    + (life * life * dp(58f));

                float depthScale = isFront ? (0.95f + depth * 0.30f) : (0.68f + depth * 0.16f);
                float sz = dp(size[i]) * depthScale * (1f - life * 0.15f);
                int pa = (int) (env * (isFront ? 240f : 165f));
                pFill.setColor((pa << 24) | (color[i] & 0x00FFFFFF));

                canvas.save();
                canvas.translate(px, py);
                canvas.rotate((float) Math.toDegrees(spin[i] + tSec * 3.6f * (i % 2 == 0 ? 1f : -1f)));
                float tumble = 0.42f + 0.58f * Math.abs((float) Math.cos(tSec * 4.5f + spin[i]));
                canvas.scale(tumble, 1f);

                if (blossom[i]) {
                    buildPetal(sz * 0.62f);
                    for (int k = 0; k < 5; k++) {
                        canvas.save();
                        canvas.rotate(k * 72f);
                        canvas.translate(0f, -sz * 0.42f);
                        canvas.drawPath(petalPath, pFill);
                        canvas.restore();
                    }
                    pFill.setColor((pa << 24) | 0xFFE599);
                    canvas.drawCircle(0f, 0f, Math.max(1.5f, sz * 0.15f), pFill);
                } else {
                    buildPetal(sz);
                    canvas.drawPath(petalPath, pFill);
                }
                canvas.restore();
            }
        }

        private void buildPetal(float s) {
            // Classic Japanese sakura petal silhouette: tapered base + soft rounded heart-notched tip!
            petalPath.reset();
            petalPath.moveTo(0f, s * 0.55f);
            petalPath.cubicTo(-s * 0.62f, s * 0.18f, -s * 0.52f, -s * 0.55f, -s * 0.14f, -s * 0.62f);
            petalPath.lineTo(0f, -s * 0.36f);
            petalPath.lineTo(s * 0.14f, -s * 0.62f);
            petalPath.cubicTo(s * 0.52f, -s * 0.55f, s * 0.62f, s * 0.18f, 0f, s * 0.55f);
            petalPath.close();
        }
    }
}
