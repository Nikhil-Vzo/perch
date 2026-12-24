# Roadmap & Future Work

Community contributions are welcome on any item below!

## Shipped in v3.7 / v3.7.1
- [x] **Matching Top-Strip Portraits (`v3.7`):** 16 cel-shaded `240×240` bust frames (`8` per character) driving a fluid 30 fps `PerchStrip` with double-blinks, caption-synced lip-sync, breathing bob, head sway, and `0.0%` CPU pause when hidden.
- [x] **Parent-Space Walk Arms & OWNverse `Standing` Pose (`v3.7`–`v3.7.1`):** Fixed lowered-arm axis twisting via `preRot[]`, balanced stride/elbow kinematics, added landing cushion, widened cardigan/waist clearance (`±1.18 rad`), and adopted exact `Standing.json` / `A-shape.json` quaternions.

## Near-Term (v3.8)
- [ ] **`.p3a` Motion-Capture Animation Player:** Offline baker converting user-supplied free Mixamo `.fbx` or `.vrma` clips (`Walking`, `Rumba`, `Hip-Hop`, `Idle`) into tiny SLERP quaternion tracks.
- [ ] **In-App Character Preview Carousel:** Live miniature preview card when switching avatars in Pose & Animation Studio.

## Mid-Term (v4.0)
- [ ] **On-Device `.vrm` Loader:** Select any local `.vrm` file from Android Storage and parse/export it directly without a PC.
- [ ] **Shareable Reaction Pack JSON Format:** Community packs for study buddies, coding coaches, Pomodoro timers, and multiple languages.
- [ ] **Real-Time 3D Keyboard Companion:** Optional tiny EGL overlay driven directly by `PerchGlRig` `"typing"` state synced to WPM and combo streaks.
- [ ] **More Open-Source Starter Avatars:** Curated CC0 / VRM 1.0 gallery with zero-clipping checks.

## Long-Term
- [ ] **Android Gradle Wrapper Support:** Keep fast SDK-only `build.ps1` alongside standard Gradle/CI APK builds.
- [ ] **Tablet / Foldable / Desk-Clock Mode:** Horizontal landscape scenes, Pomodoro widgets, and ambient night-stand clock.
- [ ] **Voice / TTS Integration (Optional Offline):** Pair Android's offline TTS engine with Perch's 5-vowel lip-sync (`aa/ih/ou/ee/oh`).
