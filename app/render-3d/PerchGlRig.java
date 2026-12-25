package local.c2.perch;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Perch 3.4 — Pure-Java, zero-GC-per-frame 56-bone skeletal rig with ALL 30 individual
 * finger phalanges (split into strict GLES 2.0-safe 24-bone CORE + 16-bone L_HAND +
 * 16-bone R_HAND palettes), exact unit-quaternion pose support (OWNverse Double_Peace
 * parity!), 5-vowel lip-sync (aa/ih/ou/ee/oh), sparse Face morph blender, and 12-strand
 * hair/hem spring-damper physics. Zero android.* dependencies for offline JVM testing.
 */
final class PerchGlRig {
    // Core Body bone indices (24 bones = 72 vec4 mat3x4 uniforms, matches export-p3d.mjs P3D2)
    static final int B_HIPS = 0, B_SPINE = 1, B_CHEST = 2, B_UPPER_CHEST = 3, B_NECK = 4, B_HEAD = 5;
    static final int B_L_SHOULDER = 6, B_L_UPPER_ARM = 7, B_L_LOWER_ARM = 8, B_L_HAND = 9;
    static final int B_R_SHOULDER = 10, B_R_UPPER_ARM = 11, B_R_LOWER_ARM = 12, B_R_HAND = 13;
    static final int B_L_UPPER_LEG = 14, B_L_LOWER_LEG = 15, B_L_FOOT = 16, B_L_TOE = 17;
    static final int B_R_UPPER_LEG = 18, B_R_LOWER_LEG = 19, B_R_FOOT = 20, B_R_TOE = 21;
    static final int B_L_HEM = 22, B_R_HEM = 23;

    // Face morph indices (order matches export-p3d.mjs MORPH_SPECS — 13 total, 5 vowels!)
    static final int M_BLINK = 0, M_BLINK_L = 1, M_BLINK_R = 2, M_HAPPY = 3, M_RELAXED = 4;
    static final int M_ANGRY = 5, M_SAD = 6, M_SURPRISED = 7, M_OH = 8, M_AA = 9, M_EE = 10;
    static final int M_IH = 11, M_OU = 12;

    static final class Submesh {
        int indexOffset;
        int indexCount;
        int matKind;       // 0=skin, 1=cloth, 2=hair, 3=eye/mouth/brow
        boolean hasOutline;
        boolean doubleSided;
        float shadeR, shadeG, shadeB;
        float outlineWidth;
    }

    static final class MeshData {
        int texUnit;       // 0=atlas.png, 1=hair.png
        int vertCount;
        int indexCount;
        float[] basePos;   // vertCount * 3
        ByteBuffer posBuf; // vertCount * 12 bytes (direct)
        ByteBuffer attrBuf;// vertCount * 40 bytes (direct: nrm3, oNrm3, uv2, j4u8, w4u8)
        ShortBuffer idxBuf;// indexCount * 2 bytes (direct)
        Submesh[] submeshes;
    }

    static final class MorphData {
        String name;
        int count;
        short[] vIdx;
        short[] dx, dy, dz;
    }

    String attribution;
    float minY, maxY;

    // Skeleton hierarchies (normalized world-aligned rest space: identity rest rotation)
    int bodyBoneCount, lHandBoneCount, rHandBoneCount, faceBoneCount, hairBoneCount;
    short[] bodyParent, lHandParent, rHandParent, faceParent, hairParent;
    float[] bodyRestPos, lHandRestPos, rHandRestPos, faceRestPos, hairRestPos;
    float[] hairStiff, hairDrag, hairTail;
    byte[] hairIsTip, hairStrand;

    MeshData bodyMesh, lHandMesh, rHandMesh, faceMesh, hairMesh;
    float morphScale;
    MorphData[] morphs;
    private final Map<String, Integer> morphMap = new HashMap<String, Integer>();

    // Per-frame direct bone palette buffers (mat3x4 = 12 floats per bone)
    FloatBuffer bodyBonesBuf, lHandBonesBuf, rHandBonesBuf, faceBonesBuf, hairBonesBuf;
    boolean facePosDirty = true;

    // Pre-allocated scratch arrays for zero-GC animation math
    private final float[] curRot;     // bodyBoneCount * 3 (Euler XYZ radians, used for procedural poses)
    private final float[] tgtRot;     // bodyBoneCount * 3
    private final float[] frameRot;   // bodyBoneCount * 3 (bone-local additive Euler delta)
    private final float[] preRot;     // bodyBoneCount * 3 (parent-space additive Euler delta, applied before base pose!)
    private final float[] tgtBodyQ;   // bodyBoneCount * 4 (direct unit-quaternion poses like Double Peace!)
    private final float[] curBodyQ;   // bodyBoneCount * 4 (blended local body quaternions!)
    private boolean useQuatBodyPose = false;

    private final float[] bodyQuat;   // bodyBoneCount * 4 (world x,y,z,w)
    private final float[] bodyWorld;  // bodyBoneCount * 3 (world pivot x,y,z)
    private final float[] bodyTmpQ = new float[4];
    private final float[] bodyPreQ = new float[4];

    // All 30 individual finger phalanges (16 bones per hand: 0=Hand root, 1..15=Thumb/Index/Middle/Ring/Little)
    private final float[] lHandCurQ, lHandTgtQ, lHandWorldQ, lHandWorldPos;
    private final float[] rHandCurQ, rHandTgtQ, rHandWorldQ, rHandWorldPos;
    private final float[] handTmpQ = new float[4];

    private final float[] faceQuat, faceWorld;
    private final float[] faceTmpQ = new float[4];

    private final float[] hairQuat, hairWorld;
    private final float[] hairTmpQ = new float[4];
    private final float[] hairAx, hairAz, hairVx, hairVz;
    private float hemLA, hemLV, hemRA, hemRV;

    // Expression morph weights
    private final float[] curMorph, tgtMorph, appliedMorph;
    private final float[] workFacePos;
    // Per-instance face vertex buffer (never mutates shared Template.faceMesh.posBuf!)
    final ByteBuffer facePosBuf;
    private final FloatBuffer facePosFloatView;

    /** Compact binary motion-captured animation clip (P3A1, 20 fps quantized unit quaternions). */
    static final class AnimClip {
        final String name;
        final int fps;
        final int frameCount;
        final float duration;
        final boolean hasHipsPos;
        final short[] hips;   // frameCount * 3 (scale 1000.0)
        final short[] quats;  // frameCount * 24 * 4 (scale 32767.0)

        AnimClip(String name, int fps, int frameCount, float duration, boolean hasHipsPos,
                 short[] hips, short[] quats) {
            this.name = name;
            this.fps = fps;
            this.frameCount = frameCount;
            this.duration = duration;
            this.hasHipsPos = hasHipsPos;
            this.hips = hips;
            this.quats = quats;
        }
    }

    static AnimClip loadClip(String name, InputStream rawIn) throws IOException {
        DataInputStream in = new DataInputStream(rawIn);
        byte[] magic = new byte[4];
        in.readFully(magic);
        if (magic[0] != 'P' || magic[1] != '3' || magic[2] != 'A' || magic[3] != '1') {
            throw new IOException("Expected P3A1 magic header for " + name);
        }
        int fps = readU16Int(in);
        int frameCount = readU16Int(in);
        float duration = readF32(in);
        int flags = readU16Int(in);
        boolean hasHips = (flags & 1) != 0;
        if (fps <= 0 || frameCount < 2 || duration <= 0.01f) {
            throw new IOException("Invalid P3A1 header for " + name);
        }
        short[] hips = new short[frameCount * 3];
        short[] quats = new short[frameCount * 24 * 4];
        for (int f = 0; f < frameCount; f++) {
            int ho = f * 3;
            hips[ho] = readU16(in);
            hips[ho + 1] = readU16(in);
            hips[ho + 2] = readU16(in);
            int qo = f * 96;
            for (int k = 0; k < 96; k++) {
                quats[qo + k] = readU16(in);
            }
        }
        return new AnimClip(name, fps, frameCount, duration, hasHips, hips, quats);
    }

    // Pose & living state
    private String curPose = "idle";
    private AnimClip activeClip = null;
    private float clipTime = 0f;
    private float hipsTx, hipsTy, hipsTz;
    private float targetHipsTx, targetHipsTy, targetHipsTz;
    private float prevHeadX, prevHeadY, prevHeadZ;
    private float prevHeadYaw, prevHeadRoll;
    private boolean firstUpdate = true;

    // Blink, lip-sync, energy & tap state
    private float blinkTimer = 2.6f;
    private float blinkPhase = -1f;
    private boolean blinkDouble = false;
    private float tapBounce = 0f;
    private float landSettle = 0f;
    private float impulseX = 0f, impulseY = 0f;
    private float gazeX = 0f, gazeY = 0f, gazeStrength = 0f;
    private float energyMult = 1.0f;
    private boolean lipSyncEnabled = true;
    private float speakRemaining = 0f;
    private float speakClock = 0f;
    private int speakSeed = 0;
    private float yawVelInput = 0f, pitchVelInput = 0f;
    private int rng = 0x5A3C91F;

    void setEnergy(float mult) { energyMult = clamp(mult, 0.4f, 1.6f); }
    void setLipSyncEnabled(boolean on) { lipSyncEnabled = on; if (!on) speakRemaining = 0f; }
    boolean isSpeaking() { return lipSyncEnabled && speakRemaining > 0.01f; }
    private float kbdTapL = 0f, kbdTapR = 0f;
    private float kbdLastTapTime = -10f;
    private float kbdPeekLaughAmt = 0f;
    float getHeadWorldX() { return bodyWorld[B_HEAD * 3]; }
    float getHeadWorldY() { return bodyWorld[B_HEAD * 3 + 1]; }
    float getHeadWorldZ() { return bodyWorld[B_HEAD * 3 + 2]; }
    float getLeftHandWorldX() { return bodyWorld[B_L_HAND * 3]; }
    float getLeftHandWorldY() { return bodyWorld[B_L_HAND * 3 + 1]; }
    float getLeftHandWorldZ() { return bodyWorld[B_L_HAND * 3 + 2]; }
    float getRightHandWorldX() { return bodyWorld[B_R_HAND * 3]; }
    float getRightHandWorldY() { return bodyWorld[B_R_HAND * 3 + 1]; }
    float getRightHandWorldZ() { return bodyWorld[B_R_HAND * 3 + 2]; }
    float getKbdPressL() { return kbdTapL; }
    float getKbdPressR() { return kbdTapR; }
    void triggerKbdTap(boolean left) {
        if (left) kbdTapL = 1.0f;
        else kbdTapR = 1.0f;
        kbdLastTapTime = lastUpdateTime;
        impulseX += left ? -0.18f : 0.18f;
        impulseY -= 0.16f;
    }
    private float lastUpdateTime = 0f;
    void speak(float durationSec, int seed) {
        if (!lipSyncEnabled) return;
        speakRemaining = clamp(durationSec, 0.4f, 6.0f);
        speakClock = 0f;
        speakSeed = seed;
    }

    private static short readU16(DataInputStream in) throws IOException {
        return (short) (in.readUnsignedByte() | (in.readUnsignedByte() << 8));
    }
    private static int readU16Int(DataInputStream in) throws IOException {
        return in.readUnsignedByte() | (in.readUnsignedByte() << 8);
    }
    private static int readI32(DataInputStream in) throws IOException {
        int b0 = in.readUnsignedByte(), b1 = in.readUnsignedByte();
        int b2 = in.readUnsignedByte(), b3 = in.readUnsignedByte();
        return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }
    private static float readF32(DataInputStream in) throws IOException {
        return Float.intBitsToFloat(readI32(in));
    }
    private static String readStr(DataInputStream in) throws IOException {
        int len = readU16Int(in);
        byte[] b = new byte[len];
        in.readFully(b);
        return new String(b, "UTF-8");
    }

    private static MeshData readMesh(DataInputStream in, boolean keepBasePos) throws IOException {
        MeshData m = new MeshData();
        m.texUnit = in.readUnsignedByte();
        m.vertCount = readU16Int(in);
        m.indexCount = readI32(in);
        byte[] posBytes = new byte[m.vertCount * 12];
        in.readFully(posBytes);
        m.posBuf = ByteBuffer.allocateDirect(posBytes.length).order(ByteOrder.LITTLE_ENDIAN);
        m.posBuf.put(posBytes).position(0);
        if (keepBasePos) {
            m.basePos = new float[m.vertCount * 3];
            m.posBuf.asFloatBuffer().get(m.basePos);
            m.posBuf.position(0);
        }
        byte[] attrBytes = new byte[m.vertCount * 40];
        in.readFully(attrBytes);
        m.attrBuf = ByteBuffer.allocateDirect(attrBytes.length).order(ByteOrder.LITTLE_ENDIAN);
        m.attrBuf.put(attrBytes).position(0);
        byte[] idxBytes = new byte[m.indexCount * 2];
        in.readFully(idxBytes);
        ByteBuffer ib = ByteBuffer.allocateDirect(idxBytes.length).order(ByteOrder.LITTLE_ENDIAN);
        ib.put(idxBytes).position(0);
        m.idxBuf = ib.asShortBuffer();
        int subCount = readU16Int(in);
        m.submeshes = new Submesh[subCount];
        for (int i = 0; i < subCount; i++) {
            Submesh s = new Submesh();
            s.indexOffset = readI32(in);
            s.indexCount = readI32(in);
            s.matKind = in.readUnsignedByte();
            int flags = in.readUnsignedByte();
            s.hasOutline = (flags & 1) != 0;
            s.doubleSided = (flags & 2) != 0;
            s.shadeR = readF32(in);
            s.shadeG = readF32(in);
            s.shadeB = readF32(in);
            s.outlineWidth = readF32(in);
            m.submeshes[i] = s;
        }
        return m;
    }

    /** Immutable parsed P3D2 asset template shared safely across HomeWall + StripGlView. */
    static final class Template {
        final String attribution;
        final float minY, maxY;
        final int bodyBoneCount, lHandBoneCount, rHandBoneCount, faceBoneCount, hairBoneCount;
        final short[] bodyParent, lHandParent, rHandParent, faceParent, hairParent;
        final float[] bodyRestPos, lHandRestPos, rHandRestPos, faceRestPos, hairRestPos;
        final float[] hairStiff, hairDrag, hairTail;
        final byte[] hairIsTip, hairStrand;
        final MeshData bodyMesh, lHandMesh, rHandMesh, faceMesh, hairMesh;
        final float morphScale;
        final MorphData[] morphs;

        Template(String attr, float minY, float maxY,
                 int bCnt, short[] bParent, float[] bRest,
                 int lhCnt, short[] lhParent, float[] lhRest,
                 int rhCnt, short[] rhParent, float[] rhRest,
                 int fCnt, short[] fParent, float[] fRest,
                 int hCnt, short[] hParent, float[] hRest,
                 float[] hStiff, float[] hDrag, byte[] hIsTip, byte[] hStrand, float[] hTail,
                 MeshData bodyMesh, MeshData lHandMesh, MeshData rHandMesh,
                 MeshData faceMesh, MeshData hairMesh, float morphScale, MorphData[] morphs) {
            this.attribution = attr; this.minY = minY; this.maxY = maxY;
            this.bodyBoneCount = bCnt; this.bodyParent = bParent; this.bodyRestPos = bRest;
            this.lHandBoneCount = lhCnt; this.lHandParent = lhParent; this.lHandRestPos = lhRest;
            this.rHandBoneCount = rhCnt; this.rHandParent = rhParent; this.rHandRestPos = rhRest;
            this.faceBoneCount = fCnt; this.faceParent = fParent; this.faceRestPos = fRest;
            this.hairBoneCount = hCnt; this.hairParent = hParent; this.hairRestPos = hRest;
            this.hairStiff = hStiff; this.hairDrag = hDrag; this.hairIsTip = hIsTip;
            this.hairStrand = hStrand; this.hairTail = hTail;
            this.bodyMesh = bodyMesh; this.lHandMesh = lHandMesh; this.rHandMesh = rHandMesh;
            this.faceMesh = faceMesh; this.hairMesh = hairMesh;
            this.morphScale = morphScale; this.morphs = morphs;
        }
    }

