package local.c2.perch;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Real-time GLES 2.0 3D scene for Perch 3.0 ("iPhone Perch Edition") on Realme C2 / PowerVR GE8320.
 * Zero per-frame heap allocations; pure Java + GLES 2.0 (zero native ABI risk).
 */
public final class PerchGlScene {
    public static final String ASSET_MODEL = "perch3d/perch.p3d";
    public static final String ASSET_ATLAS = "perch3d/atlas.png";
    public static final String ASSET_HAIR = "perch3d/hair.png";
    public static final String ASSET_MODEL_AVATAR_A = "perch3d/avatar_a.p3d";
    public static final String ASSET_ATLAS_AVATAR_A = "perch3d/avatar_a_atlas.png";
    public static final String ASSET_HAIR_AVATAR_A = "perch3d/avatar_a_hair.png";
    public static final String CHAR_COMPANION = "companion";
    public static final String CHAR_AVATAR_A = "avatar_a";
    public static final String VRM_ATTRIBUTION =
        "VRM1_Constraint_Twist_Sample v1.0.1 (c) 2022 pixiv Inc. / AvatarSample_A by VRoid";

    private static final int MAX_PARTICLES = 48; // 0..17 ambient, 18..25 charging, 26..47 tap burst
    private static final int CHARGING_START = 18, CHARGING_COUNT = 8;
    private static final int BURST_START = 26, BURST_COUNT = 22;

    private final Context ctx;
    private PerchGlRig rig;
    private boolean ready = false;
    private String lastError = "";
    private int viewW = 720, viewH = 1560;

    // Thread-safe volatile controls (written from UI/Touch/Handler threads, read on GLThread)
    private volatile String pendingCharacter = CHAR_COMPANION;
    private String activeCharacter = CHAR_COMPANION;
    private volatile String pendingPose = "idle";
    private volatile boolean poseDirty = true;
    private volatile float pendingEnergy = 1.0f;
    private volatile boolean pendingLipSync = true;
    private volatile float pendingSpeakDur = 0f;
    private volatile int pendingSpeakSeed = 0;
    private volatile boolean drawBackdrop = true;
    private volatile boolean stripBustMode = false;
    private volatile boolean stripLoungeMode = false;
    private float loungeBlend = 0f;
    private volatile boolean stripMirrorX = false;
    private volatile boolean kbdPeekMode = false;
    private volatile int kbdLipOverlapPx = 26;
    private volatile boolean kbdTapLPending = false, kbdTapRPending = false;
    private volatile float kbdHandLx = 0.24f, kbdHandRx = 0.76f;
    private volatile float kbdPressL = 0f, kbdPressR = 0f;
    private volatile boolean tapPending = false;
    private volatile boolean landPending = false;
    private volatile boolean blinkPending = false;
    private volatile boolean resetRotPending = false;
    private volatile boolean directRotPending = false;
    private volatile float directYaw = 0f, directPitch = 0f;
    private volatile float dragAccumYaw = 0f, dragAccumPitch = 0f;
    private volatile boolean flingPending = false;
    private volatile float flingYawVel = 0f, flingPitchVel = 0f;
    private volatile float pendingImpX = 0f, pendingImpY = 0f;
    private final Object ctrlLock = new Object();

    // Transform & environment controls
    private volatile float tfCx = 0.5f, tfBottomY = 0.90f, tfHeightScale = 0.62f, tfBank = 0f, tfAlpha = 1f;
    private volatile int envTop = 0xFFFFF6E3, envMid = 0xFFEDE2F7, envBot = 0xFFDFD3EF;
    private volatile boolean envNight = false, envCharging = false, envLocked = false;
    private volatile float envDim = 0f;
    private volatile float topScrim = 0f;
    private volatile float waveMode = 1f;
    private volatile float minBubbleTopPx = 336f;
    private volatile float gazeX = 0f, gazeY = 0f, gazeStrength = 0f;

    // Speech bubble cache (rendered lazily to Canvas Bitmap only when msg changes)
    private volatile String pendingBubbleMsg = "";
    private volatile float bubbleAlpha = 0f, bubblePop = 1f;
    private String uploadedBubbleMsg = "";
    private int bubbleTex = 0;
    private int bubbleW = 0, bubbleH = 0;

    // Interactive rotation physics state (GLThread-owned)
    private float yaw = 0f, pitch = 0f;
    private float yawVel = 0f, pitchVel = 0f;
    private float nightMix = 0f;

    // GL Handles
    private int progChar, progOutline, progSky, progQuad;
    private int texAtlas, texHair, texSparkle;
    private final int[] posVbo = new int[5];
    private final int[] attrVbo = new int[5];
    private final int[] ibo = new int[5];
    private int skyVbo;
    private int quadVbo;

    // Uniform/Attribute locations
    private int cPos, cNorm, cUv, cJnt, cWgt, cBones, cMvp, cModelRot, cTex, cShade, cMatKind, cAlpha, cNight, cLight, cArmLift;
    private int oPos, oONorm, oUv, oJnt, oWgt, oBones, oMvp, oWidth, oColor, oAlpha, oTex;
    private int sQuadPos, sTop, sMid, sBot, sTime, sAspect, sNight, sDim, sTopScrim, sWaveMode, sShadow;
    private int qPos, qUv, qCol, qTex;

    // Pre-allocated matrices & buffers (zero GC per frame!)
    private final float[] projMat = new float[16];
    private final float[] viewMat = new float[16];
    private final float[] modelMat = new float[16];
    private final float[] tmpMat = new float[16];
    private final float[] mvpMat = new float[16];
    private final float[] modelRot3 = new float[9];
    private final float[] lightDir = { 0.34f, 0.48f, 0.81f };

    // Particle pool (flat arrays, zero allocations!)
    private final float[] pX = new float[MAX_PARTICLES];
    private final float[] pY = new float[MAX_PARTICLES];
    private final float[] pVx = new float[MAX_PARTICLES];
    private final float[] pVy = new float[MAX_PARTICLES];
    private final float[] pLife = new float[MAX_PARTICLES];
    private final float[] pMaxLife = new float[MAX_PARTICLES];
    private final float[] pSize = new float[MAX_PARTICLES];
    private final float[] pColR = new float[MAX_PARTICLES];
    private final float[] pColG = new float[MAX_PARTICLES];
    private final float[] pColB = new float[MAX_PARTICLES];
    private final float[] pVerts = new float[MAX_PARTICLES * 6 * 8]; // 2 tris * 8 floats (xy, uv, rgba)
    private FloatBuffer pBuf;
    private final float[] bVerts = new float[6 * 8];
    private FloatBuffer bBuf;
    private int rng = 0x1F2E3D4C;

    // Reusable Canvas helpers for bubble text rasterization (off hot frame path)
    private Bitmap bubbleBmp;
    private Canvas bubbleCanvas;
    private final Paint bubblePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint bubbleTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bubbleRect = new RectF();
    private final Path bubblePath = new Path();

