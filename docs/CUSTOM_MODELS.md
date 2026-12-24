# Adding & Swapping Custom VRM Models

Perch supports **both VRM 1.0 and VRM 0.x** humanoid avatars using the offline Node.js exporters in `app/render-3d/`.

## Prerequisites
Install the exporter dependencies locally (not committed to git):
```bash
npm install three @pixiv/three-vrm pngjs jpeg-js
```

## Starter Sample Models
- **VRM 1.0 (`companion.vrm`):** `VRM1_Constraint_Twist_Sample.vrm` from [pixiv/three-vrm](https://github.com/pixiv/three-vrm/blob/dev/packages/three-vrm/examples/models/VRM1_Constraint_Twist_Sample.vrm)
- **VRM 0.x (`AvatarSample_A.vrm`):** Official VRoid Studio sample from VRoid Hub

## Exporting a Character to `P3D2`
```bash
# Export VRM 1.0 sample (with shorts-hem leg tracking fix)
node app/render-3d/export-p3d.mjs

# Export VRM 0.x VRoid model (rotates -Z -> +Z, strips invisible alpha=0 skirt tris, 4-band hair)
node app/render-3d/export-avatar-a.mjs

# Render 6 custom 3D keyboard-peek typing frames (idle, blink, type_l, type_r, happy, curious)
node app/render-3d/render-kbd-peek.mjs path/to/model.vrm companion
node app/render-3d/render-kbd-peek.mjs path/to/model.vrm avatar_a
```

## Notes for Your Own VRM
1. **Bone names:** Standard VRoid `J_Bip_*` bones map automatically (including all 30 finger phalanges). Non-VRoid skeletons can remap via `mapBodyJoint()`.
2. **Thigh/skirt weights:** Map any `J_Aim_L/R_UpperLeg` skirt/shorts helper joints `1.0` to `L/R_UpperLeg` so legs never poke through fabric during dances.
3. **Alpha-masked outfits:** `PerchGlShaders.java` handles cutout alpha (`< 0.35`) in both shading and outline passes. Stripping fully transparent triangles at export time saves significant mobile GPU fill rate.
4. **Hair UVs:** VRoid hair wraps horizontally (`U > 1.0`). Keep hair textures separate (`GL_REPEAT` on `U`, `GL_CLAMP_TO_EDGE` on `V`); stack multiple hair materials vertically as done in `avatar_a_hair.png`.