    static PerchGlRig load(InputStream rawIn) throws IOException {
        return fromTemplate(loadTemplate(rawIn));
    }

    static PerchGlRig fromTemplate(Template t) {
        return new PerchGlRig(t);
    }

    static Template loadTemplate(InputStream rawIn) throws IOException {
        DataInputStream in = new DataInputStream(rawIn);
        byte[] magic = new byte[4];
        in.readFully(magic);
        if (magic[0] != 'P' || magic[1] != '3' || magic[2] != 'D' || magic[3] != '2') {
            throw new IOException("Expected P3D2 magic header");
        }
        int ver = readU16Int(in);
        if (ver != 2) throw new IOException("Unsupported P3D version: " + ver);
        readU16Int(in);

        String attr = readStr(in);
        float minY = readF32(in);
        float maxY = readF32(in);

        int bCnt = readU16Int(in);
        short[] bParent = new short[bCnt];
        float[] bRest = new float[bCnt * 3];
        for (int i = 0; i < bCnt; i++) {
            bParent[i] = readU16(in);
            bRest[i * 3] = readF32(in);
            bRest[i * 3 + 1] = readF32(in);
            bRest[i * 3 + 2] = readF32(in);
        }

        int lhCnt = readU16Int(in);
        short[] lhParent = new short[lhCnt];
        float[] lhRest = new float[lhCnt * 3];
        for (int i = 0; i < lhCnt; i++) {
            lhParent[i] = readU16(in);
            lhRest[i * 3] = readF32(in);
            lhRest[i * 3 + 1] = readF32(in);
            lhRest[i * 3 + 2] = readF32(in);
        }

        int rhCnt = readU16Int(in);
        short[] rhParent = new short[rhCnt];
        float[] rhRest = new float[rhCnt * 3];
        for (int i = 0; i < rhCnt; i++) {
            rhParent[i] = readU16(in);
            rhRest[i * 3] = readF32(in);
            rhRest[i * 3 + 1] = readF32(in);
            rhRest[i * 3 + 2] = readF32(in);
        }

        int fCnt = readU16Int(in);
        short[] fParent = new short[fCnt];
        float[] fRest = new float[fCnt * 3];
        for (int i = 0; i < fCnt; i++) {
            fParent[i] = readU16(in);
            fRest[i * 3] = readF32(in);
            fRest[i * 3 + 1] = readF32(in);
            fRest[i * 3 + 2] = readF32(in);
        }

        int hCnt = readU16Int(in);
        short[] hParent = new short[hCnt];
        float[] hRest = new float[hCnt * 3];
        float[] hStiff = new float[hCnt];
        float[] hDrag = new float[hCnt];
        byte[] hIsTip = new byte[hCnt];
        byte[] hStrand = new byte[hCnt];
        float[] hTail = new float[hCnt * 3];
        for (int i = 0; i < hCnt; i++) {
            hParent[i] = readU16(in);
            hRest[i * 3] = readF32(in);
            hRest[i * 3 + 1] = readF32(in);
            hRest[i * 3 + 2] = readF32(in);
            hStiff[i] = readF32(in);
            hDrag[i] = readF32(in);
            hIsTip[i] = (byte) in.readUnsignedByte();
            hStrand[i] = (byte) in.readUnsignedByte();
            hTail[i * 3] = readF32(in);
            hTail[i * 3 + 1] = readF32(in);
            hTail[i * 3 + 2] = readF32(in);
        }

        MeshData bodyMesh = readMesh(in, false);
        MeshData lHandMesh = readMesh(in, false);
        MeshData rHandMesh = readMesh(in, false);
        MeshData faceMesh = readMesh(in, true);
        MeshData hairMesh = readMesh(in, false);

        int morphCnt = readU16Int(in);
        float morphScale = readF32(in);
        MorphData[] morphs = new MorphData[morphCnt];
        for (int i = 0; i < morphCnt; i++) {
            MorphData md = new MorphData();
            md.name = readStr(in);
            md.count = readU16Int(in);
            md.vIdx = new short[md.count];
            md.dx = new short[md.count];
            md.dy = new short[md.count];
            md.dz = new short[md.count];
            for (int k = 0; k < md.count; k++) {
                md.vIdx[k] = readU16(in);
                md.dx[k] = readU16(in);
                md.dy[k] = readU16(in);
                md.dz[k] = readU16(in);
            }
            morphs[i] = md;
        }

        return new Template(attr, minY, maxY, bCnt, bParent, bRest,
            lhCnt, lhParent, lhRest, rhCnt, rhParent, rhRest,
            fCnt, fParent, fRest, hCnt, hParent, hRest, hStiff, hDrag, hIsTip, hStrand, hTail,
            bodyMesh, lHandMesh, rHandMesh, faceMesh, hairMesh, morphScale, morphs);
    }

