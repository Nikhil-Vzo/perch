# Architecture Deep Dive — Perch v3.5

Perch runs real-time **3D cel-shaded anime characters** on budget Android hardware (tested on **Realme C2 / RMX1941**: MediaTek Helio P22, **PowerVR GE8320**, **2 GB RAM**, Android 9) in **pure Java + OpenGL ES 2.0** — zero native `.so` libraries, zero Unity/Godot runtime, and zero `INTERNET` permission.

## 1. The `P3D2` Binary Format
To guarantee strict GLES 2.0 compatibility (`GL_MAX_VERTEX_UNIFORM_VECTORS >= 128`), Perch replaces a single large skeleton with **5 partitioned palettes** (each `<= 25` bones = `<= 75 vec4` mat3x4 uniforms):

| Mesh Group | Bones | Vertex Uniforms | Notes |
| :--- | :---: | :---: | :--- |
| `BODY` | `24` | `72 vec4` | Hips, Spine, Chest, UpperChest, Neck, Head, Arms, Legs, Toes, `L_Hem`/`R_Hem` |
| `L_HAND` | `16` | `48 vec4` | Rooted at exact `B_L_HAND` world matrix + **all 15 left finger phalanges** (0 wrist seam!) |
| `R_HAND` | `16` | `48 vec4` | Rooted at exact `B_R_HAND` world matrix + **all 15 right finger phalanges** (0 wrist seam!) |
| `FACE` | `3` | `9 vec4` | Head + rotatable Eyes + **13 sparse morph targets** (5 vowels: `aa`, `ih`, `ou`, `ee`, `oh`) |
| `HAIR` | `14–25` | `42–75 vec4` | Head + 2-link spring-damper chains (breeze, drag impulse, spin flare) |

Each mesh stores static vertex attributes (`normal3`, `outlineNormal3`, `uv2`, `joints4u8`, `weights4u8` = 40 bytes/vert) separately from `pos3f` so expression/lip-sync updates re-upload **only** the small dynamic `FACE` position VBO.

## 2. Key Technical Fixes Solved in Perch 3.5
- **Shorts / Skirt Leg-Clipping Fix:** VRoid's `Bottoms_01_CLOTH` outer thigh hem is weighted `0.95–1.0` to `J_Aim_L/R_UpperLeg`. Mapping it to `1.0 L/R_UpperLeg` (instead of blending 35% with `Hips`) eliminates clipping at any hip angle. Additionally, `B_L_HEM` / `B_R_HEM` track swinging thighs dynamically with outward flare.
- **VRM 0.x Orientation & Alpha Cutout:** `AvatarSample_A.vrm` (VRM 0.x) faces `-Z` and uses `alphaMode=MASK` to carve ruffle shorts and lace out of a full-length skirt template mesh. `export-avatar-a.mjs` rotates positions/normals/morph deltas `180°` around Y (`x=-x, z=-z`), strips **1,976 fully transparent (`alpha < 32`) phantom triangles** (`Y min: -0.055 → -0.001`), and `PerchGlShaders.java` applies `if (tex.a < 0.35) discard;` with un-premultiplied RGB in both `CHAR_FS` and `OUTLINE_FS`.
- **Zero-GC Frame Loop:** All matrices, quaternion scratch buffers, particle arrays, and `FloatBuffer`s are pre-allocated once per scene.
- **0.0% Idle CPU:** `Main$HomeWall` pauses its `GLThread` completely when obscured by apps, screen off, or inside ColorOS's app drawer (`launcher_slid_slip_enable_state`). Adaptive `60 / 30 fps` pacing drops frame rate during calm idle and snaps to `60 fps` on drag/fling/dance/speech.
- **Horizontal-Locked Home Rotate:** Drags with strong horizontal bias rotate Perch with inertial momentum and hair whip; vertical swipes pass straight through to the launcher/notification shade.

## 3. Bundled Character Comparison
| Character | Source Spec | Tris | Disk (`.p3d` + textures) | PSS RAM |
| :--- | :--- | :---: | :---: | :---: |
| Default (Cream Tee) | VRM 1.0 | `29,240` | `1,892 KB` | `~45 MB` |
| AvatarSample A (Cardigan) | VRM 0.x | `22,878` | `1,761 KB` | `~42 MB` |