    public PerchGlScene(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        float l = (float) Math.sqrt(lightDir[0] * lightDir[0] + lightDir[1] * lightDir[1] + lightDir[2] * lightDir[2]);
        lightDir[0] /= l; lightDir[1] /= l; lightDir[2] /= l;
        pBuf = ByteBuffer.allocateDirect(pVerts.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        bBuf = ByteBuffer.allocateDirect(bVerts.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        initAmbientParticles();
    }

    // ---------- Public Thread-Safe Controls ----------
    public void setCharacter(String charId) {
        pendingCharacter = CHAR_AVATAR_A.equals(charId) ? CHAR_AVATAR_A : CHAR_COMPANION;
    }

    public String getActiveCharacter() { return activeCharacter; }

    public void setPose(String pose) {
        pendingPose = pose == null ? "idle" : pose;
        poseDirty = true;
    }

    public void setEnergy(float mult) {
        pendingEnergy = mult;
    }

    public void setLipSyncEnabled(boolean on) {
        pendingLipSync = on;
    }

    public void speak(String msg) {
        if (msg == null || msg.trim().isEmpty()) return;
        pendingSpeakDur = clamp(0.8f + msg.length() * 0.065f, 1.0f, 3.8f);
        pendingSpeakSeed = msg.hashCode();
    }

    public boolean isSpeaking() {
        return rig != null && rig.isSpeaking();
    }

    public void setRotation(float yawRad, float pitchRad) {
        synchronized (ctrlLock) {
            directYaw = yawRad;
            directPitch = clamp(pitchRad, -0.38f, 0.38f);
            directRotPending = true;
            dragAccumYaw = 0f;
            dragAccumPitch = 0f;
            flingPending = false;
            resetRotPending = false;
        }
    }

    public void addDragDelta(float deltaYawRad, float deltaPitchRad) {
        synchronized (ctrlLock) {
            dragAccumYaw += deltaYawRad;
            dragAccumPitch += deltaPitchRad;
            resetRotPending = false;
        }
    }

    public void fling(float yawVelRadPerSec, float pitchVelRadPerSec) {
        synchronized (ctrlLock) {
            flingYawVel = clamp(yawVelRadPerSec, -16f, 16f);
            flingPitchVel = clamp(pitchVelRadPerSec, -6f, 6f);
            flingPending = true;
            resetRotPending = false;
        }
    }

    public void resetRotation() {
        resetRotPending = true;
    }

    public float getYaw() { return yaw; }
    public float getPitch() { return pitch; }

    public void setTransform(float centerXNorm, float bottomYNorm, float heightScale, float bankRad, float alpha) {
        tfCx = centerXNorm;
        tfBottomY = bottomYNorm;
        tfHeightScale = clamp(heightScale, 0.05f, 2.2f);
        tfBank = bankRad;
        tfAlpha = clamp(alpha, 0f, 1f);
    }

    public void setEnvironment(int topColor, int midColor, int botColor,
                               boolean isNight, boolean charging, boolean locked, float dimAmount) {
        envTop = topColor;
        envMid = midColor;
        envBot = botColor;
        envNight = isNight;
        envCharging = charging;
        envLocked = locked;
        envDim = clamp(dimAmount, 0f, 1f);
    }

    public void setDrawBackdrop(boolean draw) {
        drawBackdrop = draw;
    }

    public void setStripBustMode(boolean on) {
        stripBustMode = on;
        if (on) drawBackdrop = false;
    }

    public void setStripLoungeMode(boolean on) {
        stripLoungeMode = on;
    }

    public void setStripMirrorX(boolean mirror) {
        stripMirrorX = mirror;
    }

    public void setKbdPeekMode(boolean on, int lipOverlapPx) {
        kbdPeekMode = on;
        kbdLipOverlapPx = Math.max(0, lipOverlapPx);
        if (on) drawBackdrop = false;
    }

    public void triggerKbdTap(boolean left) {
        if (left) kbdTapLPending = true;
        else kbdTapRPending = true;
    }

    public float getKbdHandNormX(boolean left) { return left ? kbdHandLx : kbdHandRx; }
    public float getKbdPress(boolean left) { return left ? kbdPressL : kbdPressR; }

    public void setTopScrim(float scrim) {
        topScrim = clamp(scrim, 0f, 0.65f);
    }

    public void setBorderWave(boolean sWave) {
        waveMode = sWave ? 1f : 0f;
    }

    public void setMinBubbleTopPx(float px) {
        minBubbleTopPx = clamp(px, 140f, 520f);
    }

    public void setBubbleText(String msg, float alpha, float pop) {
        String clean = msg == null ? "" : msg;
        if (!clean.isEmpty() && !clean.equals(pendingBubbleMsg) && pendingLipSync) {
            speak(clean);
        }
        pendingBubbleMsg = clean;
        bubbleAlpha = clamp(alpha, 0f, 1f);
        bubblePop = clamp(pop, 0.01f, 1.35f);
    }

    public void setGazeTarget(float xNorm, float yNorm, float strength) {
        gazeX = clamp(xNorm, -1f, 1f);
        gazeY = clamp(yNorm, -1f, 1f);
        gazeStrength = clamp(strength, 0f, 1f);
    }

    public void setSpringImpulse(float vx, float vy) {
        synchronized (ctrlLock) {
            pendingImpX = clamp(pendingImpX + vx, -3f, 3f);
            pendingImpY = clamp(pendingImpY + vy, -3f, 3f);
        }
    }

    public void triggerTapReaction() {
        tapPending = true;
    }

    public void triggerLanding() {
        landPending = true;
    }

    public void triggerBlink() {
        blinkPending = true;
    }

    public boolean isReady() { return ready; }
    public String getLastError() { return lastError; }

    /** Approximate GPU texture + VBO + IBO VRAM footprint in bytes. */
    public int getEstimatedGpuBytes() {
        int rigBytes = rig == null ? 0 : rig.getGpuStaticBytes();
        int texBytes = (1024 * 1024 * 4 + (1024 * 1024 * 4) / 3) // atlas RGBA8 + mips
            + (256 * 512 * 4 + (256 * 512 * 4) / 3)             // hair RGBA8 + mips
            + (64 * 64 * 4)                                      // sparkle
            + (bubbleW > 0 ? bubbleW * bubbleH * 4 : 0);
        return rigBytes + texBytes;
    }

    // ---------- GLThread Lifecycle ----------
    public void onSurfaceCreated(int width, int height) {
        ready = false;
        lastError = "";
        viewW = Math.max(1, width);
        viewH = Math.max(1, height);
        try {
            progChar = PerchGlShaders.link(PerchGlShaders.CHAR_VS, PerchGlShaders.CHAR_FS);
            progOutline = PerchGlShaders.link(PerchGlShaders.OUTLINE_VS, PerchGlShaders.OUTLINE_FS);
            boolean liteMode = stripBustMode || kbdPeekMode;
            if (!liteMode) {
                progSky = PerchGlShaders.link(PerchGlShaders.SKY_VS, PerchGlShaders.SKY_FS);
                progQuad = PerchGlShaders.link(PerchGlShaders.QUAD_VS, PerchGlShaders.QUAD_FS);
            }
            lookupLocations();

            if (!liteMode) {
                texSparkle = createSparkleTexture();
            }
            loadCharacterAssets(pendingCharacter);

            if (!liteMode) {
                int[] tmp = new int[2];
                GLES20.glGenBuffers(2, tmp, 0);
                skyVbo = tmp[0];
                quadVbo = tmp[1];
                float[] fullTri = { -1f, -1f, 3f, -1f, -1f, 3f };
                FloatBuffer sb = ByteBuffer.allocateDirect(fullTri.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
                sb.put(fullTri).position(0);
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, skyVbo);
                GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, fullTri.length * 4, sb, GLES20.GL_STATIC_DRAW);
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
            }

            Matrix.setLookAtM(viewMat, 0, 0f, 0f, 4.2f, 0f, 0f, 0f, 0f, 1f, 0f);
            onSurfaceChanged(viewW, viewH);

            GLES20.glDisable(GLES20.GL_DITHER);
            GLES20.glClearColor(0f, 0f, 0f, drawBackdrop ? 1f : 0f);
            ready = true;
        } catch (Throwable t) {
            lastError = String.valueOf(t.getMessage());
            ready = false;
        }
    }

    public void onSurfaceChanged(int width, int height) {
        viewW = Math.max(1, width);
        viewH = Math.max(1, height);
        GLES20.glViewport(0, 0, viewW, viewH);
        float aspect = (float) viewW / (float) viewH;
        Matrix.perspectiveM(projMat, 0, (stripBustMode || kbdPeekMode) ? 26f : 30f, aspect, (stripBustMode || kbdPeekMode) ? 0.15f : 0.5f, 20f);
    }

    public void onDestroy() {
        ready = false;
        if (progChar != 0) { GLES20.glDeleteProgram(progChar); progChar = 0; }
        if (progOutline != 0) { GLES20.glDeleteProgram(progOutline); progOutline = 0; }
        if (progSky != 0) { GLES20.glDeleteProgram(progSky); progSky = 0; }
        if (progQuad != 0) { GLES20.glDeleteProgram(progQuad); progQuad = 0; }
        int[] tex = { texAtlas, texHair, texSparkle, bubbleTex };
        GLES20.glDeleteTextures(tex.length, tex, 0);
        texAtlas = texHair = texSparkle = bubbleTex = 0;
        GLES20.glDeleteBuffers(5, posVbo, 0);
        GLES20.glDeleteBuffers(5, attrVbo, 0);
        GLES20.glDeleteBuffers(5, ibo, 0);
        int[] q = { skyVbo, quadVbo };
        GLES20.glDeleteBuffers(2, q, 0);
        skyVbo = quadVbo = 0;
        uploadedBubbleMsg = "";
        if (bubbleBmp != null) { bubbleBmp.recycle(); bubbleBmp = null; bubbleCanvas = null; }
        rig = null;
    }

    private void loadCharacterAssets(String charId) throws IOException {
        boolean isA = CHAR_AVATAR_A.equals(charId);
        String modelPath = isA ? ASSET_MODEL_AVATAR_A : ASSET_MODEL;
        String atlasPath = isA ? ASSET_ATLAS_AVATAR_A : ASSET_ATLAS;
        String hairPath = isA ? ASSET_HAIR_AVATAR_A : ASSET_HAIR;

        if (texAtlas != 0 || texHair != 0) {
            int[] oldTex = { texAtlas, texHair };
            GLES20.glDeleteTextures(2, oldTex, 0);
            texAtlas = texHair = 0;
        }
        if (posVbo[0] != 0) {
            GLES20.glDeleteBuffers(5, posVbo, 0);
            GLES20.glDeleteBuffers(5, attrVbo, 0);
            GLES20.glDeleteBuffers(5, ibo, 0);
            for (int i = 0; i < 5; i++) posVbo[i] = attrVbo[i] = ibo[i] = 0;
        }

        rig = PerchGlRig.fromTemplate(PerchAssetCache.getTemplate(ctx, charId));
        texAtlas = loadAssetTexture(atlasPath, false);
        texHair = loadAssetTexture(hairPath, true);
        uploadMesh(0, rig.bodyMesh, rig.bodyMesh.posBuf, GLES20.GL_STATIC_DRAW);
        uploadMesh(1, rig.faceMesh, rig.facePosBuf, GLES20.GL_DYNAMIC_DRAW);
        uploadMesh(2, rig.hairMesh, rig.hairMesh.posBuf, GLES20.GL_STATIC_DRAW);
        uploadMesh(3, rig.lHandMesh, rig.lHandMesh.posBuf, GLES20.GL_STATIC_DRAW);
        uploadMesh(4, rig.rHandMesh, rig.rHandMesh.posBuf, GLES20.GL_STATIC_DRAW);
        activeCharacter = isA ? CHAR_AVATAR_A : CHAR_COMPANION;
        applyPoseAndClip(pendingPose);
        poseDirty = false;
    }

    private static String clipNameForPose(String pose) {
        if (pose == null) return null;
        String p = pose.toLowerCase(java.util.Locale.US);
        if ("rumba".equals(p)) return "rumba";
        if ("hiphop".equals(p)) return "hiphop";
        if ("walk".equals(p)) return "walk";
        if ("wave".equals(p) || "wave2".equals(p)) return "wave";
        if ("think".equals(p)) return "thinking";
        if ("clap".equals(p) || "cheer".equals(p)) return "clap";
        if ("relax".equals(p) || "stand".equals(p)) return "relax";
        if ("happy".equals(p) || "dance".equals(p)) return "happy_idle";
        return null;
    }

    private void applyPoseAndClip(String pose) {
        if (rig == null) return;
        rig.setPose(pose);
        if (stripBustMode || kbdPeekMode) {
            rig.setClip(null);
            return;
        }
        String cn = clipNameForPose(pose);
        if (cn == null) {
            rig.setClip(null);
            return;
        }
        try {
            rig.setClip(PerchAssetCache.getClip(ctx, cn));
        } catch (Throwable t) {
            rig.setClip(null);
        }
    }

    /** Zero-allocation per-frame simulation & GLES 2.0 draw. */
    public void onFrame(float dtSec, float timeSec) {
        if (!ready) return;
        String wantChar = pendingCharacter;
        if (!wantChar.equals(activeCharacter)) {
            try {
                loadCharacterAssets(wantChar);
            } catch (IOException e) {
                lastError = "Character swap failed: " + e.getMessage();
                pendingCharacter = activeCharacter;
            }
        }
        if (rig == null) return;
        float dt = clamp(dtSec, 0.001f, 0.05f);

        // 1. Drain thread-safe commands
        if (poseDirty) {
            poseDirty = false;
            applyPoseAndClip(pendingPose);
        }
        if (tapPending) {
            tapPending = false;
            rig.triggerTap();
            spawnTapBurst();
        }
        if (landPending) {
            landPending = false;
            rig.triggerLanding();
        }
        if (blinkPending) {
            blinkPending = false;
            rig.triggerBlink();
        }
        if (kbdTapLPending) { kbdTapLPending = false; rig.triggerKbdTap(true); }
        if (kbdTapRPending) { kbdTapRPending = false; rig.triggerKbdTap(false); }

        float dYaw = 0f, dPitch = 0f, impX = 0f, impY = 0f;
        boolean doDirect = false, doFling = false;
        float tYaw = 0f, tPitch = 0f, fYv = 0f, fPv = 0f;
        synchronized (ctrlLock) {
            if (directRotPending) {
                directRotPending = false;
                doDirect = true; tYaw = directYaw; tPitch = directPitch;
            }
            if (dragAccumYaw != 0f || dragAccumPitch != 0f) {
                dYaw = dragAccumYaw; dPitch = dragAccumPitch;
                dragAccumYaw = 0f; dragAccumPitch = 0f;
            }
            if (flingPending) {
                flingPending = false;
                doFling = true; fYv = flingYawVel; fPv = flingPitchVel;
            }
            if (pendingImpX != 0f || pendingImpY != 0f) {
                impX = pendingImpX; impY = pendingImpY;
                pendingImpX = 0f; pendingImpY = 0f;
            }
        }
        if (impX != 0f || impY != 0f) rig.setSpringImpulse(impX, impY);

        // 2. Smooth inertial rotation physics (Apple-smooth momentum + hair whip!)
        if (doDirect) {
            yaw = tYaw;
            pitch = tPitch;
            yawVel = 0f;
            pitchVel = 0f;
        }
        if (dYaw != 0f || dPitch != 0f) {
            yaw += dYaw;
            pitch = clamp(pitch + dPitch, -0.38f, 0.38f);
            float instYv = dYaw / dt;
            yawVel = yawVel * 0.45f + instYv * 0.55f;
        }
        if (doFling) {
            yawVel = fYv;
            pitchVel = fPv;
        }
        if (resetRotPending) {
            // Wrap yaw to shortest path toward 0
            float wrapped = (float) Math.atan2(Math.sin(yaw), Math.cos(yaw));
            yaw = wrapped;
            float ret = 1f - (float) Math.exp(-5.5f * dt);
            yaw += (0f - yaw) * ret;
            pitch += (0f - pitch) * ret;
            yawVel *= (float) Math.exp(-8f * dt);
            if (Math.abs(yaw) < 0.004f && Math.abs(pitch) < 0.004f) {
                yaw = 0f; pitch = 0f; resetRotPending = false;
            }
        } else if (dYaw == 0f && dPitch == 0f) {
            yaw += yawVel * dt;
            pitch = clamp(pitch + pitchVel * dt, -0.38f, 0.38f);
            float damp = (float) Math.exp(-2.85f * dt);
            yawVel *= damp;
            pitchVel *= (float) Math.exp(-5.5f * dt);
            // Soft spring returns pitch gently toward eye-level
            pitch *= (float) Math.exp(-1.1f * dt);
            if (Math.abs(yawVel) < 0.002f) yawVel = 0f;
        }
        rig.setRotationVelocity(yawVel, pitchVel);
        rig.setGaze(gazeX, gazeY, gazeStrength);
        rig.setEnergy(pendingEnergy);
        rig.setLipSyncEnabled(pendingLipSync);
        if (pendingSpeakDur > 0f) {
            float dSec = pendingSpeakDur;
            int sd = pendingSpeakSeed;
            pendingSpeakDur = 0f;
            rig.speak(dSec, sd);
        }

        // 3. Advance skeletal animation, hair/hem spring physics, and Face morphs
        rig.update(dt, timeSec);
        if (rig.facePosDirty) {
            rig.facePosDirty = false;
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, posVbo[1]);
            rig.facePosBuf.position(0);
            GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, 0, rig.facePosBuf.capacity(), rig.facePosBuf);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        }