    private PerchGlRig(Template t) {
        this.attribution = t.attribution;
        this.minY = t.minY;
        this.maxY = t.maxY;
        int bCnt = t.bodyBoneCount, lhCnt = t.lHandBoneCount, rhCnt = t.rHandBoneCount;
        int fCnt = t.faceBoneCount, hCnt = t.hairBoneCount;
        this.bodyBoneCount = bCnt; this.bodyParent = t.bodyParent; this.bodyRestPos = t.bodyRestPos;
        this.lHandBoneCount = lhCnt; this.lHandParent = t.lHandParent; this.lHandRestPos = t.lHandRestPos;
        this.rHandBoneCount = rhCnt; this.rHandParent = t.rHandParent; this.rHandRestPos = t.rHandRestPos;
        this.faceBoneCount = fCnt; this.faceParent = t.faceParent; this.faceRestPos = t.faceRestPos;
        this.hairBoneCount = hCnt; this.hairParent = t.hairParent; this.hairRestPos = t.hairRestPos;
        this.hairStiff = t.hairStiff; this.hairDrag = t.hairDrag; this.hairIsTip = t.hairIsTip;
        this.hairStrand = t.hairStrand; this.hairTail = t.hairTail;
        this.bodyMesh = t.bodyMesh; this.lHandMesh = t.lHandMesh; this.rHandMesh = t.rHandMesh;
        this.faceMesh = t.faceMesh; this.hairMesh = t.hairMesh;
        this.morphScale = t.morphScale; this.morphs = t.morphs;
        for (int i = 0; i < morphs.length; i++) morphMap.put(morphs[i].name, Integer.valueOf(i));

        bodyBonesBuf = ByteBuffer.allocateDirect(PerchGlShaders.MAX_BONES * 12 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        lHandBonesBuf = ByteBuffer.allocateDirect(PerchGlShaders.MAX_BONES * 12 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        rHandBonesBuf = ByteBuffer.allocateDirect(PerchGlShaders.MAX_BONES * 12 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        faceBonesBuf = ByteBuffer.allocateDirect(PerchGlShaders.MAX_BONES * 12 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        hairBonesBuf = ByteBuffer.allocateDirect(PerchGlShaders.MAX_BONES * 12 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();

        curRot = new float[bCnt * 3];
        tgtRot = new float[bCnt * 3];
        frameRot = new float[bCnt * 3];
        preRot = new float[bCnt * 3];
        tgtBodyQ = new float[bCnt * 4];
        curBodyQ = new float[bCnt * 4];
        for (int i = 0; i < bCnt; i++) { tgtBodyQ[i * 4 + 3] = 1f; curBodyQ[i * 4 + 3] = 1f; }
        bodyQuat = new float[bCnt * 4];
        bodyWorld = new float[bCnt * 3];

        lHandCurQ = new float[lhCnt * 4]; lHandTgtQ = new float[lhCnt * 4];
        lHandWorldQ = new float[lhCnt * 4]; lHandWorldPos = new float[lhCnt * 3];
        rHandCurQ = new float[rhCnt * 4]; rHandTgtQ = new float[rhCnt * 4];
        rHandWorldQ = new float[rhCnt * 4]; rHandWorldPos = new float[rhCnt * 3];
        resetHandQuats(lHandCurQ, lhCnt); resetHandQuats(lHandTgtQ, lhCnt);
        resetHandQuats(rHandCurQ, rhCnt); resetHandQuats(rHandTgtQ, rhCnt);

        faceQuat = new float[fCnt * 4]; faceWorld = new float[fCnt * 3];
        hairQuat = new float[hCnt * 4]; hairWorld = new float[hCnt * 3];
        hairAx = new float[hCnt]; hairAz = new float[hCnt]; hairVx = new float[hCnt]; hairVz = new float[hCnt];
        curMorph = new float[morphs.length];
        tgtMorph = new float[morphs.length];
        appliedMorph = new float[morphs.length];
        for (int i = 0; i < morphs.length; i++) appliedMorph[i] = -1f;

        workFacePos = new float[faceMesh.vertCount * 3];
        System.arraycopy(faceMesh.basePos, 0, workFacePos, 0, workFacePos.length);
        facePosBuf = ByteBuffer.allocateDirect(faceMesh.posBuf.capacity()).order(ByteOrder.LITTLE_ENDIAN);
        facePosFloatView = facePosBuf.asFloatBuffer();
        facePosFloatView.put(workFacePos).position(0);
        facePosBuf.position(0);

        setPose("idle");
        snapToTarget();
    }

    private static void resetHandQuats(float[] q, int cnt) {
        for (int i = 0; i < cnt; i++) {
            q[i * 4] = 0f; q[i * 4 + 1] = 0f; q[i * 4 + 2] = 0f; q[i * 4 + 3] = 1f;
        }
    }

    int getGpuStaticBytes() {
        return meshBytes(bodyMesh) + meshBytes(lHandMesh) + meshBytes(rHandMesh) + meshBytes(faceMesh) + meshBytes(hairMesh);
    }
    private static int meshBytes(MeshData m) {
        return m.posBuf.capacity() + m.attrBuf.capacity() + m.idxBuf.capacity() * 2;
    }

    void triggerTap() {
        tapBounce = 1.0f;
        impulseY += 0.55f;
        impulseX += (nextRand() - 0.5f) * 0.45f;
        triggerBlink();
    }

    /** Critically-damped landing cushion & hair follow-through after flyHome settles! */
    void triggerLanding() {
        landSettle = 1.0f;
        impulseY -= 0.95f;
        impulseX += (nextRand() - 0.5f) * 0.35f;
    }

    void triggerBlink() {
        if (blinkPhase < 0f) { blinkPhase = 0f; blinkDouble = false; }
    }

    void setSpringImpulse(float vx, float vy) {
        impulseX = clamp(impulseX + vx, -4f, 4f);
        impulseY = clamp(impulseY + vy, -4f, 4f);
    }

    void setGaze(float xNorm, float yNorm, float strength) {
        gazeX = clamp(xNorm, -1f, 1f);
        gazeY = clamp(yNorm, -1f, 1f);
        gazeStrength = clamp(strength, 0f, 1f);
    }

    void setRotationVelocity(float yawVel, float pitchVel) {
        yawVelInput = yawVel;
        pitchVelInput = pitchVel;
    }

    private void setB(int bone, float rx, float ry, float rz) {
        int o = bone * 3;
        tgtRot[o] = rx; tgtRot[o + 1] = ry; tgtRot[o + 2] = rz;
    }
    private void setBQ(int bone, float x, float y, float z, float w) {
        int o = bone * 4;
        float inv = 1f / (float) Math.sqrt(x * x + y * y + z * z + w * w);
        tgtBodyQ[o] = x * inv; tgtBodyQ[o + 1] = y * inv; tgtBodyQ[o + 2] = z * inv; tgtBodyQ[o + 3] = w * inv;
    }
    private void setLQ(int bone, float x, float y, float z, float w) {
        int o = bone * 4;
        float inv = 1f / (float) Math.sqrt(x * x + y * y + z * z + w * w);
        lHandTgtQ[o] = x * inv; lHandTgtQ[o + 1] = y * inv; lHandTgtQ[o + 2] = z * inv; lHandTgtQ[o + 3] = w * inv;
    }
    private void setRQ(int bone, float x, float y, float z, float w) {
        int o = bone * 4;
        float inv = 1f / (float) Math.sqrt(x * x + y * y + z * z + w * w);
        rHandTgtQ[o] = x * inv; rHandTgtQ[o + 1] = y * inv; rHandTgtQ[o + 2] = z * inv; rHandTgtQ[o + 3] = w * inv;
    }

    /** Anatomically natural finger cascade: curl in radians (0 = flat, + = curled inward). */
    private void setHandCurl(boolean left, float thumbCurl, float idxCurl, float midCurl, float ringCurl, float litCurl) {
        float[] dst = left ? lHandTgtQ : rHandTgtQ;
        float sgn = left ? -1f : 1f; // VRM1: left curl = -Z, right curl = +Z
        // Thumb bends gently around Y/X toward palm
        eulerXYZToQuatAt(thumbCurl * 0.28f, -sgn * thumbCurl * 0.55f, sgn * thumbCurl * 0.18f, dst, 1 * 4);
        eulerXYZToQuatAt(thumbCurl * 0.22f, -sgn * thumbCurl * 0.35f, sgn * thumbCurl * 0.15f, dst, 2 * 4);
        eulerXYZToQuatAt(thumbCurl * 0.18f, 0f, sgn * thumbCurl * 0.28f, dst, 3 * 4);
        // Cascade index -> middle -> ring -> little with zero heap allocations (hot path for walk/typing).
        eulerXYZToQuatAt(0f, 0f, sgn * idxCurl * 0.72f, dst, 4 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * idxCurl * 0.95f, dst, 5 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * idxCurl * 0.65f, dst, 6 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * midCurl * 0.72f, dst, 7 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * midCurl * 0.95f, dst, 8 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * midCurl * 0.65f, dst, 9 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * ringCurl * 0.72f, dst, 10 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * ringCurl * 0.95f, dst, 11 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * ringCurl * 0.65f, dst, 12 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * litCurl * 0.72f, dst, 13 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * litCurl * 0.95f, dst, 14 * 4);
        eulerXYZToQuatAt(0f, 0f, sgn * litCurl * 0.65f, dst, 15 * 4);
    }

    private void setHandNaturalRelaxed(boolean left) {
        // Classic anime/human relaxed cascade: pinky curls slightly more than index!
        setHandCurl(left, 0.20f, 0.22f, 0.34f, 0.44f, 0.52f);
    }

    private void setHandOpen(boolean left) {
        setHandCurl(left, 0.04f, 0.02f, 0.05f, 0.08f, 0.12f);
    }

    private void setHandFist(boolean left) {
        setHandCurl(left, 0.68f, 1.15f, 1.22f, 1.26f, 1.28f);
    }

    private void setHandFlat(boolean left) {
        resetHandQuats(left ? lHandTgtQ : rHandTgtQ, 16);
    }

    private void setMorphTarget(int mIdx, float w) {
        if (mIdx >= 0 && mIdx < tgtMorph.length) tgtMorph[mIdx] = clamp(w, 0f, 1f);
    }

    /** Anatomically verified Double Peace: palms forward (+Z), upright V-signs, straight wrists (10°!). */
    private void applyDoublePeaceExact() {
        useQuatBodyPose = true;
        setBQ(B_HIPS, 0.045f, -0.00063f, 0.00965f, 0.99894f);
        setBQ(B_SPINE, -0.00400f, 0.00000f, 0.00000f, 0.99999f);
        setBQ(B_CHEST, -0.01331f, 0.00000f, 0.00000f, 0.99991f);
        setBQ(B_UPPER_CHEST, -0.045f, 0.00000f, 0.00000f, 0.99899f);
        setBQ(B_NECK, -0.020f, 0.00000f, 0.00000f, 0.99980f);
        setBQ(B_HEAD, -0.045f, 0.00000f, 0.00000f, 0.99899f);
        // Clean shoulder roll + forearm supination carries the palm-forward flip -> H_twist=3°, H_ang=10°!
        setBQ(B_L_SHOULDER, -0.04000f, 0.04000f, 0.06000f, 0.99659f);
        setBQ(B_L_UPPER_ARM, -0.43422f, 0.03724f, -0.36522f, 0.82261f);
        setBQ(B_L_LOWER_ARM, 0.14105f, -0.88353f, 0.28065f, 0.34744f);
        setBQ(B_L_HAND, -0.02402f, 0.07701f, 0.02854f, 0.99633f);
        setBQ(B_R_SHOULDER, -0.04000f, -0.04000f, -0.06000f, 0.99659f);
        setBQ(B_R_UPPER_ARM, -0.43422f, -0.03724f, 0.36522f, 0.82261f);
        setBQ(B_R_LOWER_ARM, 0.14105f, 0.88353f, -0.28065f, 0.34744f);
        setBQ(B_R_HAND, -0.02402f, -0.07701f, -0.02854f, 0.99633f);
        // Cute grounded shoulder-width stance (prevents awkward extreme leg splay & shorts stress!)
        setBQ(B_L_UPPER_LEG, -0.045f, 0.025f, 0.058f, 0.99700f);
        setBQ(B_L_LOWER_LEG, 0.035f, 0f, -0.015f, 0.99927f);
        setBQ(B_L_FOOT, 0.012f, 0f, -0.042f, 0.99905f);
        setBQ(B_L_TOE, 0f, 0f, 0f, 1f);
        setBQ(B_R_UPPER_LEG, -0.020f, -0.030f, -0.048f, 0.99820f);
        setBQ(B_R_LOWER_LEG, 0.055f, 0f, 0.015f, 0.99837f);
        setBQ(B_R_FOOT, -0.030f, 0f, 0.032f, 0.99904f);
        setBQ(B_R_TOE, 0f, 0f, 0f, 1f);
        setBQ(B_L_HEM, 0f, 0f, 0f, 1f);
        setBQ(B_R_HEM, 0f, 0f, 0f, 1f);
        // Exact 30 individual finger phalanges (Index + Middle V-sign, Ring + Little + Thumb tucked!)
        setLQ(1, -0.01512f, 0.27858f, -0.05203f, 0.95888f);
        setLQ(2, 0.19527f, 0.19936f, -0.05133f, 0.95890f);
        setLQ(3, 0.23527f, 0.51203f, 0.08042f, 0.82220f);
        setLQ(4, -0.01958f, -0.22062f, 0.08620f, 0.97135f);
        setLQ(5, 0f, 0f, 0.02233f, 0.99975f);
        setLQ(6, 0f, 0f, 0.06200f, 0.99808f);
        setLQ(7, 0.00260f, 0.02624f, 0.05002f, 0.99840f);
        setLQ(8, 0f, 0f, 0.03561f, 0.99937f);
        setLQ(9, 0f, 0f, 0.10279f, 0.99470f);
        setLQ(10, 0f, 0f, -0.70711f, 0.70711f);
        setLQ(11, 0f, 0f, -0.70711f, 0.70711f);
        setLQ(12, -0.02011f, -0.04607f, -0.70560f, 0.70682f);
        setLQ(13, 0f, 0f, -0.70711f, 0.70711f);
        setLQ(14, 0f, 0f, -0.70711f, 0.70711f);
        setLQ(15, -0.15686f, 0.21174f, -0.69145f, 0.67265f);

        setRQ(1, 0.00056f, -0.20443f, 0.12282f, 0.97115f);
        setRQ(2, 0.26280f, -0.27864f, -0.00776f, 0.92371f);
        setRQ(3, 0.26415f, -0.27212f, 0.11377f, 0.91828f);
        setRQ(4, -0.02682f, 0.22608f, -0.11470f, 0.96696f);
        setRQ(5, 0f, 0f, -0.03297f, 0.99946f);
        setRQ(6, -0.05330f, -0.00329f, -0.06160f, 0.99667f);
        setRQ(7, -0.00154f, -0.01553f, -0.09888f, 0.99498f);
        setRQ(8, 0f, 0f, -0.02525f, 0.99968f);
        setRQ(9, 0f, 0f, -0.08026f, 0.99677f);
        setRQ(10, 0f, 0f, 0.70711f, 0.70711f);
        setRQ(11, 0f, 0f, 0.70711f, 0.70711f);
        setRQ(12, 0.03493f, 0.02279f, 0.69990f, 0.71302f);
        setRQ(13, 0f, 0f, 0.70711f, 0.70711f);
        setRQ(14, 0f, 0f, 0.70711f, 0.70711f);
        setRQ(15, 0f, 0f, 0.70711f, 0.70711f);
    }

    /** Exact OWNverse Standing.json quaternions converted to VRM 1.0 (negXZ), tuned for cardigan/waist clearance. */
    private void applyStandingExact() {
        useQuatBodyPose = true;
        setBQ(B_HIPS, -0.01732f, 0.00519f, 0.07200f, 0.99724f);
        setBQ(B_SPINE, -0.04200f, -0.01505f, -0.02600f, 0.99867f);
        setBQ(B_CHEST, -0.01307f, -0.06800f, -0.01519f, 0.99748f);
        setBQ(B_UPPER_CHEST, 0.05200f, -0.03601f, -0.03800f, 0.99727f);
        setBQ(B_NECK, 0.02800f, 0.04800f, -0.03200f, 0.99794f);
        setBQ(B_HEAD, 0.06800f, 0.12500f, -0.09500f, 0.98524f);
        // Left arm gracefully poised outward near hip (clears puffy cardigan waist cleanly!)
        setBQ(B_L_SHOULDER, 0.09500f, 0.14500f, -0.02500f, 0.98454f);
        setBQ(B_L_UPPER_ARM, 0.02520f, -0.06491f, -0.34000f, 0.93784f);
        setBQ(B_L_LOWER_ARM, 0.11000f, -0.38000f, -0.42000f, 0.81676f);
        setBQ(B_L_HAND, 0.24000f, -0.28000f, 0.18000f, 0.91192f);
        // Right arm relaxed down and slightly outward (rz=0.49 avoids waist/shorts merge!)
        setBQ(B_R_SHOULDER, 0f, 0f, 0.04500f, 0.99899f);
        setBQ(B_R_UPPER_ARM, 0.05141f, 0.05069f, 0.49000f, 0.86873f);
        setBQ(B_R_LOWER_ARM, 0f, 0f, -0.04500f, 0.99899f);
        setBQ(B_R_HAND, 0.16000f, 0.01070f, -0.02500f, 0.98674f);
        // Balanced contrapposto legs (positive backward knee bend + shorts-safe hip splay!)
        setBQ(B_L_UPPER_LEG, 0.02800f, -0.03500f, -0.05200f, 0.99764f);
        setBQ(B_L_LOWER_LEG, 0.04728f, 0f, 0f, 0.99888f);
        setBQ(B_L_FOOT, -0.02400f, 0f, 0.01800f, 0.99955f);
        setBQ(B_L_TOE, 0f, 0f, 0f, 1f);
        setBQ(B_R_UPPER_LEG, 0.03200f, -0.06800f, -0.13500f, 0.98800f);
        setBQ(B_R_LOWER_LEG, 0.06529f, 0f, 0f, 0.99787f);
        setBQ(B_R_FOOT, -0.03800f, -0.09500f, 0.07200f, 0.99214f);
        setBQ(B_R_TOE, 0f, 0f, 0f, 1f);
        setBQ(B_L_HEM, 0f, 0f, 0f, 1f);
        setBQ(B_R_HEM, 0f, 0f, 0f, 1f);
        // Exact 30 individual finger phalanges from Standing.json (VRM 1.0 negXZ)
        setLQ(1, -0.08692f, 0.04273f, -0.46880f, 0.87798f);
        setLQ(2, 0.36761f, -0.09213f, 0.36759f, 0.84926f);
        setLQ(3, 0.02768f, 0.23780f, 0.03054f, 0.97044f);
        setLQ(4, 0f, 0f, -0.05972f, 0.99821f);
        setLQ(5, 0f, 0f, -0.05972f, 0.99821f);
        setLQ(6, 0f, 0f, -0.05972f, 0.99821f);
        setLQ(7, 0f, 0f, -0.08527f, 0.99636f);
        setLQ(8, 0f, 0f, -0.08527f, 0.99636f);
        setLQ(9, 0f, 0f, -0.08527f, 0.99636f);
        setLQ(10, 0f, 0f, -0.11923f, 0.99287f);
        setLQ(11, 0f, 0f, -0.11923f, 0.99287f);
        setLQ(12, 0f, 0f, -0.11923f, 0.99287f);
        setLQ(13, 0f, 0f, -0.16149f, 0.98687f);
        setLQ(14, 0f, 0f, -0.16149f, 0.98687f);
        setLQ(15, 0f, 0f, -0.16149f, 0.98687f);

        setRQ(1, 0.05052f, -0.01103f, 0.01593f, 0.99854f);
        setRQ(2, 0.03419f, -0.25478f, -0.03120f, 0.96589f);
        setRQ(3, 0f, -0.20346f, 0f, 0.97908f);
        setRQ(4, -0.00084f, -0.00488f, 0.16991f, 0.98545f);
        setRQ(5, 0f, 0f, 0.16991f, 0.98546f);
        setRQ(6, 0f, 0f, 0.16991f, 0.98546f);
        setRQ(7, 0f, 0f, 0.20346f, 0.97908f);
        setRQ(8, 0f, 0f, 0.20346f, 0.97908f);
        setRQ(9, 0f, 0f, 0.20346f, 0.97908f);
        setRQ(10, -0.02718f, 0.00084f, 0.22701f, 0.97351f);
        setRQ(11, 0f, 0f, 0.22846f, 0.97355f);
        setRQ(12, 0f, 0f, 0.22846f, 0.97355f);
        setRQ(13, -0.03464f, -0.00813f, 0.22832f, 0.97294f);
        setRQ(14, 0f, 0f, 0.22846f, 0.97355f);
        setRQ(15, 0f, 0f, 0.22846f, 0.97355f);
    }

    void setClip(AnimClip clip) {
        if (clip == activeClip) return;
        activeClip = clip;
        clipTime = 0f;
        if (clip != null && !firstUpdate) {
            impulseY += 0.18f;
            impulseX += (nextRand() - 0.5f) * 0.24f;
        }
    }
    AnimClip getActiveClip() { return activeClip; }

    /** Accepts core poses, OWNverse Double Peace, dances, and all 41 Hermes strip poses. */
    void setPose(String rawPose) {
        String p = rawPose == null ? "idle" : rawPose.toLowerCase(Locale.US);
        boolean changed = !p.equals(curPose);
        curPose = p;
        if (changed && !firstUpdate) {
            // Subtle organic hair/hem momentum whip when transitioning poses!
            impulseY += 0.22f;
            impulseX += (nextRand() - 0.5f) * 0.30f;
        }
        useQuatBodyPose = false;
        for (int i = 0; i < tgtRot.length; i++) tgtRot[i] = 0f;
        for (int i = 0; i < tgtMorph.length; i++) tgtMorph[i] = 0f;
        targetHipsTx = 0f; targetHipsTy = 0f; targetHipsTz = 0f;

        // Default relaxed posture with anatomically curled 30-bone fingers!
        setB(B_SPINE, 0.02f, 0.03f, 0.015f);
        setB(B_CHEST, 0.02f, 0.04f, -0.01f);
        setB(B_UPPER_CHEST, 0.01f, 0.02f, 0f);
        setB(B_NECK, 0.015f, 0f, 0f);
        setB(B_HEAD, -0.02f, 0.02f, -0.03f);

        setB(B_L_SHOULDER, 0f, 0f, -0.06f);
        setB(B_L_UPPER_ARM, 0.04f, 0.06f, -1.18f);
        setB(B_L_LOWER_ARM, -0.22f, 0.10f, 0.04f);
        setB(B_L_HAND, 0.05f, 0.06f, -0.04f);
        setHandNaturalRelaxed(true);

        setB(B_R_SHOULDER, 0f, 0f, 0.06f);
        setB(B_R_UPPER_ARM, 0.04f, -0.06f, 1.18f);
        setB(B_R_LOWER_ARM, -0.22f, -0.10f, -0.04f);
        setB(B_R_HAND, 0.05f, -0.06f, 0.04f);
        setHandNaturalRelaxed(false);

        setB(B_L_UPPER_LEG, -0.03f, 0.04f, 0.045f);
        setB(B_L_LOWER_LEG, 0.05f, 0f, 0f);
        setB(B_L_FOOT, -0.02f, 0f, -0.03f);
        setB(B_R_UPPER_LEG, 0.03f, -0.05f, -0.03f);
        setB(B_R_LOWER_LEG, 0.09f, 0f, 0f);
        setB(B_R_FOOT, -0.07f, 0f, 0.02f);

        setMorphTarget(M_HAPPY, 0.20f);
        setMorphTarget(M_RELAXED, 0.14f);

        if (p.equals("doublepeace")) {
            applyDoublePeaceExact();
            setMorphTarget(M_HAPPY, 0.95f);
        } else if (p.equals("wink_waist")) {
            // Hero signature: playful wink, left upright Peace sign, right hand resting on waist!
            applyDoublePeaceExact();
            setBQ(B_HIPS, 0.03f, -0.05f, 0.035f, 0.9977f);
            setBQ(B_SPINE, -0.01f, 0.03f, -0.025f, 0.9992f);
            setBQ(B_HEAD, -0.04f, -0.05f, -0.075f, 0.9951f);
            setBQ(B_R_SHOULDER, -0.02f, -0.02f, -0.03f, 0.9991f);
            setBQ(B_R_UPPER_ARM, -0.22f, -0.10f, 0.36f, 0.9006f);
            setBQ(B_R_LOWER_ARM, 0.15927f, -0.01751f, 0.73398f, 0.66000f);
            setBQ(B_R_HAND, 0.03399f, -0.02424f, -0.07193f, 0.99654f);
            setHandNaturalRelaxed(false);
            setMorphTarget(M_BLINK_L, 1.0f);
            setMorphTarget(M_HAPPY, 0.32f);
        } else if (p.equals("waist")) {
            // Confident cute double hands on waist (hips-forward contrapposto, straight wrists!)
            applyDoublePeaceExact();
            setBQ(B_HIPS, 0.03f, 0.03f, -0.032f, 0.9986f);
            setBQ(B_SPINE, -0.015f, -0.02f, 0.022f, 0.9994f);
            setBQ(B_HEAD, -0.035f, 0.04f, 0.055f, 0.9971f);
            setBQ(B_L_SHOULDER, -0.02f, 0.02f, 0.03f, 0.9991f);
            setBQ(B_L_UPPER_ARM, -0.24609f, 0.15552f, -0.32461f, 0.89993f);
            setBQ(B_L_LOWER_ARM, 0.15927f, 0.01751f, -0.73398f, 0.66000f);
            setBQ(B_L_HAND, 0.03399f, 0.02424f, 0.07193f, 0.99654f);
            setBQ(B_R_SHOULDER, -0.02f, -0.02f, -0.03f, 0.9991f);
            setBQ(B_R_UPPER_ARM, -0.24609f, -0.15552f, 0.32461f, 0.89993f);
            setBQ(B_R_LOWER_ARM, 0.15927f, -0.01751f, 0.73398f, 0.66000f);
            setBQ(B_R_HAND, 0.03399f, -0.02424f, -0.07193f, 0.99654f);
            setHandNaturalRelaxed(true);
            setHandNaturalRelaxed(false);
            setMorphTarget(M_HAPPY, 0.88f);
        } else if (p.equals("peace")) {
            // Left hand exact OWNverse V-sign, right hand gracefully relaxed by hip!
            applyDoublePeaceExact();
            useQuatBodyPose = false;
            setB(B_SPINE, 0f, -0.04f, -0.02f);
            setB(B_CHEST, -0.02f, 0.04f, 0.03f);
            setB(B_HEAD, -0.04f, -0.05f, 0.08f);
            setB(B_L_SHOULDER, -0.10f, 0.06f, 0.08f);
            setB(B_L_UPPER_ARM, 0.08f, 0.02f, -0.45f);
            setB(B_L_LOWER_ARM, -0.25f, -0.85f, 1.80f);
            setB(B_L_HAND, 0.35f, -0.25f, 0.20f);
            setB(B_R_UPPER_ARM, 0.05f, -0.06f, 1.15f);
            setB(B_R_LOWER_ARM, -0.22f, -0.10f, -0.04f);
            setHandNaturalRelaxed(false);
            setMorphTarget(M_HAPPY, 0.95f);
        } else if (p.equals("standing")) {
            applyStandingExact();
            setMorphTarget(M_HAPPY, 0.32f);
            setMorphTarget(M_RELAXED, 0.25f);
        } else if (p.equals("ashape")) {
            setMorphTarget(M_HAPPY, 0.22f);
            for (int i = 0; i < tgtRot.length; i++) tgtRot[i] = 0f;
            setB(B_L_SHOULDER, 0f, 0f, -0.085f);
            setB(B_R_SHOULDER, 0f, 0f, 0.085f);
            setB(B_L_UPPER_ARM, 0f, 0f, -0.88f);
            setB(B_R_UPPER_ARM, 0f, 0f, 0.88f);
            setB(B_L_UPPER_LEG, 0f, 0f, 0.04f);
            setB(B_R_UPPER_LEG, 0f, 0f, -0.04f);
            setHandFlat(true); setHandFlat(false);
        } else if (p.equals("tshape")) {
            setMorphTarget(M_RELAXED, 0.15f);
            for (int i = 0; i < tgtRot.length; i++) tgtRot[i] = 0f;
            setHandFlat(true); setHandFlat(false);
        } else if (p.equals("flyspin")) {
            // Joyful soaring T-Shape entrance spin (arms gracefully outstretched, happy wind-blown smile!)
            setMorphTarget(M_HAPPY, 0.90f);
            for (int i = 0; i < tgtRot.length; i++) tgtRot[i] = 0f;
            setB(B_SPINE, 0.06f, 0f, 0f);
            setB(B_CHEST, 0.04f, 0f, 0f);
            setB(B_HEAD, -0.06f, 0f, 0.04f);
            setB(B_L_UPPER_ARM, -0.04f, -0.05f, 0.06f);
            setB(B_R_UPPER_ARM, -0.04f, 0.05f, -0.06f);
            setB(B_L_UPPER_LEG, -0.10f, 0f, 0.05f);
            setB(B_L_LOWER_LEG, 0.28f, 0f, 0f);
            setB(B_R_UPPER_LEG, 0.06f, 0f, -0.05f);
            setB(B_R_LOWER_LEG, 0.16f, 0f, 0f);
            setHandOpen(true); setHandOpen(false);
        } else if (p.equals("wave") || p.equals("wave2") || p.equals("peek") || p.equals("strip")) {
            setMorphTarget(M_HAPPY, 0.95f);
            setB(B_SPINE, 0f, -0.04f, -0.025f);
            setB(B_CHEST, -0.02f, -0.03f, 0.025f);
            setB(B_HEAD, -0.04f, -0.06f, -0.08f);
            setB(B_L_SHOULDER, 0f, 0f, 0.06f);
            setB(B_L_UPPER_ARM, -0.20f, 0.18f, -0.72f);
            setB(B_L_LOWER_ARM, -0.24f, 0.22f, 1.98f);
            setB(B_L_HAND, 0.04f, -0.48f, p.equals("wave2") ? -0.16f : 0.12f);
            setHandOpen(true);
            setB(B_R_UPPER_ARM, 0.05f, -0.06f, 1.18f);
            setB(B_R_LOWER_ARM, -0.22f, -0.10f, -0.04f);
            setHandNaturalRelaxed(false);
        } else if (p.equals("lounge") || p.startsWith("ledge")) {
            // Live 3D lying along the top border (PerchGlScene rolls +89 deg Z: +Y=left head, -Y=right feet, +X=up, -X=down off ledge!)
            // FK-verified on both perch.p3d & avatar_a.p3d for 720x312 strip (border at y=200px, dangle zone y=200..312px!)
            useQuatBodyPose = true;
            setMorphTarget(M_HAPPY, 0.24f);
            setMorphTarget(M_RELAXED, 0.22f);
            targetHipsTy = 0f;
            setBQ(B_HIPS, 0.00000f, 0.00000f, 0.00000f, 1.00000f);
            setBQ(B_SPINE, 0.00120f, 0.02997f, 0.04800f, 0.99840f);
            setBQ(B_CHEST, -0.01796f, 0.04093f, 0.06200f, 0.99708f);
            setBQ(B_UPPER_CHEST, -0.01918f, 0.02078f, 0.05200f, 0.99825f);
            setBQ(B_NECK, -0.01997f, 0.00100f, 0.06800f, 0.99749f);
            setBQ(B_HEAD, -0.03906f, 0.01316f, 0.09800f, 0.99433f);
            // Left arm (+X = upper side): lowered & bent gracefully resting on her waist/stomach
            setBQ(B_L_SHOULDER, 0.00000f, 0.00000f, -0.03000f, 0.99955f);
            setBQ(B_L_UPPER_ARM, 0.19418f, -0.23803f, -0.51580f, 0.79974f);
            setBQ(B_L_LOWER_ARM, 0.02505f, -0.50059f, -0.04325f, 0.86424f);
            setBQ(B_L_HAND, -0.00040f, -0.01999f, 0.01999f, 0.99960f);
            // Right arm (-X = lower ledge side): hanging relaxed straight DOWN over the border edge!
            setBQ(B_R_SHOULDER, 0.00000f, 0.00000f, 0.03000f, 0.99955f);
            setBQ(B_R_UPPER_ARM, -0.08000f, 0.28000f, 0.04000f, 0.95582f);
            setBQ(B_R_LOWER_ARM, -0.04000f, 0.14000f, 0.02000f, 0.98914f);
            setBQ(B_R_HAND, 0.00000f, 0.04000f, 0.04000f, 0.99840f);
            // Left leg (+X = upper leg): propped up in a relaxed triangle arch, foot resting DOWN on the border!
            setBQ(B_L_UPPER_LEG, -0.10000f, 0.02500f, 0.34000f, 0.93475f);
            setBQ(B_L_LOWER_LEG, 0.11000f, 0.03500f, -0.66000f, 0.74233f);
            setBQ(B_L_FOOT, 0.00000f, 0.00000f, 0.28000f, 0.95999f);
            // Right leg (-X = lower leg): resting straight out along the border!
            setBQ(B_R_UPPER_LEG, -0.01000f, -0.00005f, -0.00500f, 0.99994f);
            setBQ(B_R_LOWER_LEG, 0.03000f, 0.00000f, 0.00000f, 0.99955f);
            setBQ(B_R_FOOT, 0.03999f, 0.00000f, 0.00000f, 0.99920f);
            setHandNaturalRelaxed(true);
            setHandNaturalRelaxed(false);
        } else if (p.equals("happy") || p.equals("cheer") || p.equals("excited") || p.equals("laugh") || p.equals("proud")) {
            setMorphTarget(M_HAPPY, 1f);
            setB(B_SPINE, -0.02f, -0.02f, 0.02f);
            setB(B_CHEST, -0.03f, 0.06f, 0.02f);
            setB(B_HEAD, -0.05f, -0.06f, 0.05f);
            if (p.equals("cheer") || p.equals("excited")) {
                setB(B_L_UPPER_ARM, -0.10f, 0.05f, 0.32f);
                setB(B_L_LOWER_ARM, -0.12f, 0f, 0.38f);
                setB(B_R_UPPER_ARM, -0.10f, -0.05f, -0.32f);
                setB(B_R_LOWER_ARM, -0.12f, 0f, -0.38f);
                setHandOpen(true); setHandOpen(false);
                setMorphTarget(M_AA, p.equals("excited") ? 0.35f : 0.15f);
            } else {
                setB(B_L_UPPER_ARM, -0.10f, 0.10f, -1.12f);
                setB(B_L_LOWER_ARM, -0.34f, 0.14f, 0.28f);
                setB(B_L_HAND, 0.04f, 0.12f, -0.10f);
                setB(B_R_UPPER_ARM, -0.10f, -0.10f, 1.12f);
                setB(B_R_LOWER_ARM, -0.34f, -0.14f, -0.28f);
                setB(B_R_HAND, 0.04f, -0.12f, 0.10f);
                setHandOpen(true); setHandOpen(false);
            }
        } else if (p.equals("wink") || p.equals("blush") || p.equals("shy") || p.equals("smug")) {
            if (p.equals("wink")) { setMorphTarget(M_BLINK_L, 1f); setMorphTarget(M_HAPPY, 0.50f); }
            else if (p.equals("smug")) setMorphTarget(M_RELAXED, 0.70f);
            else setMorphTarget(M_HAPPY, 0.45f);
            setB(B_CHEST, 0f, 0.08f, 0.03f);
            setB(B_HEAD, -0.05f, 0.09f, -0.09f);
            setB(B_L_UPPER_ARM, -0.06f, 0.08f, -0.35f);
            setB(B_L_LOWER_ARM, -0.18f, 0.10f, 1.65f);
            setB(B_L_HAND, 0.02f, 0.06f, -0.12f);
            setHandOpen(true);
            setB(B_R_UPPER_LEG, -0.06f, -0.06f, -0.04f);
            setB(B_R_LOWER_LEG, 0.18f, 0f, 0f);
        } else if (p.equals("think") || p.equals("confused") || p.equals("point") || p.equals("squint")) {
            setB(B_CHEST, 0.02f, -0.05f, -0.02f);
            setB(B_HEAD, -0.04f, -0.08f, 0.10f);
            setB(B_R_SHOULDER, 0f, 0f, -0.06f);
            setB(B_R_UPPER_ARM, -0.34f, -0.22f, 0.96f);
            setB(B_R_LOWER_ARM, -0.42f, -0.25f, -2.02f);
            setB(B_R_HAND, 0.08f, 0.45f, -0.14f);
            // Expressive pointing/chin finger!
            setHandCurl(false, 0.42f, 0.06f, 0.85f, 0.98f, 1.05f);
            if (p.equals("confused")) setMorphTarget(M_SURPRISED, 0.35f);
            else if (p.equals("squint")) setMorphTarget(M_BLINK, 0.35f);
            else setMorphTarget(M_RELAXED, 0.25f);
        } else if (p.equals("walk")) {
            setMorphTarget(M_HAPPY, 0.35f);
            setMorphTarget(M_RELAXED, 0.20f);
            setB(B_SPINE, 0.04f, 0f, 0f);
            setB(B_CHEST, 0.015f, 0f, 0f);
            setB(B_HEAD, -0.035f, 0.02f, -0.02f);
            setB(B_L_SHOULDER, 0f, 0f, -0.05f);
            setB(B_L_UPPER_ARM, 0.03f, 0.05f, -1.18f);
            setB(B_L_LOWER_ARM, 0f, 0f, 0f);
            setB(B_L_HAND, 0.04f, 0.06f, -0.04f);
            setB(B_R_SHOULDER, 0f, 0f, 0.05f);
            setB(B_R_UPPER_ARM, 0.03f, -0.05f, 1.18f);
            setB(B_R_LOWER_ARM, 0f, 0f, 0f);
            setB(B_R_HAND, 0.04f, -0.06f, 0.04f);
            setHandNaturalRelaxed(true); setHandNaturalRelaxed(false);
        } else if (p.equals("typing")) {
            // Anatomically verified typing: palms DOWN (-Y), fingers FORWARD (+Z), thumbs INWARD, H_twist=1°!
            useQuatBodyPose = true;
            setMorphTarget(M_HAPPY, 0.32f);
            setMorphTarget(M_RELAXED, 0.25f);
            setBQ(B_HIPS, 0f, 0f, 0f, 1f);
            setBQ(B_SPINE, 0.040f, 0f, 0f, 0.99920f);
            setBQ(B_CHEST, 0.030f, 0f, 0f, 0.99955f);
            setBQ(B_UPPER_CHEST, 0.015f, 0f, 0f, 0.99989f);
            setBQ(B_NECK, 0.050f, 0f, 0f, 0.99875f);
            setBQ(B_HEAD, 0.070f, 0f, 0f, 0.99755f);
            setBQ(B_L_SHOULDER, 0f, 0f, 0f, 1f);
            setBQ(B_L_UPPER_ARM, 0.20830f, -0.39927f, -0.41298f, 0.79161f);
            setBQ(B_L_LOWER_ARM, 0.20033f, -0.37508f, 0.39570f, 0.81401f);
            setBQ(B_L_HAND, -0.01096f, 0.02078f, -0.05458f, 0.99823f);
            setBQ(B_R_SHOULDER, 0f, 0f, 0f, 1f);
            setBQ(B_R_UPPER_ARM, 0.20830f, 0.39927f, 0.41298f, 0.79161f);
            setBQ(B_R_LOWER_ARM, 0.20033f, 0.37508f, -0.39570f, 0.81401f);
            setBQ(B_R_HAND, -0.01096f, -0.02078f, 0.05458f, 0.99823f);
            setBQ(B_L_UPPER_LEG, -0.015f, 0.020f, 0.022f, 0.99944f);
            setBQ(B_L_LOWER_LEG, 0.025f, 0f, 0f, 0.99969f);
            setBQ(B_L_FOOT, -0.010f, 0f, -0.015f, 0.99984f);
            setBQ(B_L_TOE, 0f, 0f, 0f, 1f);
            setBQ(B_R_UPPER_LEG, 0.015f, -0.025f, -0.015f, 0.99946f);
            setBQ(B_R_LOWER_LEG, 0.045f, 0f, 0f, 0.99899f);
            setBQ(B_R_FOOT, -0.035f, 0f, 0.010f, 0.99934f);
            setBQ(B_R_TOE, 0f, 0f, 0f, 1f);
            setBQ(B_L_HEM, 0f, 0f, 0f, 1f);
            setBQ(B_R_HEM, 0f, 0f, 0f, 1f);
            setHandCurl(true, 0.22f, 0.42f, 0.50f, 0.60f, 0.66f);
            setHandCurl(false, 0.22f, 0.42f, 0.50f, 0.60f, 0.66f);
        } else if (p.equals("kbd_peek")) {
            // Anatomically verified peek hands: UA_twist=1°, LA_twist=3°, H_twist=0°, H_ang=12°!
            // Palms face DOWN (-Y) right onto Gboard's top bezel, fingers FORWARD (+Z), thumbs INWARD!
            useQuatBodyPose = true;
            setMorphTarget(M_HAPPY, 0.42f);
            setMorphTarget(M_RELAXED, 0.22f);
            setBQ(B_HIPS, 0f, 0f, 0f, 1f);
            setBQ(B_SPINE, 0.060f, 0f, 0f, 0.99820f);
            setBQ(B_CHEST, 0.040f, 0f, 0f, 0.99920f);
            setBQ(B_UPPER_CHEST, 0f, 0f, 0f, 1f);
            setBQ(B_NECK, -0.040f, 0f, 0f, 0.99920f);
            setBQ(B_HEAD, -0.040f, 0f, 0f, 0.99920f);
            setBQ(B_L_SHOULDER, 0f, 0f, 0f, 1f);
            setBQ(B_L_UPPER_ARM, -0.08167f, -0.46474f, 0.15261f, 0.86837f);
            setBQ(B_L_LOWER_ARM, -0.13396f, -0.38759f, -0.03241f, 0.91147f);
            setBQ(B_L_HAND, 0.00313f, 0.05846f, -0.18968f, 0.98010f);
            setBQ(B_R_SHOULDER, 0f, 0f, 0f, 1f);
            setBQ(B_R_UPPER_ARM, -0.08167f, 0.46474f, -0.15261f, 0.86837f);
            setBQ(B_R_LOWER_ARM, -0.13396f, 0.38759f, 0.03241f, 0.91147f);
            setBQ(B_R_HAND, 0.00313f, -0.05846f, 0.18968f, 0.98010f);
            setBQ(B_L_UPPER_LEG, 0f, 0f, 0f, 1f);
            setBQ(B_L_LOWER_LEG, 0f, 0f, 0f, 1f);
            setBQ(B_L_FOOT, 0f, 0f, 0f, 1f);
            setBQ(B_L_TOE, 0f, 0f, 0f, 1f);
            setBQ(B_R_UPPER_LEG, 0f, 0f, 0f, 1f);
            setBQ(B_R_LOWER_LEG, 0f, 0f, 0f, 1f);
            setBQ(B_R_FOOT, 0f, 0f, 0f, 1f);
            setBQ(B_R_TOE, 0f, 0f, 0f, 1f);
            setBQ(B_L_HEM, 0f, 0f, 0f, 1f);
            setBQ(B_R_HEM, 0f, 0f, 0f, 1f);
            setHandCurl(true, 0.18f, 0.44f, 0.50f, 0.58f, 0.64f);
            setHandCurl(false, 0.18f, 0.44f, 0.50f, 0.58f, 0.64f);
        } else if (p.equals("rumba")) {
            setMorphTarget(M_HAPPY, 0.65f);
            setMorphTarget(M_RELAXED, 0.35f);
            setB(B_L_UPPER_ARM, -0.22f, 0.10f, -1.08f);
            setB(B_L_LOWER_ARM, -0.42f, -0.08f, 0.92f);
            setB(B_L_HAND, 0.05f, 0.10f, -0.08f);
            setB(B_R_UPPER_ARM, -0.22f, -0.10f, 1.08f);
            setB(B_R_LOWER_ARM, -0.42f, 0.08f, -0.92f);
            setB(B_R_HAND, 0.05f, -0.10f, 0.08f);
            setHandCurl(true, 0.12f, 0.10f, 0.22f, 0.38f, 0.46f);
            setHandCurl(false, 0.12f, 0.10f, 0.22f, 0.38f, 0.46f);
        } else if (p.equals("hiphop")) {
            setMorphTarget(M_HAPPY, 0.85f);
            setB(B_SPINE, 0.08f, 0f, 0f);
            setB(B_L_UPPER_ARM, -0.24f, 0.12f, -1.06f);
            setB(B_L_LOWER_ARM, -0.62f, 0.02f, 1.04f);
            setB(B_L_HAND, 0.06f, 0.08f, -0.06f);
            setB(B_R_UPPER_ARM, -0.24f, -0.12f, 1.06f);
            setB(B_R_LOWER_ARM, -0.62f, -0.02f, -1.04f);
            setB(B_R_HAND, 0.06f, -0.08f, 0.06f);
            setHandFist(true); setHandFist(false);
        } else if (p.equals("stand") || p.equals("dance")) {
            setMorphTarget(M_RELAXED, 0.85f); setMorphTarget(M_HAPPY, 0.35f);
            setB(B_SPINE, -0.04f, 0f, 0f);
            setB(B_L_UPPER_ARM, -0.04f, 0f, 0.72f); setB(B_L_LOWER_ARM, 0f, 0f, 0.35f);
            setB(B_R_UPPER_ARM, -0.04f, 0f, -0.72f); setB(B_R_LOWER_ARM, 0f, 0f, -0.35f);
            setHandOpen(true); setHandOpen(false);
        } else if (p.equals("clap")) {
            setMorphTarget(M_HAPPY, 0.95f);
            setHandOpen(true); setHandOpen(false);
        } else if (p.equals("relax")) {
            setMorphTarget(M_RELAXED, 0.90f); setMorphTarget(M_HAPPY, 0.35f);
            setHandOpen(true); setHandOpen(false);
        } else if (p.equals("fly")) {
            setMorphTarget(M_HAPPY, 1f);
            targetHipsTy = 0.03f;
            setB(B_SPINE, 0.14f, -0.06f, 0.05f); setB(B_CHEST, 0.08f, -0.04f, 0.04f);
            setB(B_HEAD, -0.22f, 0.08f, -0.08f);
            setB(B_L_UPPER_ARM, -0.18f, -0.10f, -0.16f); setB(B_L_LOWER_ARM, -0.06f, 0f, 0.24f);
            setB(B_R_UPPER_ARM, -0.18f, 0.10f, 0.32f); setB(B_R_LOWER_ARM, -0.06f, 0f, -0.20f);
            setB(B_L_UPPER_LEG, -0.26f, 0.05f, 0.08f); setB(B_L_LOWER_LEG, 0.62f, 0f, 0f);
            setB(B_R_UPPER_LEG, 0.14f, -0.04f, -0.05f); setB(B_R_LOWER_LEG, 0.22f, 0f, 0f);
            setHandOpen(true); setHandOpen(false);
        } else if (p.equals("nap") || p.equals("doze")) {
            // Realistic folded-arm cheek-pillow sleep pose (FK-verified on both Perch & AvatarSample A!)
            useQuatBodyPose = true;
            setMorphTarget(M_BLINK, 1f);
            setMorphTarget(M_RELAXED, 0.28f);
            setMorphTarget(M_HAPPY, 0.14f);
            targetHipsTy = -0.025f;
            setBQ(B_HIPS, 0.020f, -0.045f, -0.015f, 0.9987f);
            // Gentle forward slump (~14 deg) + sideways head tilt so sleeping face, closed eyes & cheek pillow stay visible!
            setBQ(B_SPINE, 0.050f, 0.020f, 0.012f, 0.9985f);
            setBQ(B_CHEST, 0.042f, 0.020f, -0.010f, 0.9989f);
            setBQ(B_UPPER_CHEST, 0.032f, 0.015f, -0.015f, 0.9993f);
            setBQ(B_NECK, 0.000f, -0.020f, -0.045f, 0.9988f);
            setBQ(B_HEAD, -0.065f, 0.140f, -0.220f, 0.9631f);
            setBQ(B_L_SHOULDER, 0.01623f, -0.04958f, -0.02571f, 0.99831f);
            setBQ(B_L_UPPER_ARM, -0.20589f, -0.68532f, 0.21199f, 0.66559f);
            setBQ(B_L_LOWER_ARM, 0.01334f, -0.66674f, -0.01490f, 0.74503f);
            setBQ(B_L_HAND, -0.00040f, -0.01999f, 0.01999f, 0.99960f);
            setBQ(B_R_SHOULDER, 0.01623f, 0.04958f, 0.02571f, 0.99831f);
            setBQ(B_R_UPPER_ARM, -0.28634f, 0.58981f, -0.26237f, 0.70803f);
            setBQ(B_R_LOWER_ARM, 0.01672f, 0.83586f, 0.01097f, 0.54858f);
            setBQ(B_R_HAND, -0.00040f, 0.01999f, -0.01999f, 0.99960f);
            setBQ(B_L_UPPER_LEG, -0.06941f, 0.02633f, 0.01820f, 0.99707f);
            setBQ(B_L_LOWER_LEG, 0.11971f, 0.00060f, -0.00496f, 0.99280f);
            setBQ(B_L_FOOT, -0.04997f, -0.00075f, -0.01498f, 0.99864f);
            setBQ(B_R_UPPER_LEG, -0.04956f, -0.02097f, -0.01897f, 0.99837f);
            setBQ(B_R_LOWER_LEG, 0.08988f, -0.00045f, 0.00498f, 0.99594f);
            setBQ(B_R_FOOT, -0.03998f, 0.00060f, 0.01499f, 0.99909f);
            setHandCurl(true, 0.24f, 0.30f, 0.36f, 0.44f, 0.50f);
            setHandCurl(false, 0.22f, 0.28f, 0.34f, 0.42f, 0.48f);
        } else if (p.equals("yawn")) {
            setMorphTarget(M_BLINK, 1f);
            setMorphTarget(M_OH, 0.72f);
            setMorphTarget(M_AA, 0.22f);
            targetHipsTy = -0.010f;
            setB(B_SPINE, -0.04f, 0.04f, 0.02f); setB(B_CHEST, -0.06f, 0.02f, 0.02f);
            setB(B_HEAD, -0.14f, 0.06f, 0.08f);
            setB(B_L_SHOULDER, 0f, 0f, 0.06f); setB(B_R_SHOULDER, 0f, 0f, -0.06f);
            setB(B_L_UPPER_ARM, 0.06f, 0.04f, -1.16f); setB(B_L_LOWER_ARM, -0.18f, -0.08f, -0.04f);
            setB(B_R_UPPER_ARM, -0.45f, -0.12f, 0.72f); setB(B_R_LOWER_ARM, -0.68f, -0.22f, -1.48f);
            setHandCurl(true, 0.28f, 0.32f, 0.40f, 0.48f, 0.54f);
            setHandOpen(false);
            setB(B_L_UPPER_LEG, -0.08f, 0f, 0.03f); setB(B_L_LOWER_LEG, 0.14f, 0f, 0f);
            setB(B_R_UPPER_LEG, -0.06f, 0f, -0.03f); setB(B_R_LOWER_LEG, 0.12f, 0f, 0f);
        } else if (p.equals("blink")) {
            setMorphTarget(M_BLINK, 1f);
        } else if (p.equals("lookdown")) {
            setB(B_HEAD, 0.22f, 0.02f, -0.04f);
        } else if (p.equals("lookleft") || p.equals("sideeye")) {
            setB(B_HEAD, -0.02f, 0.22f, -0.04f);
            setMorphTarget(M_RELAXED, p.equals("sideeye") ? 0.25f : 0f);
        } else if (p.equals("angry") || p.equals("pout")) {
            setMorphTarget(M_ANGRY, p.equals("angry") ? 0.90f : 0.45f);
            if (p.equals("pout")) setMorphTarget(M_OH, 0.25f);
            setB(B_HEAD, 0.06f, -0.10f, 0.06f);
            setHandFist(true); setHandFist(false);
        } else if (p.equals("letdown") || p.equals("nervous") || p.equals("cover") || p.equals("facepalm")) {
            setMorphTarget(M_SAD, 0.75f);
            setB(B_HEAD, 0.16f, 0f, 0.08f);
            if (p.equals("facepalm") || p.equals("cover")) {
                setB(B_R_UPPER_ARM, -0.35f, -0.10f, 0.65f);
                setB(B_R_LOWER_ARM, -0.60f, -0.20f, -1.85f);
                setHandOpen(false);
            }
        } else if (p.equals("wow") || p.equals("surprised")) {
            setMorphTarget(M_SURPRISED, 1f); setMorphTarget(M_OH, 0.50f);
            setB(B_SPINE, -0.04f, 0f, 0f); setB(B_HEAD, -0.06f, 0f, -0.04f);
            setB(B_L_UPPER_ARM, -0.10f, 0.05f, -0.65f); setB(B_L_LOWER_ARM, -0.18f, 0f, 0.95f);
            setB(B_R_UPPER_ARM, -0.10f, -0.05f, 0.65f); setB(B_R_LOWER_ARM, -0.18f, 0f, -0.95f);
            setHandOpen(true); setHandOpen(false);
        }

        // Keep tgtBodyQ synchronized for Euler poses so transitions between Double Peace <-> anything are silky-smooth!
        if (!useQuatBodyPose) {
            for (int i = 0; i < bodyBoneCount; i++) {
                eulerXYZToQuatAt(tgtRot[i * 3], tgtRot[i * 3 + 1], tgtRot[i * 3 + 2], tgtBodyQ, i * 4);
            }
        }
    }

    private void snapToTarget() {
        System.arraycopy(tgtRot, 0, curRot, 0, curRot.length);
        System.arraycopy(tgtBodyQ, 0, curBodyQ, 0, curBodyQ.length);
        System.arraycopy(lHandTgtQ, 0, lHandCurQ, 0, lHandCurQ.length);
        System.arraycopy(rHandTgtQ, 0, rHandCurQ, 0, rHandCurQ.length);
        System.arraycopy(tgtMorph, 0, curMorph, 0, curMorph.length);
        hipsTx = targetHipsTx; hipsTy = targetHipsTy; hipsTz = targetHipsTz;
    }

    /** Zero-allocation per-frame rig, 30-finger NLERP, hair/hem springs, and 5-vowel lip-sync update. */
    void update(float dt, float time) {
        if (dt > 0.05f) dt = 0.05f;
        if (dt < 0f) dt = 0f;
        lastUpdateTime = time;

        boolean usingClip = activeClip != null;
        if (usingClip) {
            AnimClip clip = activeClip;
            float speed = 0.88f + 0.12f * energyMult;
            clipTime += dt * speed;
            while (clipTime >= clip.duration) clipTime -= clip.duration;
            float fPos = clipTime * clip.fps;
            int f0 = (int) fPos;
            if (f0 >= clip.frameCount) f0 %= clip.frameCount;
            int f1 = (f0 + 1) % clip.frameCount;
            float u = fPos - (int) fPos;
            if (clip.hasHipsPos) {
                int h0 = f0 * 3, h1 = f1 * 3;
                final float invH = 1f / 1000f;
                targetHipsTx = (clip.hips[h0] + (clip.hips[h1] - clip.hips[h0]) * u) * invH;
                targetHipsTy = (clip.hips[h0 + 1] + (clip.hips[h1 + 1] - clip.hips[h0 + 1]) * u) * invH;
                targetHipsTz = (clip.hips[h0 + 2] + (clip.hips[h1 + 2] - clip.hips[h0 + 2]) * u) * invH;
            }
            int qBase0 = f0 * 96, qBase1 = f1 * 96;
            final float invQ = 1f / 32767f;
            for (int bi = 0; bi < 22 && bi < bodyBoneCount; bi++) {
                int i0 = qBase0 + bi * 4, i1 = qBase1 + bi * 4;
                float ax = clip.quats[i0] * invQ, ay = clip.quats[i0 + 1] * invQ;
                float az = clip.quats[i0 + 2] * invQ, aw = clip.quats[i0 + 3] * invQ;
                float bx = clip.quats[i1] * invQ, by = clip.quats[i1 + 1] * invQ;
                float bz = clip.quats[i1 + 2] * invQ, bw = clip.quats[i1 + 3] * invQ;
                if (ax * bx + ay * by + az * bz + aw * bw < 0f) {
                    bx = -bx; by = -by; bz = -bz; bw = -bw;
                }
                float qx = ax + (bx - ax) * u, qy = ay + (by - ay) * u;
                float qz = az + (bz - az) * u, qw = aw + (bw - aw) * u;
                float n = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
                int o = bi * 4;
                if (n > 1e-6f) {
                    float invN = 1f / n;
                    tgtBodyQ[o] = qx * invN; tgtBodyQ[o + 1] = qy * invN;
                    tgtBodyQ[o + 2] = qz * invN; tgtBodyQ[o + 3] = qw * invN;
                } else {
                    tgtBodyQ[o] = 0f; tgtBodyQ[o + 1] = 0f; tgtBodyQ[o + 2] = 0f; tgtBodyQ[o + 3] = 1f;
                }
            }
        }

        float poseLerp = 1f - (float) Math.exp((usingClip ? -16.0f : -7.5f) * dt);
        float handLerp = 1f - (float) Math.exp(-11.0f * dt);
        float morphLerp = 1f - (float) Math.exp(-9.5f * dt);

        for (int i = 0; i < curRot.length; i++) curRot[i] += (tgtRot[i] - curRot[i]) * poseLerp;
        for (int i = 0; i < bodyBoneCount; i++) nlerpQ(curBodyQ, tgtBodyQ, i * 4, poseLerp);
        for (int i = 1; i < lHandBoneCount; i++) nlerpQ(lHandCurQ, lHandTgtQ, i * 4, handLerp);
        for (int i = 1; i < rHandBoneCount; i++) nlerpQ(rHandCurQ, rHandTgtQ, i * 4, handLerp);

        hipsTx += (targetHipsTx - hipsTx) * poseLerp;
        hipsTy += (targetHipsTy - hipsTy) * poseLerp;
        hipsTz += (targetHipsTz - hipsTz) * poseLerp;
        for (int i = 0; i < curMorph.length; i++) curMorph[i] += (tgtMorph[i] - curMorph[i]) * morphLerp;

        tapBounce *= (float) Math.exp(-7.0f * dt);
        if (tapBounce < 0.001f) tapBounce = 0f;
        landSettle *= (float) Math.exp(-5.4f * dt);
        if (landSettle < 0.001f) landSettle = 0f;
        float landDip = (float) Math.sin(landSettle * 3.14159265f * 1.35f) * landSettle;
        float impDecay = (float) Math.exp(-5.0f * dt);
        impulseX *= impDecay; impulseY *= impDecay;

        boolean sleepy = curPose.equals("nap") || curPose.equals("doze");
        boolean rigidPose = curPose.equals("tshape") || curPose.equals("ashape");
        float energy = rigidPose ? 0.12f : (sleepy ? 0.42f : energyMult);
        float breathRate = sleepy ? 1.15f : 1.85f;
        float breath = (float) Math.sin(time * breathRate);
        float breathSlow = (float) Math.sin(time * (breathRate * 0.47f) + 0.8f);
        float sway = (float) Math.sin(time * 0.92f);
        float sway2 = (float) Math.sin(time * 0.57f + 1.3f);
        float tapJump = (float) Math.sin(tapBounce * 3.14159265f) * 0.035f;

        boolean isKbdPeek = curPose.equals("kbd_peek");
        boolean loungingPose = curPose.equals("lounge") || curPose.startsWith("ledge");
        float mocapSwayScale = (usingClip || sleepy || loungingPose) ? 0.0f : 1.0f;
        float hTx = hipsTx + sway * (isKbdPeek ? 0.0028f : 0.011f) * energy * mocapSwayScale;
        float hTy = hipsTy + breath * (isKbdPeek ? 0.0018f : 0.0042f) * energy * mocapSwayScale + tapJump - landDip * (isKbdPeek ? 0.022f : 0.045f);
        float hTz = hipsTz + breathSlow * (isKbdPeek ? 0.0015f : 0.003f) * energy * mocapSwayScale;
        float kbdDecay = (float) Math.exp(-13.0f * dt);
        kbdTapL *= kbdDecay; if (kbdTapL < 0.002f) kbdTapL = 0f;
        kbdTapR *= kbdDecay; if (kbdTapR < 0.002f) kbdTapR = 0f;

        // Zero additive offsets for procedural layer
        for (int i = 0; i < frameRot.length; i++) frameRot[i] = 0f;
        for (int i = 0; i < preRot.length; i++) preRot[i] = 0f;

        if (usingClip) {
            // Preserve pure motion-captured silhouette; layer only subtle eye/head gaze + tap bounce!
            addRot(B_HEAD, gazeY * 0.09f * gazeStrength - tapBounce * 0.04f,
                gazeX * 0.14f * gazeStrength, -gazeX * 0.03f * gazeStrength);
            addRot(B_SPINE, -tapBounce * 0.03f, 0f, 0f);
        } else if (sleepy) {
            // Realistic 4.8s asymmetric human sleep breath (1.63s inhale -> 2.40s exhale -> 0.77s pause)!
            float cyc = (time % 4.8f) / 4.8f;
            float sb;
            if (cyc < 0.34f) {
                float u = cyc / 0.34f;
                sb = 0.5f - 0.5f * (float) Math.cos(u * 3.14159265f);
            } else if (cyc < 0.84f) {
                float u = (cyc - 0.34f) / 0.50f;
                sb = 0.5f + 0.5f * (float) Math.cos(u * 3.14159265f);
            } else {
                sb = 0f;
            }
            float nestle = (float) Math.sin(time * 0.58f + 0.6f) * 0.024f;
            float deepDrop = (float) Math.sin(time * 0.29f) * 0.014f;
            hTy += sb * 0.0045f - tapBounce * 0.012f;
            addRot(B_HIPS, sb * 0.005f, 0f, nestle * 0.25f);
            addRot(B_SPINE, -sb * 0.024f + deepDrop * 0.4f, nestle * 0.20f, 0f);
            addRot(B_CHEST, -sb * 0.036f, nestle * 0.22f, nestle * 0.18f);
            addRot(B_UPPER_CHEST, -sb * 0.028f, 0f, 0f);
            addRot(B_NECK, -sb * 0.012f + deepDrop * 0.35f, nestle * 0.30f, nestle * 0.25f);
            addRot(B_HEAD, -sb * 0.016f + deepDrop * 0.45f, nestle * 0.55f, nestle * 0.70f);
            setMorphTarget(M_BLINK, 1f);
            setMorphTarget(M_RELAXED, 0.28f + sb * 0.08f);
            setMorphTarget(M_HAPPY, 0.14f);
            setMorphTarget(M_OH, Math.max(0f, (sb - 0.48f) * 0.20f));
        } else if (loungingPose) {
            // Lazy 3D ledge idle: slow breath + pendulum swinging dangling arm/hand + playful arched foot swing!
            float br = (float) Math.sin(time * 1.45f);
            float handSw = (float) Math.sin(time * 1.85f) * 0.16f;
            float handLag = (float) Math.sin(time * 1.85f - 0.65f) * 0.24f;
            float archSw = (float) Math.sin(time * 1.55f + 0.4f) * 0.20f;
            float straightSw = (float) Math.sin(time * 1.15f + 1.8f) * 0.10f;
            addRot(B_SPINE, -br * 0.018f, 0f, 0f);
            addRot(B_CHEST, -br * 0.025f, 0f, 0f);
            addRot(B_HEAD, br * 0.014f, (float) Math.sin(time * 0.72f) * 0.08f, (float) Math.sin(time * 0.55f) * 0.05f);
            // Pendulum swing in parent space (rz sweeps hanging arm cleanly left<->right across the border!)
            addPreRot(B_R_UPPER_ARM, 0f, handSw * 0.35f, handSw);
            addPreRot(B_R_LOWER_ARM, 0f, handLag * 0.35f, handLag * 0.9f);
            addPreRot(B_R_HAND, 0f, 0f, handLag * 1.15f);
            addPreRot(B_L_LOWER_LEG, 0f, 0f, archSw);
            addPreRot(B_L_FOOT, 0f, 0f, -archSw * 0.7f);
            addPreRot(B_R_FOOT, straightSw, 0f, 0f);
        } else {
        addRot(B_HIPS, breathSlow * 0.012f * energy + landDip * 0.05f, sway2 * 0.045f * energy, sway * 0.022f * energy);
        addRot(B_SPINE, breath * 0.018f * energy - tapBounce * 0.06f + landDip * 0.07f, -sway2 * 0.025f * energy, -sway * 0.018f * energy);
        addRot(B_CHEST, breath * 0.024f * energy, -sway2 * 0.02f * energy, -sway * 0.016f * energy);
        addRot(B_UPPER_CHEST, breath * 0.018f * energy, sway * 0.015f * energy, 0f);
        addRot(B_NECK, -breath * 0.012f * energy, sway2 * 0.03f * energy, sway * 0.014f * energy);
        float headYawDrift = (float) Math.sin(time * 0.63f + 0.5f) * 0.055f * energy;
        float headTiltDrift = (float) Math.sin(time * 0.48f + 1.9f) * 0.042f * energy;
        float headPitchDrift = -breath * 0.018f * energy + (float) Math.sin(time * 0.71f) * 0.022f * energy;
        addRot(B_HEAD, headPitchDrift + gazeY * 0.14f * gazeStrength, headYawDrift + gazeX * 0.22f * gazeStrength, headTiltDrift - gazeX * 0.06f * gazeStrength);
        if (landSettle > 0.002f && !useQuatBodyPose) {
            float k = Math.max(0f, landDip);
            addRot(B_L_UPPER_LEG, -k * 0.16f, 0f, 0f);
            addRot(B_L_LOWER_LEG, k * 0.30f, 0f, 0f);
            addRot(B_R_UPPER_LEG, -k * 0.16f, 0f, 0f);
            addRot(B_R_LOWER_LEG, k * 0.30f, 0f, 0f);
            addPreRot(B_L_UPPER_ARM, 0f, 0f, k * 0.10f);
            addPreRot(B_R_UPPER_ARM, 0f, 0f, -k * 0.10f);
        }

        if (!useQuatBodyPose) {
            addPreRot(B_L_SHOULDER, 0f, 0f, breath * 0.026f * energy);
            addPreRot(B_R_SHOULDER, 0f, 0f, -breath * 0.026f * energy);
            float armSwingL = (float) Math.sin(time * 1.18f) * 0.048f * energy;
            float armSwingR = (float) Math.sin(time * 1.18f + 2.95f) * 0.044f * energy;
            float wristL = (float) Math.sin(time * 1.18f - 0.85f) * 0.085f * energy;
            float wristR = (float) Math.sin(time * 1.18f + 2.10f) * 0.080f * energy;
            boolean isWave = curPose.equals("wave") || curPose.equals("wave2") || curPose.equals("peek")
                || curPose.equals("strip") || curPose.startsWith("ledge");
            if (isWave) {
                float waveOsc = (float) Math.sin(time * 6.8f);
                float waveHand = (float) Math.sin(time * 6.8f - 0.55f);
                addRot(B_L_UPPER_ARM, 0f, 0f, waveOsc * 0.06f);
                addRot(B_L_LOWER_ARM, 0f, 0.05f * waveOsc, waveOsc * 0.24f);
                addRot(B_L_HAND, waveHand * 0.07f, 0.14f * waveHand, waveHand * 0.22f);
            } else if (!curPose.equals("peace")) {
                // Parent/rest-axis additive: hanging arms swing forward/back instead of twisting around local X!
                addPreRot(B_L_UPPER_ARM, armSwingL, breath * 0.012f * energy, breath * 0.028f * energy + tapBounce * 0.16f);
                addPreRot(B_L_LOWER_ARM, 0f, -(Math.abs(armSwingL) * 0.35f + breath * 0.014f * energy), 0f);
                addPreRot(B_L_HAND, 0f, -wristL * 0.28f, 0f);
            }
            addPreRot(B_R_UPPER_ARM, armSwingR, -breath * 0.012f * energy, -breath * 0.028f * energy - tapBounce * 0.12f);
            addPreRot(B_R_LOWER_ARM, 0f, Math.abs(armSwingR) * 0.35f + breath * 0.014f * energy, 0f);
            addPreRot(B_R_HAND, 0f, wristR * 0.28f, 0f);

            if (curPose.equals("fly")) {
                // Gliding wing wobble in chest/parent space: gentle up/down flap + forward/back sweep
                // (bone-local X here is the outstretched arm axis, so local Rx would only twist the sleeve!).
                float glide = (float) Math.sin(time * 4.2f);
                addPreRot(B_L_UPPER_ARM, 0f, glide * 0.10f, glide * 0.11f);
                addPreRot(B_R_UPPER_ARM, 0f, -glide * 0.10f, -glide * 0.11f);
                addPreRot(B_L_LOWER_ARM, 0f, -glide * 0.10f, glide * 0.08f);
                addPreRot(B_R_LOWER_ARM, 0f, glide * 0.10f, -glide * 0.08f);
                addPreRot(B_L_HAND, 0f, -glide * 0.10f, glide * 0.10f);
                addPreRot(B_R_HAND, 0f, glide * 0.10f, -glide * 0.10f);
                addRot(B_L_LOWER_LEG, glide * 0.12f, 0f, 0f);
                addRot(B_R_LOWER_LEG, -glide * 0.10f, 0f, 0f);
            } else if (curPose.equals("dance")) {
                float beat = (float) Math.sin(time * 5.2f);
                hTy += Math.abs(beat) * 0.015f;
                addRot(B_HIPS, 0f, beat * 0.12f, beat * 0.08f);
                // Alternating arm wave in parent space (ry sweeps forward/back, rz raises/lowers).
                addPreRot(B_L_UPPER_ARM, beat * 0.08f, -beat * 0.14f, beat * 0.20f);
                addPreRot(B_R_UPPER_ARM, beat * 0.08f, beat * 0.14f, beat * 0.20f);
                addPreRot(B_L_LOWER_ARM, 0f, -beat * 0.20f, beat * 0.16f);
                addPreRot(B_R_LOWER_ARM, 0f, beat * 0.20f, -beat * 0.16f);
                addPreRot(B_L_HAND, 0f, -beat * 0.14f, beat * 0.12f);
                addPreRot(B_R_HAND, 0f, beat * 0.14f, -beat * 0.12f);
            } else if (curPose.equals("walk")) {
                float step = time * 4.4f * (0.85f + 0.15f * energyMult);
                float s = (float) Math.sin(step), c = (float) Math.cos(step);
                hTy += Math.abs(s) * 0.018f * energy;
                addRot(B_HIPS, 0.02f, s * 0.13f, s * 0.045f);
                addRot(B_SPINE, 0.02f, -s * 0.10f, -s * 0.03f);
                addRot(B_CHEST, 0f, -s * 0.08f, 0f);
                addRot(B_HEAD, c * 0.02f, s * 0.05f, 0f);
                addRot(B_L_UPPER_LEG, -s * 0.28f, 0f, 0.025f);
                addRot(B_L_LOWER_LEG, Math.max(0f, c) * 0.42f, 0f, 0f);
                addRot(B_L_FOOT, -Math.max(0f, c) * 0.20f + s * 0.07f, 0f, 0f);
                addRot(B_R_UPPER_LEG, s * 0.28f, 0f, -0.025f);
                addRot(B_R_LOWER_LEG, Math.max(0f, -c) * 0.42f, 0f, 0f);
                addRot(B_R_FOOT, -Math.max(0f, -c) * 0.20f - s * 0.07f, 0f, 0f);
                // True sagittal arm swing in chest/parent space (opposite the lead leg!):
                // s>0 -> left leg forward; left arm swings back, right arm swings forward.
                float swing = s * 0.28f * (0.86f + 0.14f * energyMult);
                addPreRot(B_L_UPPER_ARM, swing, 0f, 0f);
                addPreRot(B_R_UPPER_ARM, -swing, 0f, 0f);
                // Natural elbow flexion peaks on the forward swing (hinge about carried Y -> lateral axis).
                float bendL = 0.20f + Math.max(0f, -s) * 0.42f + Math.max(0f, -c) * 0.06f;
                float bendR = 0.20f + Math.max(0f, s) * 0.42f + Math.max(0f, c) * 0.06f;
                addPreRot(B_L_LOWER_ARM, 0f, -bendL, 0f);
                addPreRot(B_R_LOWER_ARM, 0f, bendR, 0f);
                // Subtle counter-wrist lag trailing the arm swing (relaxed, never floppy).
                float wristLag = c * 0.14f;
                addPreRot(B_L_HAND, 0f, -wristLag, -0.03f * s);
                addPreRot(B_R_HAND, 0f, -wristLag, -0.03f * s);
                // Relaxed finger cascade breathing gently with the stride (zero allocations!).
                float curlL = 0.035f * (0.5f + 0.5f * s), curlR = 0.035f * (0.5f - 0.5f * s);
                setHandCurl(true, 0.20f + curlL, 0.22f + curlL, 0.34f + curlL, 0.44f + curlL, 0.52f + curlL);
                setHandCurl(false, 0.20f + curlR, 0.22f + curlR, 0.34f + curlR, 0.44f + curlR, 0.52f + curlR);
            } else if (curPose.equals("rumba")) {
                float beat = time * 3.1f * (0.85f + 0.15f * energyMult);
                float sx = (float) Math.sin(beat), s2 = (float) Math.sin(beat * 2f), cx = (float) Math.cos(beat);
                hTx += sx * 0.036f * energy; hTy += Math.abs(cx) * 0.014f * energy;
                addRot(B_HIPS, 0.03f, s2 * 0.16f, sx * 0.12f);
                addRot(B_SPINE, -0.02f, -s2 * 0.12f, -sx * 0.10f);
                addRot(B_CHEST, 0f, -sx * 0.12f, -sx * 0.08f);
                addRot(B_HEAD, cx * 0.04f, sx * 0.10f, -sx * 0.09f);
                // Latin arm styling in parent/rest axes: alternating raises (rz) + forward/back styling (ry).
                // (Previously local Rx on the lowered upper arm only twisted the sleeve, stalling the arms.)
                addPreRot(B_L_UPPER_ARM, sx * 0.10f, -cx * 0.14f, cx * 0.20f);
                addPreRot(B_L_LOWER_ARM, 0f, -(0.10f + sx * 0.18f), sx * 0.16f);
                addPreRot(B_L_HAND, 0f, -cx * 0.20f, sx * 0.16f);
                addPreRot(B_R_UPPER_ARM, sx * 0.10f, cx * 0.14f, cx * 0.20f);
                addPreRot(B_R_LOWER_ARM, 0f, 0.10f + sx * 0.18f, sx * 0.16f);
                addPreRot(B_R_HAND, 0f, cx * 0.20f, sx * 0.16f);
                addRot(B_L_UPPER_LEG, -sx * 0.08f, 0f, 0.03f - sx * 0.05f);
                addRot(B_L_LOWER_LEG, Math.max(0f, sx) * 0.22f, 0f, 0f);
                addRot(B_R_UPPER_LEG, sx * 0.08f, 0f, -0.03f - sx * 0.05f);
                addRot(B_R_LOWER_LEG, Math.max(0f, -sx) * 0.22f, 0f, 0f);
            } else if (curPose.equals("hiphop")) {
                float beat = time * 6.4f * (0.85f + 0.15f * energyMult);
                float bounce = (float) Math.sin(beat), half = (float) Math.sin(beat * 0.5f), dip = Math.max(0f, bounce);
                hTx += half * 0.028f * energy; hTy -= dip * 0.032f * energy;
                addRot(B_HIPS, dip * 0.06f, half * 0.14f, half * 0.07f);
                addRot(B_SPINE, dip * 0.09f, -half * 0.10f, -half * 0.05f);
                addRot(B_CHEST, bounce * 0.08f, half * 0.12f, 0f);
                addRot(B_HEAD, dip * 0.16f, half * 0.10f, half * 0.12f);
                addRot(B_L_SHOULDER, 0f, 0f, -dip * 0.12f);
                addRot(B_R_SHOULDER, 0f, 0f, dip * 0.12f);
                // Bounce groove in parent space: both arms drive back/forward with the sway (preRx),
                // dip on the bounce (preRz), forearms pump fists up toward the chest (preRy hinge).
                addPreRot(B_L_UPPER_ARM, half * 0.20f, 0f, -bounce * 0.18f);
                addPreRot(B_L_LOWER_ARM, 0f, -(0.10f + bounce * 0.26f) + half * 0.10f, bounce * 0.12f);
                addPreRot(B_L_HAND, 0f, -bounce * 0.16f, half * 0.08f);
                addPreRot(B_R_UPPER_ARM, half * 0.20f, 0f, bounce * 0.18f);
                addPreRot(B_R_LOWER_ARM, 0f, 0.10f + bounce * 0.26f - half * 0.10f, -bounce * 0.12f);
                addPreRot(B_R_HAND, 0f, bounce * 0.16f, -half * 0.08f);
                addRot(B_L_UPPER_LEG, -dip * 0.18f, 0f, 0.045f + half * 0.03f);
                addRot(B_L_LOWER_LEG, dip * 0.34f, 0f, 0f);
                addRot(B_R_UPPER_LEG, -dip * 0.18f, 0f, -0.045f + half * 0.03f);
                addRot(B_R_LOWER_LEG, dip * 0.34f, 0f, 0f);
            }
            addRot(B_L_UPPER_LEG, -breath * 0.015f * energy, 0f, -sway * 0.018f * energy);
            addRot(B_R_UPPER_LEG, -breath * 0.015f * energy, 0f, -sway * 0.018f * energy);
        }
        } // end !usingClip

        // Dedicated live drivers for quaternion-posed typing & kbd_peek (true +X downward keystroke press!)
        if (!usingClip && curPose.equals("typing")) {
            float k = time * 11.5f * (0.85f + 0.15f * energyMult);
            float tapL = Math.max(0f, (float) Math.sin(k));
            float tapR = Math.max(0f, (float) Math.sin(k + 3.14159265f));
            float look = (float) Math.sin(time * 2.4f);
            addRot(B_HEAD, 0.04f * (tapL + tapR), look * 0.10f, -look * 0.05f);
            addPreRot(B_L_LOWER_ARM, tapL * 0.05f, 0f, 0f);
            addPreRot(B_L_HAND, tapL * 0.14f, 0f, 0f);
            addPreRot(B_R_LOWER_ARM, tapR * 0.05f, 0f, 0f);
            addPreRot(B_R_HAND, tapR * 0.14f, 0f, 0f);
            float sL = -1f, sR = 1f;
            for (int fi = 0; fi < 4; fi++) {
                float fL = Math.max(0f, (float) Math.sin(k + fi * 1.15f)) * 0.36f + 0.24f;
                float fR = Math.max(0f, (float) Math.sin(k + 1.8f + fi * 1.15f)) * 0.36f + 0.24f;
                int b = (4 + fi * 3) * 4;
                eulerXYZToQuatAt(0f, 0f, sL * fL * 0.78f, lHandTgtQ, b);
                eulerXYZToQuatAt(0f, 0f, sL * fL * 0.96f, lHandTgtQ, b + 4);
                eulerXYZToQuatAt(0f, 0f, sR * fR * 0.78f, rHandTgtQ, b);
                eulerXYZToQuatAt(0f, 0f, sR * fR * 0.96f, rHandTgtQ, b + 4);
            }
        } else if (!usingClip && curPose.equals("kbd_peek")) {
            float pressL = kbdTapL;
            float pressR = kbdTapR;
            boolean recentlyTyped = (time - kbdLastTapTime) < 1.8f;
            float peekBend = 0f, lookSide = 0f, laughBack = 0f, giggle = 0f;
            if (!recentlyTyped) {
                float cyc = time % 8.2f;
                if (cyc >= 2.0f && cyc < 2.65f) {
                    float u = (cyc - 2.0f) / 0.65f;
                    peekBend = (float) Math.sin(u * 1.5707963f);
                    lookSide = (float) Math.sin(u * 3.14159265f) * 0.14f;
                } else if (cyc >= 2.65f && cyc < 3.45f) {
                    peekBend = 1.0f;
                    lookSide = (float) Math.sin((cyc - 2.65f) * 4.5f) * 0.18f;
                } else if (cyc >= 3.45f && cyc < 4.45f) {
                    float u = (cyc - 3.45f) / 1.0f;
                    float arch = (float) Math.sin(u * 3.14159265f);
                    peekBend = Math.max(0f, 1.0f - u * 3.2f);
                    laughBack = arch;
                    giggle = arch * (0.55f + 0.45f * Math.abs((float) Math.sin(cyc * 18.0f)));
                }
            }
            kbdPeekLaughAmt = laughBack;
            float bias = (pressL - pressR);
            float headBend = (recentlyTyped ? 0.08f : 0f) + peekBend * 0.18f - laughBack * 0.22f;
            addRot(B_SPINE, 0f, lookSide * 0.22f, -giggle * 0.020f);
            addRot(B_CHEST, giggle * 0.025f, lookSide * 0.22f, giggle * 0.020f);
            addRot(B_NECK, headBend * 0.45f, lookSide * 0.35f, 0f);
            addRot(B_HEAD,
                0.04f + headBend * 0.75f + (pressL + pressR) * 0.03f,
                bias * 0.12f + lookSide * 0.75f + sway * 0.03f,
                -bias * 0.05f + peekBend * 0.09f - laughBack * 0.06f);
            if (recentlyTyped) {
                setMorphTarget(M_HAPPY, 0.68f); setMorphTarget(M_SURPRISED, 0f); setMorphTarget(M_AA, (pressL + pressR) * 0.16f);
            } else if (laughBack > 0.05f) {
                setMorphTarget(M_HAPPY, 0.42f + laughBack * 0.58f); setMorphTarget(M_SURPRISED, 0f); setMorphTarget(M_AA, giggle * 0.52f);
            } else if (peekBend > 0.25f) {
                setMorphTarget(M_HAPPY, 0.30f); setMorphTarget(M_SURPRISED, peekBend * 0.42f); setMorphTarget(M_AA, 0f);
            } else {
                setMorphTarget(M_HAPPY, 0.42f); setMorphTarget(M_SURPRISED, 0f); setMorphTarget(M_AA, 0f);
            }
            // True downward keystroke press around world +X (zero sideways wrist twist!).
            addPreRot(B_L_LOWER_ARM, pressL * 0.09f, 0f, 0f);
            addPreRot(B_R_LOWER_ARM, pressR * 0.09f, 0f, 0f);
            addPreRot(B_L_HAND, pressL * 0.20f, 0f, 0f);
            addPreRot(B_R_HAND, pressR * 0.20f, 0f, 0f);
            float sL = -1f, sR = 1f;
            for (int fi = 0; fi < 4; fi++) {
                float cL = 0.44f + fi * 0.05f + kbdTapL * (fi < 2 ? 0.38f : 0.16f);
                float cR = 0.44f + fi * 0.05f + kbdTapR * (fi < 2 ? 0.38f : 0.16f);
                int b = (4 + fi * 3) * 4;
                eulerXYZToQuatAt(0f, 0f, sL * cL * 0.72f, lHandTgtQ, b);
                eulerXYZToQuatAt(0f, 0f, sL * cL * 0.95f, lHandTgtQ, b + 4);
                eulerXYZToQuatAt(0f, 0f, sL * cL * 0.65f, lHandTgtQ, b + 8);
                eulerXYZToQuatAt(0f, 0f, sR * cR * 0.72f, rHandTgtQ, b);
                eulerXYZToQuatAt(0f, 0f, sR * cR * 0.95f, rHandTgtQ, b + 4);
                eulerXYZToQuatAt(0f, 0f, sR * cR * 0.65f, rHandTgtQ, b + 8);
            }
        }

        // Update shirt/skirt hem springs AND follow upper-leg swing so thighs NEVER poke through fabric!
        float hemForce = clamp(sway * 0.6f + yawVelInput * 0.16f + impulseX * 0.7f, -1.6f, 1.6f);
        hemLV += (-34f * hemLA - 5.2f * hemLV + hemForce * 2.0f) * dt;
        hemLA = clamp(hemLA + hemLV * dt, -0.14f, 0.14f);
        hemRV += (-34f * hemRA - 5.2f * hemRV + hemForce * 1.9f) * dt;
        hemRA = clamp(hemRA + hemRV * dt, -0.14f, 0.14f);
        // Track actual leg angles (both quat base pose and live frameRot swing) + slight outward flare!
        float lLegX = frameRot[B_L_UPPER_LEG * 3] + curRot[B_L_UPPER_LEG * 3];
        float lLegZ = frameRot[B_L_UPPER_LEG * 3 + 2] + curRot[B_L_UPPER_LEG * 3 + 2];
        float rLegX = frameRot[B_R_UPPER_LEG * 3] + curRot[B_R_UPPER_LEG * 3];
        float rLegZ = frameRot[B_R_UPPER_LEG * 3 + 2] + curRot[B_R_UPPER_LEG * 3 + 2];
        if (useQuatBodyPose || usingClip) {
            lLegX = curBodyQ[B_L_UPPER_LEG * 4] * 2f; lLegZ = curBodyQ[B_L_UPPER_LEG * 4 + 2] * 2f;
            rLegX = curBodyQ[B_R_UPPER_LEG * 4] * 2f; rLegZ = curBodyQ[B_R_UPPER_LEG * 4 + 2] * 2f;
        }
        float hemLX = lLegX * 0.85f - Math.max(0f, -lLegX) * 0.18f - 0.03f;
        float hemRX = rLegX * 0.85f - Math.max(0f, -rLegX) * 0.18f - 0.03f;
        float hemLZ = Math.max(0f, lLegZ) * 0.90f + 0.05f + hemLA * 0.45f;
        float hemRZ = Math.min(0f, rLegZ) * 0.90f - 0.05f + hemRA * 0.45f;
        // Write direct target into B_L_HEM / B_R_HEM (zero double-adding with curBodyQ!)
        eulerXYZToQuatAt(hemLX, 0f, hemLZ, curBodyQ, B_L_HEM * 4);
        eulerXYZToQuatAt(hemRX, 0f, hemRZ, curBodyQ, B_R_HEM * 4);
        frameRot[B_L_HEM * 3] = Math.abs(yawVelInput) * 0.015f;
        frameRot[B_L_HEM * 3 + 1] = 0f; frameRot[B_L_HEM * 3 + 2] = 0f;
        frameRot[B_R_HEM * 3] = Math.abs(yawVelInput) * 0.015f;
        frameRot[B_R_HEM * 3 + 1] = 0f; frameRot[B_R_HEM * 3 + 2] = 0f;

        // 3. Body Quaternion Forward Kinematics
        //    localQ = preRotQ(parent/rest-axis additive) * curBodyQ(blended base pose) * frameRotQ(bone-local additive)
        //    walk arm swing / elbow hinge / wrist lag MUST live in preRot: after an arm is lowered by Rz(-1.24),
        //    its local X runs down the arm, so bone-local X would twist instead of swing forward/back!
        for (int i = 0; i < bodyBoneCount; i++) {
            int p = bodyParent[i], r = i * 3, qi = i * 4;
            eulerXYZToQuat(frameRot[r], frameRot[r + 1], frameRot[r + 2], bodyTmpQ);
            mulQ(curBodyQ, qi, bodyTmpQ, 0, handTmpQ, 0);
            if (preRot[r] != 0f || preRot[r + 1] != 0f || preRot[r + 2] != 0f) {
                eulerXYZToQuat(preRot[r], preRot[r + 1], preRot[r + 2], bodyPreQ);
                mulQ(bodyPreQ, 0, handTmpQ, 0, handTmpQ, 0);
            }
            if (p < 0) {
                copyQ(handTmpQ, 0, bodyQuat, qi);
                bodyWorld[r] = bodyRestPos[r] + hTx;
                bodyWorld[r + 1] = bodyRestPos[r + 1] + hTy;
                bodyWorld[r + 2] = bodyRestPos[r + 2] + hTz;
            } else {
                int pq = p * 4;
                mulQ(bodyQuat, pq, handTmpQ, 0, bodyQuat, qi);
                float dx = bodyRestPos[r] - bodyRestPos[p * 3];
                float dy = bodyRestPos[r + 1] - bodyRestPos[p * 3 + 1];
                float dz = bodyRestPos[r + 2] - bodyRestPos[p * 3 + 2];
                rotVecQ(bodyQuat, pq, dx, dy, dz, bodyWorld, r);
                bodyWorld[r] += bodyWorld[p * 3];
                bodyWorld[r + 1] += bodyWorld[p * 3 + 1];
                bodyWorld[r + 2] += bodyWorld[p * 3 + 2];
            }
        }
        packMat3x4(bodyBoneCount, bodyQuat, bodyWorld, bodyRestPos, bodyBonesBuf);

        // 3b. Left & Right Hand 16-bone Quaternion Forward Kinematics (rooted at EXACT B_L_HAND / B_R_HAND -> 0 seam!)
        updateHandFK(B_L_HAND, lHandBoneCount, lHandParent, lHandRestPos, lHandCurQ, lHandWorldQ, lHandWorldPos, lHandBonesBuf);
        updateHandFK(B_R_HAND, rHandBoneCount, rHandParent, rHandRestPos, rHandCurQ, rHandWorldQ, rHandWorldPos, rHandBonesBuf);

        // 4. Face Bones (Head + rotatable L/R Eyes)
        copyQ(bodyQuat, B_HEAD * 4, faceQuat, 0);
        faceWorld[0] = bodyWorld[B_HEAD * 3]; faceWorld[1] = bodyWorld[B_HEAD * 3 + 1]; faceWorld[2] = bodyWorld[B_HEAD * 3 + 2];
        float sacX = (float) Math.sin(time * 0.77f) * 0.025f, sacY = (float) Math.sin(time * 1.31f + 0.7f) * 0.015f;
        float eyeYaw = clamp(sacX + gazeX * 0.14f * gazeStrength, -0.18f, 0.18f);
        float eyePitch = clamp(sacY + gazeY * 0.09f * gazeStrength, -0.12f, 0.12f);
        eulerXYZToQuat(eyePitch, eyeYaw, 0f, faceTmpQ);
        for (int i = 1; i < faceBoneCount; i++) {
            int r = i * 3;
            mulQ(faceQuat, 0, faceTmpQ, 0, faceQuat, i * 4);
            rotVecQ(faceQuat, 0, faceRestPos[r] - faceRestPos[0], faceRestPos[r + 1] - faceRestPos[1], faceRestPos[r + 2] - faceRestPos[2], faceWorld, r);
            faceWorld[r] += faceWorld[0]; faceWorld[r + 1] += faceWorld[1]; faceWorld[r + 2] += faceWorld[2];
        }
        packMat3x4(faceBoneCount, faceQuat, faceWorld, faceRestPos, faceBonesBuf);

        // 5. Hair 12-Strand Two-Link Spring-Damper Physics
        float hx = bodyWorld[B_HEAD * 3], hy = bodyWorld[B_HEAD * 3 + 1], hz = bodyWorld[B_HEAD * 3 + 2];
        float hYaw = frameRot[B_HEAD * 3 + 1], hRoll = frameRot[B_HEAD * 3 + 2];
        float headAx = 0f, headAy = 0f, headYawVel = 0f, headRollVel = 0f;
        if (!firstUpdate && dt > 1e-4f) {
            headAx = clamp((hx - prevHeadX) / dt, -2.5f, 2.5f);
            headAy = clamp((hy - prevHeadY) / dt, -2.5f, 2.5f);
            headYawVel = clamp((hYaw - prevHeadYaw) / dt, -5f, 5f);
            headRollVel = clamp((hRoll - prevHeadRoll) / dt, -5f, 5f);
        }
        firstUpdate = false;
        prevHeadX = hx; prevHeadY = hy; prevHeadZ = hz; prevHeadYaw = hYaw; prevHeadRoll = hRoll;
        copyQ(bodyQuat, B_HEAD * 4, hairQuat, 0);
        hairWorld[0] = hx; hairWorld[1] = hy; hairWorld[2] = hz;
        float breezeX = (float) Math.sin(time * 1.45f) * 0.032f, breezeZ = (float) Math.cos(time * 1.12f + 0.6f) * 0.042f;
        float spinLag = clamp(-yawVelInput * 0.085f, -0.45f, 0.45f), spinFlare = clamp(Math.abs(yawVelInput) * 0.05f, 0f, 0.25f);
        for (int i = 1; i < hairBoneCount; i++) {
            int p = hairParent[i], r = i * 3;
            boolean tip = hairIsTip[i] != 0;
            float strandPhase = (hairStrand[i] & 0xFF) * 0.58f;
            float localBreezeX = breezeX + (float) Math.sin(time * 1.85f + strandPhase) * (tip ? 0.048f : 0.022f);
            float localBreezeZ = breezeZ + (float) Math.cos(time * 1.55f + strandPhase) * (tip ? 0.055f : 0.026f);
            float k = (28f + hairStiff[i] * 55f) * (tip ? 0.62f : 1f);
            float d = 4.2f + hairDrag[i] * 8.0f;
            float relZ = hairRestPos[r + 2] - hairRestPos[2], relX = hairRestPos[r] - hairRestPos[0];
            float driveX = -headAy * 0.25f + localBreezeX - impulseY * 0.45f + (relZ >= 0 ? -spinFlare : spinFlare) * 0.6f;
            float driveZ = -headAx * 0.48f - headRollVel * 0.14f - headYawVel * 0.08f + spinLag + localBreezeZ - impulseX * 0.55f + (relX >= 0 ? spinFlare : -spinFlare);
            float maxAng = tip ? 0.44f : 0.28f;
            hairVx[i] += ((driveX - hairAx[i]) * k - hairVx[i] * d) * dt;
            hairVz[i] += ((driveZ - hairAz[i]) * k - hairVz[i] * d) * dt;
            hairAx[i] = clamp(hairAx[i] + hairVx[i] * dt, -maxAng, maxAng);
            hairAz[i] = clamp(hairAz[i] + hairVz[i] * dt, -maxAng, maxAng);
            eulerXYZToQuat(hairAx[i], 0f, hairAz[i], hairTmpQ);
            mulQ(hairQuat, p * 4, hairTmpQ, 0, hairQuat, i * 4);
            rotVecQ(hairQuat, p * 4, hairRestPos[r] - hairRestPos[p * 3], hairRestPos[r + 1] - hairRestPos[p * 3 + 1], hairRestPos[r + 2] - hairRestPos[p * 3 + 2], hairWorld, r);
            hairWorld[r] += hairWorld[p * 3]; hairWorld[r + 1] += hairWorld[p * 3 + 1]; hairWorld[r + 2] += hairWorld[p * 3 + 2];
        }
        packMat3x4(hairBoneCount, hairQuat, hairWorld, hairRestPos, hairBonesBuf);

        // 6. Auto-blink + 5-vowel lip-sync (aa / ih / ou / ee / oh!)
        if (speakRemaining > 0f) { speakRemaining = Math.max(0f, speakRemaining - dt); speakClock += dt; }
        float autoBlink = updateBlink(dt);
        if (sleepy || curPose.equals("blink") || curPose.equals("wink") || curPose.equals("wink_waist")) autoBlink = 0f;
        updateFaceMorphs(autoBlink);
    }

    private void updateHandFK(int bodyHandBone, int count, short[] parent, float[] restPos,
                              float[] localQ, float[] worldQ, float[] worldPos, FloatBuffer dst) {
        copyQ(bodyQuat, bodyHandBone * 4, worldQ, 0);
        worldPos[0] = bodyWorld[bodyHandBone * 3];
        worldPos[1] = bodyWorld[bodyHandBone * 3 + 1];
        worldPos[2] = bodyWorld[bodyHandBone * 3 + 2];
        for (int i = 1; i < count; i++) {
            int p = parent[i], r = i * 3, qi = i * 4, pq = p * 4;
            mulQ(worldQ, pq, localQ, qi, worldQ, qi);
            rotVecQ(worldQ, pq, restPos[r] - restPos[p * 3], restPos[r + 1] - restPos[p * 3 + 1], restPos[r + 2] - restPos[p * 3 + 2], worldPos, r);
            worldPos[r] += worldPos[p * 3];
            worldPos[r + 1] += worldPos[p * 3 + 1];
            worldPos[r + 2] += worldPos[p * 3 + 2];
        }
        packMat3x4(count, worldQ, worldPos, restPos, dst);
    }

    private float updateBlink(float dt) {
        if (blinkPhase < 0f) {
            blinkTimer -= dt;
            if (blinkTimer <= 0f) { blinkPhase = 0f; blinkDouble = nextRand() < 0.22f; blinkTimer = 2.6f + nextRand() * 2.8f; }
            return 0f;
        }
        blinkPhase += dt;
        float dur = blinkDouble ? 0.34f : 0.17f;
        if (blinkPhase >= dur) { blinkPhase = -1f; return 0f; }
        float t = blinkPhase > 0.17f ? (blinkPhase - 0.17f) : blinkPhase;
        if (t < 0.055f) return t / 0.055f;
        if (t < 0.075f) return 1f;
        return clamp(1f - (t - 0.075f) / 0.095f, 0f, 1f);
    }

    private float morphWithLipSync(int i, float autoBlink) {
        float w = curMorph[i];
        if (i == M_BLINK) w = Math.max(w, autoBlink);
        if (lipSyncEnabled && speakRemaining > 0.01f && !curPose.equals("nap") && !curPose.equals("doze")) {
            // Full 5-vowel syllable cycle: aa -> ih -> ou -> ee -> oh (~7.5 syllables/sec)
            float t = speakClock * 7.5f;
            int syl = (((int) t + Math.abs(speakSeed)) % 5);
            float frac = t - (float) Math.floor(t);
            float env = (float) Math.sin(frac * 3.14159265f);
            float amp = env * env * Math.min(1f, speakRemaining * 3.0f) * 0.72f;
            if (i == M_AA && syl == 0) w = Math.max(w, amp);
            else if (i == M_IH && syl == 1) w = Math.max(w, amp * 0.85f);
            else if (i == M_OU && syl == 2) w = Math.max(w, amp * 0.80f);
            else if (i == M_EE && syl == 3) w = Math.max(w, amp * 0.85f);
            else if (i == M_OH && syl == 4) w = Math.max(w, amp * 0.85f);
        }
        return w;
    }

    private void updateFaceMorphs(float autoBlink) {
        boolean changed = false;
        for (int i = 0; i < curMorph.length; i++) {
            float w = morphWithLipSync(i, autoBlink);
            if (Math.abs(w - appliedMorph[i]) > 0.002f) { changed = true; break; }
        }
        if (!changed) return;
        System.arraycopy(faceMesh.basePos, 0, workFacePos, 0, workFacePos.length);
        float s = morphScale;
        for (int i = 0; i < morphs.length; i++) {
            float w = morphWithLipSync(i, autoBlink);
            appliedMorph[i] = w;
            if (w <= 0.002f) continue;
            MorphData md = morphs[i];
            float ws = w * s;
            for (int k = 0; k < md.count; k++) {
                int vi = (md.vIdx[k] & 0xFFFF) * 3;
                workFacePos[vi] += md.dx[k] * ws;
                workFacePos[vi + 1] += md.dy[k] * ws;
                workFacePos[vi + 2] += md.dz[k] * ws;
            }
        }
        facePosFloatView.position(0);
        facePosFloatView.put(workFacePos);
        facePosFloatView.position(0);
        facePosBuf.position(0);
        facePosDirty = true;
    }

    private void addRot(int bone, float rx, float ry, float rz) {
        int o = bone * 3;
        frameRot[o] += rx; frameRot[o + 1] += ry; frameRot[o + 2] += rz;
    }

    /** Additive rotation in parent/rest-aligned axes (pre-multiplied onto the base pose). */
    private void addPreRot(int bone, float rx, float ry, float rz) {
        int o = bone * 3;
        preRot[o] += rx; preRot[o + 1] += ry; preRot[o + 2] += rz;
    }

    private static void nlerpQ(float[] cur, float[] tgt, int o, float t) {
        float ax = cur[o], ay = cur[o + 1], az = cur[o + 2], aw = cur[o + 3];
        float bx = tgt[o], by = tgt[o + 1], bz = tgt[o + 2], bw = tgt[o + 3];
        float dot = ax * bx + ay * by + az * bz + aw * bw;
        if (dot < 0f) { bx = -bx; by = -by; bz = -bz; bw = -bw; }
        float x = ax + (bx - ax) * t, y = ay + (by - ay) * t, z = az + (bz - az) * t, w = aw + (bw - aw) * t;
        float inv = 1f / (float) Math.sqrt(x * x + y * y + z * z + w * w);
        cur[o] = x * inv; cur[o + 1] = y * inv; cur[o + 2] = z * inv; cur[o + 3] = w * inv;
    }

    private static void eulerXYZToQuat(float rx, float ry, float rz, float[] out) {
        eulerXYZToQuatAt(rx, ry, rz, out, 0);
    }

    private static void eulerXYZToQuatAt(float rx, float ry, float rz, float[] out, int o) {
        float hx = rx * 0.5f, hy = ry * 0.5f, hz = rz * 0.5f;
        float cx = (float) Math.cos(hx), sx = (float) Math.sin(hx);
        float cy = (float) Math.cos(hy), sy = (float) Math.sin(hy);
        float cz = (float) Math.cos(hz), sz = (float) Math.sin(hz);
        out[o] = sx * cy * cz + cx * sy * sz;
        out[o + 1] = cx * sy * cz - sx * cy * sz;
        out[o + 2] = cx * cy * sz + sx * sy * cz;
        out[o + 3] = cx * cy * cz - sx * sy * sz;
    }

    private static void copyQ(float[] src, int so, float[] dst, int doff) {
        dst[doff] = src[so]; dst[doff + 1] = src[so + 1]; dst[doff + 2] = src[so + 2]; dst[doff + 3] = src[so + 3];
    }

    private static void mulQ(float[] a, int ao, float[] b, int bo, float[] out, int oo) {
        float ax = a[ao], ay = a[ao + 1], az = a[ao + 2], aw = a[ao + 3];
        float bx = b[bo], by = b[bo + 1], bz = b[bo + 2], bw = b[bo + 3];
        out[oo] = aw * bx + ax * bw + ay * bz - az * by;
        out[oo + 1] = aw * by - ax * bz + ay * bw + az * bx;
        out[oo + 2] = aw * bz + ax * by - ay * bx + az * bw;
        out[oo + 3] = aw * bw - ax * bx - ay * by - az * bz;
    }

    private static void rotVecQ(float[] q, int qo, float vx, float vy, float vz, float[] out, int oo) {
        float qx = q[qo], qy = q[qo + 1], qz = q[qo + 2], qw = q[qo + 3];
        float tx = 2f * (qy * vz - qz * vy), ty = 2f * (qz * vx - qx * vz), tz = 2f * (qx * vy - qy * vx);
        out[oo] = vx + qw * tx + (qy * tz - qz * ty);
        out[oo + 1] = vy + qw * ty + (qz * tx - qx * tz);
        out[oo + 2] = vz + qw * tz + (qx * ty - qy * tx);
    }

    private static void packMat3x4(int count, float[] quat, float[] worldPos, float[] restPos, FloatBuffer dst) {
        dst.position(0);
        for (int i = 0; i < count; i++) {
            int q = i * 4, r = i * 3;
            float x = quat[q], y = quat[q + 1], z = quat[q + 2], w = quat[q + 3];
            float x2 = x + x, y2 = y + y, z2 = z + z;
            float xx = x * x2, xy = x * y2, xz = x * z2;
            float yy = y * y2, yz = y * z2, zz = z * z2;
            float wx = w * x2, wy = w * y2, wz = w * z2;
            float m00 = 1f - (yy + zz), m01 = xy - wz,        m02 = xz + wy;
            float m10 = xy + wz,        m11 = 1f - (xx + zz), m12 = yz - wx;
            float m20 = xz - wy,        m21 = yz + wx,        m22 = 1f - (xx + yy);
            float px = restPos[r], py = restPos[r + 1], pz = restPos[r + 2];
            dst.put(m00).put(m01).put(m02).put(worldPos[r] - (m00 * px + m01 * py + m02 * pz));
            dst.put(m10).put(m11).put(m12).put(worldPos[r + 1] - (m10 * px + m11 * py + m12 * pz));
            dst.put(m20).put(m21).put(m22).put(worldPos[r + 2] - (m20 * px + m21 * py + m22 * pz));
        }
        dst.position(0);
    }

    private float nextRand() {
        rng = rng * 1664525 + 1013904223;
        return ((rng >>> 8) & 0xFFFF) / 65536f;
    }
    private static float clamp(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
