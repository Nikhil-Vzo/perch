package local.c2.perch;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Process;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Process-wide thread-safe preload cache for Perch 3D assets.
 * - Preloads BOTH characters' immutable .p3d templates (shared read-only across
 *   HomeWall and StripGlView) and decoded ARGB_8888 texture Bitmaps on a low-priority
 *   background thread so EGL creation and character hot-swaps happen in milliseconds.
 * - Never recycles cached Bitmaps from individual GL threads; only drops the inactive
 *   character's Bitmaps under TRIM_MEMORY_RUNNING_CRITICAL.
 */
final class PerchAssetCache {
    private static final String TAG = "PerchCache";
    private static final Object LOCK = new Object();
    private static final Map<String, PerchGlRig.Template> TEMPLATES = new HashMap<String, PerchGlRig.Template>();
    private static final Map<String, Bitmap> TEXTURES = new HashMap<String, Bitmap>();
    private static final Map<String, PerchGlRig.AnimClip> CLIPS = new HashMap<String, PerchGlRig.AnimClip>();
    private static final String[] PRELOAD_CLIPS = {
        "rumba", "hiphop", "walk", "wave", "happy_idle", "thinking", "clap", "relax"
    };
    private static volatile boolean preloadStarted = false;

    private PerchAssetCache() {}

    /** Starts a single background warm-up thread for both characters (safe to call repeatedly). */
    static void preloadAsync(Context ctx) {
        if (preloadStarted || ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        synchronized (LOCK) {
            if (preloadStarted) return;
            preloadStarted = true;
        }
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                long t0 = System.nanoTime();
                warmCharacter(appCtx, PerchGlScene.CHAR_COMPANION);
                warmCharacter(appCtx, PerchGlScene.CHAR_AVATAR_A);
                for (int i = 0; i < PRELOAD_CLIPS.length; i++) {
                    try { getClip(appCtx, PRELOAD_CLIPS[i]); } catch (Throwable ignored) {}
                }
                long ms = (System.nanoTime() - t0) / 1_000_000L;
                Log.i(TAG, "Preloaded both 3D rigs, textures, and " + CLIPS.size() + " P3A1 clips in " + ms + " ms");
            }
        }, "PerchPreload");
        t.setDaemon(true);
        t.start();
    }

    private static void warmCharacter(Context ctx, String charId) {
        try {
            getTemplate(ctx, charId);
            boolean isA = PerchGlScene.CHAR_AVATAR_A.equals(charId);
            getTexture(ctx, isA ? PerchGlScene.ASSET_ATLAS_AVATAR_A : PerchGlScene.ASSET_ATLAS);
            getTexture(ctx, isA ? PerchGlScene.ASSET_HAIR_AVATAR_A : PerchGlScene.ASSET_HAIR);
            getTexture(ctx, isA ? "fly_avatar_a.png" : "fly_companion.png");
        } catch (Throwable t) {
            Log.w(TAG, "Preload failed for " + charId, t);
        }
    }

    static PerchGlRig.Template getTemplate(Context ctx, String charId) throws IOException {
        boolean isA = PerchGlScene.CHAR_AVATAR_A.equals(charId);
        String key = isA ? PerchGlScene.CHAR_AVATAR_A : PerchGlScene.CHAR_COMPANION;
        synchronized (LOCK) {
            PerchGlRig.Template cached = TEMPLATES.get(key);
            if (cached != null) return cached;
        }
        String path = isA ? PerchGlScene.ASSET_MODEL_AVATAR_A : PerchGlScene.ASSET_MODEL;
        PerchGlRig.Template loaded;
        InputStream is = ctx.getAssets().open(path);
        try {
            loaded = PerchGlRig.loadTemplate(is);
        } finally {
            is.close();
        }
        synchronized (LOCK) {
            PerchGlRig.Template existing = TEMPLATES.get(key);
            if (existing != null) return existing;
            TEMPLATES.put(key, loaded);
            return loaded;
        }
    }

    static Bitmap getTexture(Context ctx, String assetPath) throws IOException {
        synchronized (LOCK) {
            Bitmap cached = TEXTURES.get(assetPath);
            if (cached != null && !cached.isRecycled()) return cached;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inScaled = false;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap decoded;
        InputStream is = ctx.getAssets().open(assetPath);
        try {
            decoded = BitmapFactory.decodeStream(is, null, opts);
        } finally {
            is.close();
        }
        if (decoded == null) throw new IOException("Failed to decode " + assetPath);
        synchronized (LOCK) {
            Bitmap existing = TEXTURES.get(assetPath);
            if (existing != null && !existing.isRecycled()) {
                decoded.recycle();
                return existing;
            }
            TEXTURES.put(assetPath, decoded);
            return decoded;
        }
    }

    static PerchGlRig.AnimClip getClip(Context ctx, String clipName) throws IOException {
        if (clipName == null || clipName.isEmpty()) return null;
        synchronized (LOCK) {
            PerchGlRig.AnimClip cached = CLIPS.get(clipName);
            if (cached != null) return cached;
        }
        PerchGlRig.AnimClip loaded;
        InputStream is = ctx.getAssets().open("anims/" + clipName + ".p3a");
        try {
            loaded = PerchGlRig.loadClip(clipName, is);
        } finally {
            is.close();
        }
        synchronized (LOCK) {
            PerchGlRig.AnimClip existing = CLIPS.get(clipName);
            if (existing != null) return existing;
            CLIPS.put(clipName, loaded);
            return loaded;
        }
    }

    /** Drops only the inactive character's decoded texture Bitmaps under critical RAM pressure. */
    static void trimInactive(String keepCharId) {
        boolean keepA = PerchGlScene.CHAR_AVATAR_A.equals(keepCharId);
        String dropAtlas = keepA ? PerchGlScene.ASSET_ATLAS : PerchGlScene.ASSET_ATLAS_AVATAR_A;
        String dropHair = keepA ? PerchGlScene.ASSET_HAIR : PerchGlScene.ASSET_HAIR_AVATAR_A;
        synchronized (LOCK) {
            Bitmap a = TEXTURES.remove(dropAtlas);
            if (a != null && !a.isRecycled()) a.recycle();
            Bitmap h = TEXTURES.remove(dropHair);
            if (h != null && !h.isRecycled()) h.recycle();
        }
    }
}
