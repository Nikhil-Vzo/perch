# OWNverse VRM Viewer Analysis (`https://vrm-viewer.ownverse.world/`)

Inspected live on 2026-12-24 with `shared/companion.vrm` (`VRM1_Constraint_Twist_Sample` v1.0.1, pixiv Inc.) uploaded.

## How the Site Achieves Clean Hands, Poses, Expressions & Animations
1. **3D Engine:** Three.js `r153` + `@pixiv/three-vrm` (`VRMLoaderPlugin` + `GLTFLoader`) + `FBXLoader`.
2. **Full 55-Bone Humanoid Rig (ALL 30 Individual Finger Bones!):**
   - Uses **unit quaternions `[x, y, z, w]`** per bone (not coarse Euler approximations).
   - Core/Head/Eyes (`9`): `hips`, `spine`, `chest`, `upperChest`, `neck`, `head`, `jaw`, `leftEye`, `rightEye`.
   - Arms (`8`): `left/right` × `Shoulder`, `UpperArm`, `LowerArm`, `Hand`.
   - **Left Hand Fingers (`15`):** `Thumb/Index/Middle/Ring/Little` × `Proximal/Intermediate/Distal`.
   - **Right Hand Fingers (`15`):** `Thumb/Index/Middle/Ring/Little` × `Proximal/Intermediate/Distal`.
   - Legs/Feet (`8`): `left/right` × `UpperLeg`, `LowerLeg`, `Foot`, `Toes`.
   - *(Why Perch 3.3 hands looked stiff/weird: `export-p3d.mjs` merged `Middle + Ring + Little` into ONE single `L_Fingers` / `R_Fingers` bone — only 6 finger bones instead of 30 — and used approximate Euler angles!)*
3. **Poses (`Posing` tab):**
   - Built-ins: `T-shape`, `A-shape`, `Standing`, `Double Peace`.
   - Stored as **JSON quaternion snapshots**: `{ name, code, vrmVersion, data: { <boneName>: { rotation: [x,y,z,w] } } }`.
   - Supports `IK` (wrist/foot translation gizmos) and `FK` (joint rotation spheres) + custom `.json` upload/download.
4. **Animations (`Animations` tab):**
   - Built-ins: `walking`, `rumba`, `hip_hop` — real Mixamo-style **`.fbx` motion-capture files** retargeted to VRM humanoid bones (`mixamorigHips -> hips`, `mixamorigSpine -> spine`, `mixamorigSpine1 -> chest`, `mixamorigSpine2 -> upperChest`, etc.).
   - Also supports custom `.fbx` / `.glb` upload. *(Note: raw `.fbx` files are NOT scraped from OWNverse; we support clean open-source `.vrma` or user-provided Mixamo `.fbx` clips via a local baker script.)*
5. **Expressions (`18` presets):**
   - `aa`, `angry`, `blink`, `blinkLeft`, `blinkRight`, `ee`, `happy`, `ih`, `lookDown`, `lookLeft`, `lookRight`, `lookUp`, `neutral`, `oh`, `ou`, `relaxed`, `sad`, `surprised`.
   - *(Perch 3.3 had 11 morphs — missing `ih` and `ou` for full 5-vowel lip-sync!)*
6. **Shape Keys (`14` mesh groups × `57` keys = `0..56`):**
   - `Face_1..Face_7` + `Face_1(erase)..Face_7(erase)`.
7. **Spring Bones (`5` chains with `DragForce`, `GravityPower`, `Hit Radius`, `Stiffness`, `Gravity Dir`):**
   - `J_Roll_L_UpperLeg`, `J_Roll_R_UpperLeg`, `J_Aim_L_TopsUpperArm`, `J_Aim_R_TopsUpperArm`, `J_Bip_C_Head` (47 bones).

## Our Implementation Plan for Perch 3.4 (Strict GLES 2.0, Zero ABI Risk)
1. **Split `Left Hand` & `Right Hand` out of `BODY` in `export-p3d.mjs` (`P3D2`):**
   - `BODY`: `24` core bones (`72 vec4` uniforms < `128` ES 2.0 min!)
   - `L_HAND`: `16` bones (`L_Hand` + all **15** left finger bones = `48 vec4` uniforms)
   - `R_HAND`: `16` bones (`R_Hand` + all **15** right finger bones = `48 vec4` uniforms)
   - Total: **56 articulated bones** (exact same finger fidelity as OWNverse!) with zero wrist seam gap and strict GLES 2.0 compatibility.
2. **Add `ih` and `ou` morphs** -> full **5-vowel lip-sync (`aa`, `ih`, `ou`, `ee`, `oh`)**.
3. **Switch `PerchGlRig.java` to exact Quaternion poses (`[x,y,z,w]`)** for `Double Peace`, `Standing`, `A-Shape`, `T-Shape`, etc., plus support **`.p3a` keyframed quaternion animation clips** (SLERP playback) so user-supplied Mixamo `.fbx` / Shapeweld `.vrma` clips drop straight in!
4. Keep **all** Perch 3.3 features (clean Home swipes, horizontal-locked 3D Home rotate, pre-app drawer `0%` pause, Lockscreen swipe-up fix, Hermes 2.6, WhatsApp/Telegram/typing/threat awareness).

## Live Adoption Status (Updated Perch 3.7.1 — 2026-12-25)
- **`P3D2` 56-bone rig & 5-vowel lip-sync:** Shipped in Perch 3.4 (all 30 individual finger phalanges, `aa/ih/ou/ee/oh`).
- **`Double_Peace.json`:** Shipped in Perch 3.4, stance refined in 3.5.
- **Parent-space `preRot[]` walk/dance arms & elbow hinges:** Shipped in Perch 3.7 (`preRotQ * curBodyQ * frameRotQ` — OpenCode + Gemini polish).
- **`Standing.json` & `A-shape.json`:** Converted to VRM 1.0 (`negXZ`) and shipped in **Perch 3.7.1** (`applyStandingExact()` with all 30 finger phalanges, positive backward knee bend, and cardigan waist clearance; `A-shape` updated to `±0.88 rad` arms & `±0.085 rad` shoulders).
