# Third-Party Notices & 3D Asset Attribution

Perch's source code is licensed under the [MIT License](LICENSE). Bundled 3D runtime assets (`.p3d`, texture atlases, and pre-rendered typing/portrait PNGs) are derived from the following upstream sample models and remain subject to their respective upstream terms:

## 1. `VRM1_Constraint_Twist_Sample` ("Default — Cream Tee")
- **Author / Copyright:** `(c) 2022 pixiv Inc.`
- **Version:** `v1.0.1`
- **Source:** https://github.com/pixiv/three-vrm/blob/dev/packages/three-vrm/examples/models/VRM1_Constraint_Twist_Sample.vrm
- **License:** VRM Public License 1.0 — https://vrm.dev/licenses/1.0/
- **Permissions from VRM metadata:** `allowRedistribution: true`, `modification: allowModificationRedistribution`, `commercialUsage: corporation`, `allowAntisocialOrHateUsage: false`.
- **Derived runtime files:** `app/assets/perch3d/perch.p3d`, `atlas.png`, `hair.png`, `app/assets/kbd_companion_*.png`, `app/assets/home/*.png`, and portrait strip PNGs.

## 2. `AvatarSample_A` ("AvatarSample A — Cardigan")
- **Author:** `VRoid` (pixiv Inc. VRoid Studio official sample model)
- **Source:** Official VRoid Studio / VRoid Hub sample distribution
- **Permissions from VRM metadata:** `allowedUserName: Everyone`, `commercialUssageName: Allow`, `violentUssageName: Allow`, `sexualUssageName: Allow` (please verify upstream VRoid Hub terms before commercial redistribution of modified assets).
- **Derived runtime files:** `app/assets/perch3d/avatar_a.p3d`, `avatar_a_atlas.png`, `avatar_a_hair.png`, and `app/assets/kbd_avatar_a_*.png`.

## 3. Offline Exporter Toolchain
- `three` (MIT) and `@pixiv/three-vrm` (MIT)
- `pngjs` (MIT) and `jpeg-js` (BSD-3-Clause)
*(Not bundled in this repository; install locally if re-running exporters.)*