        float nightTarget = envNight ? 1f : 0f;
        nightMix += (nightTarget - nightMix) * (1f - (float) Math.exp(-3.0f * dt));

        // 4. Clear + Pastel Sky Backdrop (with grounded oval contact shadow!) + ambient sparkles BEHIND character!
        float cx = tfCx, by = tfBottomY, hs = tfHeightScale, bank = tfBank, alpha = tfAlpha;
        if (drawBackdrop) {
            GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT);
            drawSkyBackdrop(timeSec, cx, by, hs, alpha);
            // Soft ambient & charging-orbit sparkles behind Perch so they never cover face/bubble/sneakers!
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            updateAndDrawParticles(dt, timeSec, cx, by, hs, false);
            GLES20.glDisable(GLES20.GL_BLEND);
        } else {
            GLES20.glClearColor(0f, 0f, 0f, 0f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        }

        if (stripBustMode) {
            float targetL = stripLoungeMode ? 1f : 0f;
            if (loungeBlend < targetL) {
                loungeBlend = Math.min(1f, loungeBlend + dt / 1.05f);
            } else if (loungeBlend > targetL) {
                loungeBlend = Math.max(0f, loungeBlend - dt / 0.58f);
            }
        } else {
            loungeBlend = 0f;
        }

        // 5. Build Model-View-Projection matrix
        float aspect = (float) viewW / (float) viewH;
        if (kbdPeekMode) {
            // Live 3D peeking over keyboard ledge: torso/face/hair clipped BEHIND kbTop,
            // while both articulated 30-finger hands reach UNCLIPPED onto the keyboard top bezel!
            boolean isA = CHAR_AVATAR_A.equals(activeCharacter);
            float hx = rig.getHeadWorldX();
            float hy = rig.getHeadWorldY();
            float hz = rig.getHeadWorldZ();
            float tgtY = hy + (isA ? 0.014f : 0.022f);
            float camZ = hz + (isA ? 1.18f : 1.24f);
            Matrix.setLookAtM(viewMat, 0, hx, tgtY + 0.11f, camZ, hx, tgtY - 0.02f, hz + 0.12f, 0f, 1f, 0f);
            Matrix.setIdentityM(modelMat, 0);
            modelRot3[0] = 1f; modelRot3[1] = 0f; modelRot3[2] = 0f;
            modelRot3[3] = 0f; modelRot3[4] = 1f; modelRot3[5] = 0f;
            modelRot3[6] = 0f; modelRot3[7] = 0f; modelRot3[8] = 1f;
            Matrix.multiplyMM(mvpMat, 0, projMat, 0, viewMat, 0);

            // Project live 3D hand coordinates to 0..1 view X so contact shadows track fingertips exactly!
            kbdHandLx = projectNormX(rig.getLeftHandWorldX(), rig.getLeftHandWorldY(), rig.getLeftHandWorldZ(), 0.24f);
            kbdHandRx = projectNormX(rig.getRightHandWorldX(), rig.getRightHandWorldY(), rig.getRightHandWorldZ(), 0.76f);
            kbdPressL = rig.getKbdPressL();
            kbdPressR = rig.getKbdPressR();
        } else if (stripBustMode && loungeBlend > 0.001f) {
            // Smooth animated transition: upright corner peek (s=0) <-> horizontal full-body border lounge (s=1)!
            boolean isA = CHAR_AVATAR_A.equals(activeCharacter);
            float s = loungeBlend * loungeBlend * (3f - 2f * loungeBlend);
            // Slight graceful upward arc at midpoint so she lifts gently before settling onto the ledge!
            float arcLift = (float) Math.sin(s * Math.PI) * 0.09f;

            float hx = rig.getHeadWorldX();
            float hy = rig.getHeadWorldY();
            float hz = rig.getHeadWorldZ();
            float midY = (rig.minY + rig.maxY) * 0.50f;

            // Start state (upright peeking in her corner inside full-width strip viewport)
            float startOffX = isA ? 0.42f : 0.46f;
            float startTgtX = hx + (stripMirrorX ? -startOffX : startOffX);
            float startCamX = startTgtX + (stripMirrorX ? -0.02f : 0.02f);
            float startTgtY = hy + (isA ? 0.036f : 0.048f);
            float startCamZ = hz + (isA ? 1.18f : 1.32f);
            float startYaw  = stripMirrorX ? -11f : 11f;
            float startRoll = stripMirrorX ? -3.5f : 3.5f;

            // End state (full-width horizontal lying lounge across 720x312 top border)
            float endCamZ = isA ? 1.98f : 2.04f;
            float endLookY = midY + 0.085f;
            float bobY = (float) Math.sin(timeSec * 1.15f) * 0.006f * s;

            float tgtX = startTgtX + (0f - startTgtX) * s;
            float tgtY = startTgtY + (endLookY - startTgtY) * s;
            float tgtZ = hz + (0f - hz) * s;
            float camX = startCamX + (0f - startCamX) * s;
            float camY = (startTgtY + 0.01f) + (endLookY - (startTgtY + 0.01f)) * s;
            float camZ = startCamZ + (endCamZ - startCamZ) * s;
            Matrix.setLookAtM(viewMat, 0, camX, camY, camZ, tgtX, tgtY, tgtZ, 0f, 1f, 0f);

            float pivX = hx + (0f - hx) * s;
            float pivY = hy + ((midY + 0.088f + bobY) - hy) * s + arcLift;
            float pivZ = hz + (0f - hz) * s;
            float rollDeg = startRoll + (89f - startRoll) * s;
            float yawDeg = startYaw * (1f - s);

            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, pivX, pivY, pivZ);
            Matrix.rotateM(modelMat, 0, rollDeg, 0f, 0f, 1f);
            Matrix.rotateM(modelMat, 0, yawDeg, 0f, 1f, 0f);
            Matrix.translateM(modelMat, 0, -(hx + (0f - hx) * s), -(hy + (midY - hy) * s), -(hz + (0f - hz) * s));
            modelRot3[0] = modelMat[0]; modelRot3[1] = modelMat[1]; modelRot3[2] = modelMat[2];
            modelRot3[3] = modelMat[4]; modelRot3[4] = modelMat[5]; modelRot3[5] = modelMat[6];
            modelRot3[6] = modelMat[8]; modelRot3[7] = modelMat[9]; modelRot3[8] = modelMat[10];
            Matrix.multiplyMM(tmpMat, 0, viewMat, 0, modelMat, 0);
            Matrix.multiplyMM(mvpMat, 0, projMat, 0, tmpMat, 0);
        } else if (stripBustMode) {
            // Real 3D peeking bust camera:
            //   - Per-character scale so AvatarSample A matches Default's crown height & shoulder richness!
            //   - Horizontal target shift pins head at x~128 px inside the 380 px wide TextureView,
            //     leaving ~250 px of unclipped room for raised waving/peace/pointing 3D hands!
            boolean isA = CHAR_AVATAR_A.equals(activeCharacter);
            float hx = rig.getHeadWorldX();
            float hy = rig.getHeadWorldY();
            float hz = rig.getHeadWorldZ();
            float tgtY = hy + (isA ? 0.036f : 0.048f);
            float camZ = hz + (isA ? 0.92f : 1.08f);
            float offX = isA ? 0.128f : 0.150f;
            float tgtX = hx + (stripMirrorX ? -offX : offX);
            float camX = tgtX + (stripMirrorX ? -0.02f : 0.02f);
            Matrix.setLookAtM(viewMat, 0, camX, tgtY + 0.01f, camZ, tgtX, tgtY, hz, 0f, 1f, 0f);
            float peekYawDeg = (stripMirrorX ? -11f : 11f) + (float) Math.sin(timeSec * 0.72f) * 3.8f;
            float peekRollDeg = (stripMirrorX ? -3.5f : 3.5f) + (float) Math.sin(timeSec * 0.55f + 0.9f) * 1.4f;
            float peekPitchDeg = (float) Math.sin(timeSec * 0.95f) * 1.6f;
            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, hx, hy, hz);
            Matrix.rotateM(modelMat, 0, peekRollDeg, 0f, 0f, 1f);
            Matrix.rotateM(modelMat, 0, peekYawDeg, 0f, 1f, 0f);
            Matrix.rotateM(modelMat, 0, peekPitchDeg, 1f, 0f, 0f);
            Matrix.translateM(modelMat, 0, -hx, -hy, -hz);
            modelRot3[0] = modelMat[0]; modelRot3[1] = modelMat[1]; modelRot3[2] = modelMat[2];
            modelRot3[3] = modelMat[4]; modelRot3[4] = modelMat[5]; modelRot3[5] = modelMat[6];
            modelRot3[6] = modelMat[8]; modelRot3[7] = modelMat[9]; modelRot3[8] = modelMat[10];
            Matrix.multiplyMM(tmpMat, 0, viewMat, 0, modelMat, 0);
            Matrix.multiplyMM(mvpMat, 0, projMat, 0, tmpMat, 0);
        } else {
            float halfSpanY = 4.2f * (float) Math.tan(Math.toRadians(15.0)); // 1.1254
            float modelH = Math.max(1.0f, rig.maxY - rig.minY);
            float scale = (hs * 2f * halfSpanY) / modelH;
            float worldX = (cx - 0.5f) * 2f * halfSpanY * aspect;
            float worldFootY = (0.5f - by) * 2f * halfSpanY;
            float centerOffY = scale * modelH * 0.5f;

            Matrix.setIdentityM(modelMat, 0);
            Matrix.translateM(modelMat, 0, worldX, worldFootY + centerOffY, 0f);
            Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(bank), 0f, 0f, 1f);
            Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(pitch), 1f, 0f, 0f);
            Matrix.rotateM(modelMat, 0, (float) Math.toDegrees(yaw), 0f, 1f, 0f);
            Matrix.translateM(modelMat, 0, 0f, -centerOffY, 0f);
            Matrix.scaleM(modelMat, 0, scale, scale, scale);

            // Extract upper-left 3x3 normalized rotation for sky-locked lighting
            float invS = 1f / scale;
            modelRot3[0] = modelMat[0] * invS; modelRot3[1] = modelMat[1] * invS; modelRot3[2] = modelMat[2] * invS;
            modelRot3[3] = modelMat[4] * invS; modelRot3[4] = modelMat[5] * invS; modelRot3[5] = modelMat[6] * invS;
            modelRot3[6] = modelMat[8] * invS; modelRot3[7] = modelMat[9] * invS; modelRot3[8] = modelMat[10] * invS;

            Matrix.multiplyMM(tmpMat, 0, viewMat, 0, modelMat, 0);
            Matrix.multiplyMM(mvpMat, 0, projMat, 0, tmpMat, 0);
        }

        // 6. Render 3D Character (Body -> Face -> Hair): cel pass + crisp warm plum outline!
        if (alpha > 0.01f) {
            boolean translucent = alpha < 0.99f;
            if (translucent) {
                GLES20.glEnable(GLES20.GL_BLEND);
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            } else {
                GLES20.glDisable(GLES20.GL_BLEND);
            }
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glDepthFunc(GLES20.GL_LEQUAL);
            GLES20.glDepthMask(true);

            // Perch 3.15: keep hands/forearms/sleeves in front of torso, hair & puffy cardigan for ALL
            // interactive front/three-quarter views (only relax while the back is directly turned).
            float absYaw = Math.abs(yaw % 6.2831853f);
            if (absYaw > 3.1415927f) absYaw = 6.2831853f - absYaw;
            boolean handsOnTop = stripBustMode || kbdPeekMode || absYaw < 2.45f;

            // Solid shaded passes — force opaque alpha=1.0 & depth write so hands NEVER flash black/transparent!
            GLES20.glColorMask(true, true, true, true);
            GLES20.glUseProgram(progChar);
            GLES20.glUniformMatrix4fv(cMvp, 1, false, mvpMat, 0);
            GLES20.glUniformMatrix3fv(cModelRot, 1, false, modelRot3, 0);
            GLES20.glUniform1f(cAlpha, kbdPeekMode ? 1.0f : alpha);
            GLES20.glUniform1f(cNight, nightMix);
            GLES20.glUniform3f(cLight, lightDir[0], lightDir[1], lightDir[2]);
            GLES20.glUniform1f(cArmLift, handsOnTop ? 0.0020f : 0f);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glUniform1i(cTex, 0);

            boolean scissorWall = kbdPeekMode && kbdLipOverlapPx > 0;
            if (scissorWall) {
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
                GLES20.glScissor(0, kbdLipOverlapPx, viewW, Math.max(1, viewH - kbdLipOverlapPx));
            }
            drawCharGroup(0, rig.bodyMesh, rig.bodyBonesBuf, texAtlas);
            GLES20.glUniform1f(cArmLift, 0f);
            drawCharGroup(1, rig.faceMesh, rig.faceBonesBuf, texAtlas);
            drawCharGroup(2, rig.hairMesh, rig.hairBonesBuf, texHair);

            // Body & face inverted-hull outlines BEFORE optional hands-on-top depth clear so outlines NEVER paint over hands!
            GLES20.glUseProgram(progOutline);
            GLES20.glUniformMatrix4fv(oMvp, 1, false, mvpMat, 0);
            GLES20.glUniform3f(oColor, 0.337f, 0.231f, 0.322f); // #563B52 warm plum
            GLES20.glUniform1f(oAlpha, kbdPeekMode ? 0.92f : (alpha * 0.92f));
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texAtlas);
            GLES20.glUniform1i(oTex, 0);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
            GLES20.glCullFace(GLES20.GL_FRONT);
            GLES20.glDepthMask(false);
            GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL);
            GLES20.glPolygonOffset(2.0f, 2.0f);

            boolean liteMode = stripBustMode || kbdPeekMode;
            drawOutlineGroup(0, rig.bodyMesh, rig.bodyBonesBuf, liteMode ? 0.0018f : 0.0022f);
            drawOutlineGroup(1, rig.faceMesh, rig.faceBonesBuf, liteMode ? 0.0013f : 0.0017f);
            GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL);
            GLES20.glDepthMask(true);
            GLES20.glCullFace(GLES20.GL_BACK);
            if (scissorWall) {
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            }

            // Highest Z-index hands: clear depth before drawing hands in every front/strip/keyboard view
            // so hands/fingers ALWAYS render crisply in front of shirt, waist, belly, face & hair without clipping!
            if (handsOnTop) {
                GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT);
            }

            // Solid shaded hands pass with backface culling ON in ALL modes so hollow wrist cuffs never show dark!
            GLES20.glUseProgram(progChar);
            GLES20.glUniformMatrix4fv(cMvp, 1, false, mvpMat, 0);
            GLES20.glUniformMatrix3fv(cModelRot, 1, false, modelRot3, 0);
            GLES20.glUniform1f(cAlpha, kbdPeekMode ? 1.0f : alpha);
            GLES20.glUniform1f(cNight, nightMix);
            GLES20.glUniform3f(cLight, lightDir[0], lightDir[1], lightDir[2]);
            GLES20.glUniform1f(cArmLift, 0f);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glUniform1i(cTex, 0);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
            GLES20.glCullFace(GLES20.GL_BACK);
            drawCharGroup(3, rig.lHandMesh, rig.lHandBonesBuf, texAtlas);
            drawCharGroup(4, rig.rHandMesh, rig.rHandBonesBuf, texAtlas);
            GLES20.glDisable(GLES20.GL_CULL_FACE);

            // Hand outlines ONLY when depth buffer wasn't cleared (otherwise the open wrist cuff outline paints a dark patch over the forearm!).
            if (!kbdPeekMode && !handsOnTop) {
                GLES20.glUseProgram(progOutline);
                GLES20.glUniformMatrix4fv(oMvp, 1, false, mvpMat, 0);
                GLES20.glUniform3f(oColor, 0.337f, 0.231f, 0.322f);
                GLES20.glUniform1f(oAlpha, alpha * 0.92f);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texAtlas);
                GLES20.glUniform1i(oTex, 0);
                GLES20.glEnable(GLES20.GL_CULL_FACE);
                GLES20.glCullFace(GLES20.GL_FRONT);
                GLES20.glDepthMask(false);
                GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL);
                GLES20.glPolygonOffset(2.0f, 2.0f);
                drawOutlineGroup(3, rig.lHandMesh, rig.lHandBonesBuf, liteMode ? 0.0011f : 0.0014f);
                drawOutlineGroup(4, rig.rHandMesh, rig.rHandBonesBuf, liteMode ? 0.0011f : 0.0014f);
                GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL);
                GLES20.glDepthMask(true);
                GLES20.glCullFace(GLES20.GL_BACK);
            }
            GLES20.glDisable(GLES20.GL_CULL_FACE);
        }

        if (stripBustMode || kbdPeekMode) return;

        // 7. Tap-burst sparkles + Speech bubble (exact premultiplied alpha -> ZERO dark halos!)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        if (drawBackdrop) {
            updateAndDrawParticles(dt, timeSec, cx, by, hs, true);
        }

        // 8. Speech bubble quad (lazy Canvas bitmap upload, clamped safely below y >= 270 px!)
        String msg = pendingBubbleMsg;
        float bA = bubbleAlpha, bPop = bubblePop;
        if (msg.length() > 0 && bA > 0.01f) {
            if (!msg.equals(uploadedBubbleMsg)) {
                uploadBubbleTexture(msg);
                uploadedBubbleMsg = msg;
            }
            if (bubbleTex != 0) drawBubbleQuad(cx, by, hs, bA, bPop, timeSec);
        }
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private void drawSkyBackdrop(float timeSec, float cx, float by, float hs, float alpha) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glUseProgram(progSky);
        setColorUniform(sTop, envTop);
        setColorUniform(sMid, envMid);
        setColorUniform(sBot, envBot);
        GLES20.glUniform1f(sTime, timeSec);
        GLES20.glUniform1f(sAspect, (float) viewW / (float) viewH);
        GLES20.glUniform1f(sNight, nightMix);
        GLES20.glUniform1f(sDim, envDim);
        GLES20.glUniform1f(sTopScrim, topScrim);
        GLES20.glUniform1f(sWaveMode, waveMode);
        float shRx = 0.21f * (hs / 0.62f);
        float shAlpha = clamp(alpha * 0.28f * (1f - Math.max(0f, 0.85f - by) * 1.4f), 0f, 0.30f);
        GLES20.glUniform4f(sShadow, cx, by - 0.008f, shRx, shAlpha);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, skyVbo);
        GLES20.glEnableVertexAttribArray(sQuadPos);
        GLES20.glVertexAttribPointer(sQuadPos, 2, GLES20.GL_FLOAT, false, 8, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
        GLES20.glDisableVertexAttribArray(sQuadPos);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
    }

    private void drawCharGroup(int gi, PerchGlRig.MeshData m, FloatBuffer bones, int texId) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId);
        bones.position(0);
        GLES20.glUniform4fv(cBones, PerchGlShaders.MAX_BONES * 3, bones);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, posVbo[gi]);
        GLES20.glEnableVertexAttribArray(cPos);
        GLES20.glVertexAttribPointer(cPos, 3, GLES20.GL_FLOAT, false, 12, 0);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, attrVbo[gi]);
        GLES20.glEnableVertexAttribArray(cNorm);
        GLES20.glVertexAttribPointer(cNorm, 3, GLES20.GL_FLOAT, false, 40, 0);
        GLES20.glEnableVertexAttribArray(cUv);
        GLES20.glVertexAttribPointer(cUv, 2, GLES20.GL_FLOAT, false, 40, 24);
        GLES20.glEnableVertexAttribArray(cJnt);
        GLES20.glVertexAttribPointer(cJnt, 4, GLES20.GL_UNSIGNED_BYTE, false, 40, 32);
        GLES20.glEnableVertexAttribArray(cWgt);
        GLES20.glVertexAttribPointer(cWgt, 4, GLES20.GL_UNSIGNED_BYTE, true, 40, 36);

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo[gi]);
        for (int i = 0; i < m.submeshes.length; i++) {
            PerchGlRig.Submesh s = m.submeshes[i];
            if (s.doubleSided) {
                GLES20.glDisable(GLES20.GL_CULL_FACE);
            } else {
                GLES20.glEnable(GLES20.GL_CULL_FACE);
                GLES20.glCullFace(GLES20.GL_BACK);
            }
            GLES20.glUniform1f(cMatKind, s.matKind);
            GLES20.glUniform3f(cShade, s.shadeR, s.shadeG, s.shadeB);
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, s.indexCount, GLES20.GL_UNSIGNED_SHORT, s.indexOffset * 2);
        }
        GLES20.glDisableVertexAttribArray(cPos);
        GLES20.glDisableVertexAttribArray(cNorm);
        GLES20.glDisableVertexAttribArray(cUv);
        GLES20.glDisableVertexAttribArray(cJnt);
        GLES20.glDisableVertexAttribArray(cWgt);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    private void drawOutlineGroup(int gi, PerchGlRig.MeshData m, FloatBuffer bones, float width) {
        bones.position(0);
        GLES20.glUniform4fv(oBones, PerchGlShaders.MAX_BONES * 3, bones);
        GLES20.glUniform1f(oWidth, width);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, posVbo[gi]);
        GLES20.glEnableVertexAttribArray(oPos);
        GLES20.glVertexAttribPointer(oPos, 3, GLES20.GL_FLOAT, false, 12, 0);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, attrVbo[gi]);
        GLES20.glEnableVertexAttribArray(oONorm);
        GLES20.glVertexAttribPointer(oONorm, 3, GLES20.GL_FLOAT, false, 40, 12);
        GLES20.glEnableVertexAttribArray(oUv);
        GLES20.glVertexAttribPointer(oUv, 2, GLES20.GL_FLOAT, false, 40, 24);
        GLES20.glEnableVertexAttribArray(oJnt);
        GLES20.glVertexAttribPointer(oJnt, 4, GLES20.GL_UNSIGNED_BYTE, false, 40, 32);
        GLES20.glEnableVertexAttribArray(oWgt);
        GLES20.glVertexAttribPointer(oWgt, 4, GLES20.GL_UNSIGNED_BYTE, true, 40, 36);

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo[gi]);
        for (int i = 0; i < m.submeshes.length; i++) {
            PerchGlRig.Submesh s = m.submeshes[i];
            if (!s.hasOutline) continue;
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, s.indexCount, GLES20.GL_UNSIGNED_SHORT, s.indexOffset * 2);
        }
        GLES20.glDisableVertexAttribArray(oPos);
        GLES20.glDisableVertexAttribArray(oONorm);
        GLES20.glDisableVertexAttribArray(oUv);
        GLES20.glDisableVertexAttribArray(oJnt);
        GLES20.glDisableVertexAttribArray(oWgt);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    // ---------- Sparkle Particles (Ambient + Charging Orbit + Tap Burst) ----------
    private void initAmbientParticles() {
        for (int i = 0; i < CHARGING_START; i++) {
            pX[i] = rand();
            pY[i] = 0.05f + rand() * 0.87f; // stay cleanly inside sky/hills
            pVx[i] = (rand() - 0.5f) * 0.010f;
            pVy[i] = -0.006f - rand() * 0.010f;
            pSize[i] = 0.009f + rand() * 0.009f; // dainty refined pastel sparkles!
            pMaxLife[i] = 1f;
            pLife[i] = rand() * 6.28f; // twinkle phase
            setSparkleColor(i, i % 3);
        }
        for (int i = CHARGING_START; i < MAX_PARTICLES; i++) pLife[i] = 0f;
    }

    private void setSparkleColor(int i, int kind) {
        if (kind == 0) { pColR[i] = 0.99f; pColG[i] = 0.85f; pColB[i] = 0.42f; } // warm gold
        else if (kind == 1) { pColR[i] = 0.78f; pColG[i] = 0.64f; pColB[i] = 0.96f; } // lavender
        else { pColR[i] = 1.00f; pColG[i] = 0.75f; pColB[i] = 0.84f; } // soft blush
    }

    private void spawnTapBurst() {
        float cx = tfCx, cy = tfBottomY - tfHeightScale * 0.52f;
        for (int i = BURST_START; i < MAX_PARTICLES; i++) {
            float ang = (float) ((i - BURST_START) * (Math.PI * 2.0 / BURST_COUNT)) + (rand() - 0.5f) * 0.25f;
            float spd = 0.16f + rand() * 0.26f;
            pX[i] = cx + (float) Math.cos(ang) * 0.04f;
            pY[i] = cy + (float) Math.sin(ang) * 0.04f;
            pVx[i] = (float) Math.cos(ang) * spd;
            pVy[i] = (float) Math.sin(ang) * spd * 0.55f - 0.08f;
            pLife[i] = 0.55f + rand() * 0.45f;
            pMaxLife[i] = pLife[i];
            pSize[i] = 0.015f + rand() * 0.012f;
            setSparkleColor(i, i % 3);
        }
    }

    private void updateAndDrawParticles(float dt, float timeSec, float cx, float by, float hs, boolean foregroundBurstOnly) {
        float aspect = (float) viewW / (float) viewH;
        int outIdx = 0;

        if (!foregroundBurstOnly) {
            // Subtle twinkling sky sparkles BEHIND character (soft pastel, clear of top bar!)
            for (int i = 0; i < CHARGING_START; i++) {
                pX[i] += pVx[i] * dt;
                pY[i] += pVy[i] * dt;
                if (pY[i] < 0.03f) { pY[i] = 0.94f; pX[i] = rand(); }
                if (pX[i] < -0.04f) pX[i] = 1.04f;
                if (pX[i] > 1.04f) pX[i] = -0.04f;
                float tw = 0.30f + 0.70f * (float) Math.abs(Math.sin(timeSec * (1.2f + (i % 5) * 0.25f) + pLife[i]));
                outIdx = emitQuad(pVerts, outIdx, pX[i], pY[i], pSize[i] * (0.78f + tw * 0.35f), aspect,
                    pColR[i], pColG[i], pColB[i], tw * (envNight ? 0.85f : 0.55f));
            }

            // Orbiting charging sparkles around her sneakers
            if (envCharging) {
                float rx = 0.22f * (hs / 0.62f), ry = 0.030f * (hs / 0.62f);
                for (int k = 0; k < CHARGING_COUNT; k++) {
                    float a = timeSec * 1.9f + (float) (k * (Math.PI * 2.0 / CHARGING_COUNT));
                    float sx = cx + (float) Math.cos(a) * rx;
                    float sy = (by - 0.015f) + (float) Math.sin(a) * ry - 0.012f * (float) Math.sin(a * 2f + timeSec);
                    float sz = 0.012f + 0.006f * (float) Math.sin(a);
                    float al = 0.40f + 0.45f * (0.5f + 0.5f * (float) Math.sin(a));
                    outIdx = emitQuad(pVerts, outIdx, sx, sy, sz, aspect,
                        k % 2 == 0 ? 1f : 0.80f, k % 2 == 0 ? 0.86f : 0.68f, k % 2 == 0 ? 0.42f : 0.96f, al);
                }
            }
        } else {
            // Tap burst sparkles in front of character
            for (int i = BURST_START; i < MAX_PARTICLES; i++) {
                if (pLife[i] <= 0f) continue;
                pLife[i] -= dt;
                if (pLife[i] <= 0f) continue;
                pX[i] += pVx[i] * dt;
                pY[i] += pVy[i] * dt;
                pVx[i] *= (float) Math.exp(-2.8f * dt);
                pVy[i] = pVy[i] * (float) Math.exp(-2.2f * dt) + 0.14f * dt;
                float frac = pLife[i] / pMaxLife[i];
                outIdx = emitQuad(pVerts, outIdx, pX[i], pY[i], pSize[i] * (0.5f + frac * 0.7f), aspect,
                    pColR[i], pColG[i], pColB[i], frac * 0.90f);
            }
        }

        int vertCount = outIdx / 8;
        if (vertCount == 0) return;

        GLES20.glUseProgram(progQuad);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texSparkle);
        GLES20.glUniform1i(qTex, 0);

        pBuf.position(0);
        pBuf.put(pVerts, 0, outIdx).position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, outIdx * 4, pBuf, GLES20.GL_STREAM_DRAW);
        GLES20.glEnableVertexAttribArray(qPos);
        GLES20.glVertexAttribPointer(qPos, 2, GLES20.GL_FLOAT, false, 32, 0);
        GLES20.glEnableVertexAttribArray(qUv);
        GLES20.glVertexAttribPointer(qUv, 2, GLES20.GL_FLOAT, false, 32, 8);
        GLES20.glEnableVertexAttribArray(qCol);
        GLES20.glVertexAttribPointer(qCol, 4, GLES20.GL_FLOAT, false, 32, 16);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertCount);
        GLES20.glDisableVertexAttribArray(qPos);
        GLES20.glDisableVertexAttribArray(qUv);
        GLES20.glDisableVertexAttribArray(qCol);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
    }

    private int emitQuad(float[] dst, int o, float cxNorm, float cyNorm, float sizeYNorm,
                         float aspect, float r, float g, float b, float a) {
        float hx = sizeYNorm / aspect;
        float hy = sizeYNorm;
        float x0 = cxNorm * 2f - 1f - hx, x1 = cxNorm * 2f - 1f + hx;
        float y0 = 1f - (cyNorm + hy) * 2f, y1 = 1f - (cyNorm - hy) * 2f;
        // Tri 1
        o = putV(dst, o, x0, y0, 0f, 1f, r, g, b, a);
        o = putV(dst, o, x1, y0, 1f, 1f, r, g, b, a);
        o = putV(dst, o, x1, y1, 1f, 0f, r, g, b, a);
        // Tri 2
        o = putV(dst, o, x0, y0, 0f, 1f, r, g, b, a);
        o = putV(dst, o, x1, y1, 1f, 0f, r, g, b, a);
        o = putV(dst, o, x0, y1, 0f, 0f, r, g, b, a);
        return o;
    }

    private static int putV(float[] d, int o, float x, float y, float u, float v, float r, float g, float b, float a) {
        d[o] = x; d[o + 1] = y; d[o + 2] = u; d[o + 3] = v;
        d[o + 4] = r; d[o + 5] = g; d[o + 6] = b; d[o + 7] = a;
        return o + 8;
    }

    // ---------- Crisp Illustrated Speech Bubble (safe below y >= 270 px!) ----------
    private void uploadBubbleTexture(String msg) {
        int bw = 560;
        bubbleTextPaint.setColor(0xFF4A3550);
        bubbleTextPaint.setTextSize(30f);
        bubbleTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        int maxTextW = bw - 88;
        StaticLayout layout = StaticLayout.Builder.obtain(msg, 0, msg.length(), bubbleTextPaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.15f)
            .setIncludePad(false)
            .build();
        int contentH = layout.getHeight();
        int padTop = 32, padBot = 62; // extra room for curved pointer tail!
        int bh = Math.min(280, Math.max(124, contentH + padTop + padBot));

        if (bubbleBmp == null || bubbleBmp.getWidth() != bw || bubbleBmp.getHeight() != bh) {
            if (bubbleBmp != null) bubbleBmp.recycle();
            bubbleBmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            bubbleCanvas = new Canvas(bubbleBmp);
        }
        bubbleW = bw; bubbleH = bh;
        bubbleBmp.eraseColor(Color.TRANSPARENT);
        Canvas c = bubbleCanvas;

        float boxL = 22f, boxT = 18f, boxR = bw - 22f, boxB = bh - 44f, rad = 32f;
        // Soft lavender drop shadow (alpha=0x2E; reset to 0xFF immediately below before fill shader!)
        bubblePaint.setStyle(Paint.Style.FILL);
        bubblePaint.setShader(null);
        bubblePaint.setColor(0x286A4C82);
        bubbleRect.set(boxL + 2f, boxT + 6f, boxR + 2f, boxB + 6f);
        c.drawRoundRect(bubbleRect, rad, rad, bubblePaint);

        // Unified rounded bubble + curved pointer tail path aimed toward her head
        bubbleRect.set(boxL, boxT, boxR, boxB);
        bubblePath.reset();
        bubblePath.addRoundRect(bubbleRect, rad, rad, Path.Direction.CW);
        Path tail = new Path();
        float tx = bw * 0.50f;
        tail.moveTo(tx - 18f, boxB - 3f);
        tail.quadTo(tx - 8f, boxB + 26f, tx + 2f, boxB + 32f);
        tail.quadTo(tx + 8f, boxB + 14f, tx + 22f, boxB - 3f);
        tail.close();

        // Warm cream gradient fill (CRITICAL: reset paint alpha to 255 after shadow alpha 0x2E!)
        bubblePaint.setColor(0xFFFFFFFF);
        LinearGradient fill = new LinearGradient(0f, boxT, 0f, boxB, 0xFFFFFBF0, 0xFFFFF3DC, Shader.TileMode.CLAMP);
        bubblePaint.setShader(fill);
        bubblePaint.setStyle(Paint.Style.FILL);
        c.drawPath(bubblePath, bubblePaint);
        c.drawPath(tail, bubblePaint);
        bubblePaint.setShader(null);

        // Crisp lavender ink border (#B59ACE)
        bubblePaint.setStyle(Paint.Style.STROKE);
        bubblePaint.setStrokeWidth(4.5f);
        bubblePaint.setStrokeJoin(Paint.Join.ROUND);
        bubblePaint.setStrokeCap(Paint.Cap.ROUND);
        bubblePaint.setColor(0xFFB59ACE);
        c.drawRoundRect(bubbleRect, rad, rad, bubblePaint);
        // Clean fill patch erasing interior seam between pill and pointer tail
        bubblePaint.setStyle(Paint.Style.FILL);
        bubblePaint.setColor(0xFFFFF3DC);
        c.drawRect(tx - 16f, boxB - 6f, tx + 20f, boxB + 3f, bubblePaint);
        bubblePaint.setStyle(Paint.Style.STROKE);
        bubblePaint.setColor(0xFFB59ACE);
        Path tailEdge = new Path();
        tailEdge.moveTo(tx - 18f, boxB);
        tailEdge.quadTo(tx - 8f, boxB + 26f, tx + 2f, boxB + 32f);
        tailEdge.quadTo(tx + 8f, boxB + 14f, tx + 22f, boxB);
        c.drawPath(tailEdge, bubblePaint);

        // Golden 4-point corner sparkle accent
        drawStar4(c, boxR - 22f, boxT + 6f, 12f, 0xFFF3C65F);

        c.save();
        float textY = boxT + (boxB - boxT - contentH) * 0.5f;
        c.translate(44f, textY);
        layout.draw(c);
        c.restore();

        if (bubbleTex == 0) {
            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            bubbleTex = ids[0];
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bubbleTex);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bubbleBmp, 0);
    }

    private static void drawStar4(Canvas c, float x, float y, float r, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        Path s = new Path();
        s.moveTo(x, y - r);
        s.quadTo(x + r * 0.16f, y - r * 0.16f, x + r, y);
        s.quadTo(x + r * 0.16f, y + r * 0.16f, x, y + r);
        s.quadTo(x - r * 0.16f, y + r * 0.16f, x - r, y);
        s.quadTo(x - r * 0.16f, y - r * 0.16f, x, y - r);
        s.close();
        c.drawPath(s, p);
    }

    private void drawBubbleQuad(float cxNorm, float byNorm, float hs, float alpha, float pop, float timeSec) {
        // Safe clearance: HomeWall (viewH=1560) below HUD clock (y=332); LockScreen (overscanned 1360) below Interactive Preview header (y=148)
        float minTopPx = viewH >= 1450 ? minBubbleTopPx : 152f;
        float minTopNorm = minTopPx / (float) viewH;

        float targetW = Math.min(viewW * 0.84f, bubbleW * (viewW / 720f)) * pop;
        float targetH = targetW * ((float) bubbleH / (float) bubbleW);
        float wNorm = targetW / (float) viewW;
        float hNorm = targetH / (float) viewH;

        float headTopNorm = byNorm - hs;
        float floatBob = (float) Math.sin(timeSec * 2.1f) * 0.004f;
        float botNorm = headTopNorm - 0.012f + floatBob;
        float topNorm = botNorm - hNorm;
        if (topNorm < minTopNorm) {
            topNorm = minTopNorm;
            botNorm = topNorm + hNorm;
        }
        float leftNorm = clamp(cxNorm - wNorm * 0.5f, 0.03f, 0.97f - wNorm);
        float rightNorm = leftNorm + wNorm;

        float x0 = leftNorm * 2f - 1f, x1 = rightNorm * 2f - 1f;
        float y0 = 1f - botNorm * 2f, y1 = 1f - topNorm * 2f;

        int o = 0;
        o = putV(bVerts, o, x0, y0, 0f, 1f, 1f, 1f, 1f, alpha);
        o = putV(bVerts, o, x1, y0, 1f, 1f, 1f, 1f, 1f, alpha);
        o = putV(bVerts, o, x1, y1, 1f, 0f, 1f, 1f, 1f, alpha);
        o = putV(bVerts, o, x0, y0, 0f, 1f, 1f, 1f, 1f, alpha);
        o = putV(bVerts, o, x1, y1, 1f, 0f, 1f, 1f, 1f, alpha);
        o = putV(bVerts, o, x0, y1, 0f, 0f, 1f, 1f, 1f, alpha);

        GLES20.glUseProgram(progQuad);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bubbleTex);
        GLES20.glUniform1i(qTex, 0);

        bBuf.position(0);
        bBuf.put(bVerts, 0, o).position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, o * 4, bBuf, GLES20.GL_STREAM_DRAW);
        GLES20.glEnableVertexAttribArray(qPos);
        GLES20.glVertexAttribPointer(qPos, 2, GLES20.GL_FLOAT, false, 32, 0);
        GLES20.glEnableVertexAttribArray(qUv);
        GLES20.glVertexAttribPointer(qUv, 2, GLES20.GL_FLOAT, false, 32, 8);
        GLES20.glEnableVertexAttribArray(qCol);
        GLES20.glVertexAttribPointer(qCol, 4, GLES20.GL_FLOAT, false, 32, 16);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
        GLES20.glDisableVertexAttribArray(qPos);
        GLES20.glDisableVertexAttribArray(qUv);
        GLES20.glDisableVertexAttribArray(qCol);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
    }

    // ---------- GL Upload Helpers ----------
    private void uploadMesh(int gi, PerchGlRig.MeshData m, ByteBuffer posSource, int posUsage) {
        int[] bufs = new int[3];
        GLES20.glGenBuffers(3, bufs, 0);
        posVbo[gi] = bufs[0];
        attrVbo[gi] = bufs[1];
        ibo[gi] = bufs[2];

        // Use duplicate() on shared template buffers so concurrent GL threads never race on position().
        ByteBuffer pRead = (posSource == m.posBuf) ? posSource.duplicate() : posSource;
        pRead.position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, posVbo[gi]);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, pRead.capacity(), pRead, posUsage);

        ByteBuffer aRead = m.attrBuf.duplicate();
        aRead.position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, attrVbo[gi]);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, aRead.capacity(), aRead, GLES20.GL_STATIC_DRAW);

        java.nio.ShortBuffer iRead = m.idxBuf.duplicate();
        iRead.position(0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo[gi]);
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, iRead.capacity() * 2, iRead, GLES20.GL_STATIC_DRAW);

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    private int loadAssetTexture(String assetPath, boolean repeatU) throws IOException {
        Bitmap bmp = PerchAssetCache.getTexture(ctx, assetPath);
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S,
            repeatU ? GLES20.GL_REPEAT : GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        // Never recycle bmp: owned & reused by PerchAssetCache!
        return ids[0];
    }

    private int createSparkleTexture() {
        int sz = 64;
        Bitmap b = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float half = sz * 0.5f;
        Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
        halo.setShader(new android.graphics.RadialGradient(half, half, half,
            0x78FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(half, half, half, halo);
        drawStar4(c, half, half, half * 0.80f, 0xFFFFFFFF);
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
        b.recycle();
        return ids[0];
    }

    private void lookupLocations() {
        cPos = GLES20.glGetAttribLocation(progChar, "aPos");
        cNorm = GLES20.glGetAttribLocation(progChar, "aNormal");
        cUv = GLES20.glGetAttribLocation(progChar, "aUv");
        cJnt = GLES20.glGetAttribLocation(progChar, "aJoints");
        cWgt = GLES20.glGetAttribLocation(progChar, "aWeights");
        cBones = GLES20.glGetUniformLocation(progChar, "uBones");
        cMvp = GLES20.glGetUniformLocation(progChar, "uMvp");
        cModelRot = GLES20.glGetUniformLocation(progChar, "uModelRot");
        cTex = GLES20.glGetUniformLocation(progChar, "uTex");
        cShade = GLES20.glGetUniformLocation(progChar, "uShadeColor");
        cMatKind = GLES20.glGetUniformLocation(progChar, "uMatKind");
        cAlpha = GLES20.glGetUniformLocation(progChar, "uAlpha");
        cNight = GLES20.glGetUniformLocation(progChar, "uNightMix");
        cLight = GLES20.glGetUniformLocation(progChar, "uLightDir");
        cArmLift = GLES20.glGetUniformLocation(progChar, "uArmLift");

        oPos = GLES20.glGetAttribLocation(progOutline, "aPos");
        oONorm = GLES20.glGetAttribLocation(progOutline, "aOutlineNormal");
        oUv = GLES20.glGetAttribLocation(progOutline, "aUv");
        oJnt = GLES20.glGetAttribLocation(progOutline, "aJoints");
        oWgt = GLES20.glGetAttribLocation(progOutline, "aWeights");
        oBones = GLES20.glGetUniformLocation(progOutline, "uBones");
        oMvp = GLES20.glGetUniformLocation(progOutline, "uMvp");
        oWidth = GLES20.glGetUniformLocation(progOutline, "uOutlineWidth");
        oColor = GLES20.glGetUniformLocation(progOutline, "uOutlineColor");
        oAlpha = GLES20.glGetUniformLocation(progOutline, "uAlpha");
        oTex = GLES20.glGetUniformLocation(progOutline, "uTex");

        if (progSky != 0) {
            sQuadPos = GLES20.glGetAttribLocation(progSky, "aQuadPos");
            sTop = GLES20.glGetUniformLocation(progSky, "uTopColor");
            sMid = GLES20.glGetUniformLocation(progSky, "uMidColor");
            sBot = GLES20.glGetUniformLocation(progSky, "uBotColor");
            sTime = GLES20.glGetUniformLocation(progSky, "uTime");
            sAspect = GLES20.glGetUniformLocation(progSky, "uAspect");
            sNight = GLES20.glGetUniformLocation(progSky, "uNight");
            sDim = GLES20.glGetUniformLocation(progSky, "uDim");
            sTopScrim = GLES20.glGetUniformLocation(progSky, "uTopScrim");
            sWaveMode = GLES20.glGetUniformLocation(progSky, "uWaveMode");
            sShadow = GLES20.glGetUniformLocation(progSky, "uShadow");
        }
        if (progQuad != 0) {
            qPos = GLES20.glGetAttribLocation(progQuad, "aPos");
            qUv = GLES20.glGetAttribLocation(progQuad, "aUv");
            qCol = GLES20.glGetAttribLocation(progQuad, "aColor");
            qTex = GLES20.glGetUniformLocation(progQuad, "uTex");
        }
    }

    private static void setColorUniform(int loc, int argb) {
        GLES20.glUniform3f(loc,
            ((argb >> 16) & 0xFF) / 255f,
            ((argb >> 8) & 0xFF) / 255f,
            (argb & 0xFF) / 255f);
    }

    private float rand() {
        rng = rng * 1664525 + 1013904223;
        return ((rng >>> 8) & 0xFFFF) / 65536f;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private float projectNormX(float wx, float wy, float wz, float fallback) {
        float cx = mvpMat[0] * wx + mvpMat[4] * wy + mvpMat[8] * wz + mvpMat[12];
        float cw = mvpMat[3] * wx + mvpMat[7] * wy + mvpMat[11] * wz + mvpMat[15];
        if (Math.abs(cw) < 1e-4f) return fallback;
        return clamp((cx / cw) * 0.5f + 0.5f, 0.05f, 0.95f);
    }
}
