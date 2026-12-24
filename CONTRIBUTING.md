# Contributing to Perch

Thank you for helping make Perch even smoother and more alive!

## Ways to Contribute
- **Bug reports & device compatibility:** Tell us your Android version, SoC/GPU, RAM, and launcher.
- **New poses & dances:** Submit unit-quaternion poses in `app/render-3d/PerchGlRig.java`.
- **VRM exporter improvements:** Help support non-VRoid skeletons, VRM 1.0 spring-bone colliders, or `.vrma` mocap baking.
- **Reaction packs:** Add fun, friendly lines to `app/assets/reactions.json`.
- **Docs & translations:** Improve guides or add new languages.

## Before Opening a Pull Request
1. Run all **18,081 offline unit tests**:
   ```powershell
   cd app
   .\test.ps1
   ```
2. Keep Perch **strictly GLES 2.0 compatible** (`<= 30` bones per mesh palette, zero native `.so` libraries).
3. Respect the **privacy contract** — never add `INTERNET` permission, analytics, or logging of typed text or message bodies.
4. Never commit `.p12`/`.jks`/`.pass` keystores, raw `.vrm`/`.fbx` binaries, or personal device logs.
