# Changelog

## v3.12.0 (2026-12-25)

- **Complete glassmorphic Companion Studio UI renovation (PerchStudioUi.java):** Replaced the single scrolling list with 4 connected screens and a persistent glowing bottom navigation bar (Home, Studio, Perch, More).
- **Home screen:** Full-bleed dreamy violet-lavender bokeh backdrop (ssets/ui/bg_home.jpg), shared live 3D TextureView hero stage cycling charming signature poses (Wink + Waist, Double Peace, Hands on Waist — never Walk), floating speech bubble, Online status pill, two gradient shortcut cards, and Quick Actions row.
- **Pose & Animation Studio:** Dedicated live 3D stage with concentric halo backdrop, Default / AvatarSample A headshot thumbnails, Zoom / Full camera toggle, quick-pose right rail, and frosted bottom sheet separated into Poses, Dances, and Auto tabs with live Apply to Home & Lock button.
- **Perch & More screens:** Cozy dusk bedroom Location preview thumbnail, Try a Pose 3×2 grid + extra expressions row, vivid #7D59FF custom StateListDrawable toggle switches, Curved S-Wave / Straight border-shape pill selector, character customization cards, and offline permission status badges.
- **24 solid Material VectorDrawable icons & R.java build step:** Added es/drawable/ic_*.xml and generated R.java via apt package -f -m -J build/gen in uild.ps1.
- **Two new signature poses (PerchGlRig.java):** Added wink_waist (playful wink with bright open eye, upright left Peace sign, right hand on waist) and waist (double hands on waist).
- **Verified on RMX1941:** 18,089 unit checks passed, zero logcat errors, APK 4,955,691 B (sha256: 3a63054af84e744b2d3868e4268b5b71700c6959261117ed2b92b4c99df52eaa).

## v3.10.3 (2026-12-25) — Wide-Shoulder Everyday Walk (OWNverse-Matched Posture)
- **Replaced hunched Mixamo `catwalkWalking.vrma` with a clean, symmetrical, wide-shoulder everyday walk (`render-3d/bake-vrma.mjs` → `assets/anims/walk.p3a`):**
  - Inspected OWNverse VRM Viewer (`vrm-viewer.ownverse.world`) and discovered `catwalkWalking.vrma` pinched both clavicles forward/downward (`L_Sh yaw=-16..-10°, roll=-11..-8°`; `R_Sh yaw=+2..+18°, roll=+2..+11°`) with asymmetric arms.
  - Replaced with a 100% original symmetrical `1.05 s` loop (`22` frames, `4.3 KB`) featuring **level squared shoulders (`[0,0,0,1]`)**, **wide natural arm clearance (`±24°` abduction, zero cardigan clipping)**, **opposite arm/leg swing with forward elbow bend**, **`0°` straight relaxed wrists**, **parallel uncrossed stride lanes**, and **calm, level head & subtle waist sway**.
  - APK shrunk slightly to **`4,756,968` B (`4.54 MB`)**.

## v3.10.2 (2026-12-25) — Non-Crossing Clap & Stabilized Upright Walk
- **Fixed crossing hands in `Clap` (`render-3d/bake-vrma.mjs`, `assets/anims/clap.p3a`):** Added an FK-driven minimum wrist-gap solver evaluated against the wider-armed `AvatarSample A` rig (`+Y`/`-Y` upper-arm opening in front of the chest). Eliminated hand overlap on both characters (`avatar_a`: `-0.154 m` → **`+0.085 m`**, `perch`: `-0.055 m` → **`+0.165 m`**, `minZ = +0.002 m`).
- **Stabilized upper-body sway in `Walk` (`render-3d/bake-vrma.mjs`, `assets/anims/walk.p3a`):** Kept waist/hips/legs fluid (`hips = 0.35`, `spine = 0.25`) while damping excess catwalk roll & sway across `chest`/`upperChest`/`neck`/`head` (`0.12` / `0.06`). Head lateral sway cut nearly in half (`7.6 cm` → **`4.1 cm`**), head tilt held within **`[-2.8°..+1.4°]`**.

## v3.10.1 (2026-12-25) — Straight-Wrist Anatomy Fix, Forward Typing Hands, Clean Walk & Border Shape Setting
- **Fixed backward `typing` & `kbd_peek` hands (`PerchGlRig.java`):** Replaced Euler hand angles that pointed fingers backward (`-Z`) and flipped palms upward with anatomically verified quaternion chains (**palms DOWN `-Y`, fingers FORWARD `+Z`, thumbs INWARD**, `H_twist = 0°–1°`). Fixed keystroke press axis from sideways Z-roll to true downward **`+X` pitch** and raised `kbd_peek` wrists (`y = 1.38 m`) so all 10 solid fingers rest directly on Gboard's toolbar bezel.
- **Fixed twisted `Double Peace` wrists (`PerchGlRig.java`):** Shifted the palm-forward rotation cleanly into natural shoulder roll + forearm supination instead of cranking the wrists (`79°/67°` → **`10°`**, `H_twist = 3°`), keeping upright V-signs right beside her cheeks.
- **Straightened wrists & fixed leg-crossing walk (`render-3d/bake-vrma.mjs`, `assets/anims/*.p3a`):**
  - Removed Mixamo's baked `35°–91°` non-T-pose rest wrist bends across all 8 `.p3a` clips (`walk`: **`0°`**, `rumba`: **`22°/15°`**, `hiphop`: **`22°/22°`**, `wave`: **`14°/24°`**, `happy_idle`: **`17°`**, `thinking`: **`16°/15°`**, `clap`: **`23°/28°`**, `relax`: **`28°`**).
  - Limited inward thigh crossover on `walk.p3a` (`-0.43/+0.35` → **`-0.10/+0.07`**) so she walks naturally forward instead of scissoring her legs.
  - Added gentle outward arm padding (`+0.09 rad`) on `hiphop.p3a` for puffy cardigan clearance.
- **New `Border shape` setting (`Main.java`, `PerchGlScene.java`, `PerchGlShaders.java`):** Choose between **`Curved S-Wave`** (default) and **`Straight`** live with zero restart, updating both the AI top bar (`StripBgView`) and the Home status-bar veil (`uWaveMode`).

## v3.10.0 (2026-12-25) — Real Motion-Captured `.vrma` Playback (`P3A1`)
- **Replaced procedural dance/walk sine-wave loops with real keyframed mocap playback (`PerchGlRig.java`, `PerchAssetCache.java`, `PerchGlScene.java`, `render-3d/bake-vrma.mjs`):**
  - Added compact binary **`P3A1`** format (`14 B` header + `198 B/frame`: `hipsDx/Dy/Dz` + `24 × 4 × int16` unit quaternions at `20 fps`, smoothly NLERP'd at `60 fps` with zero per-frame heap allocations).
  - Retargeted 8 motion-captured clips into `app/assets/anims/` (`117.7 KB` raw / `94 KB` compressed in APK — only `+98 KB` APK growth to `4,761,064` B / `4.54 MB`):
    - **`rumba.p3a`** (`2.33 s`, Latin hip sway & arm styling)
    - **`hiphop.p3a`** (`7.04 s`, wide bounce groove & arm swing-outs)
    - **`walk.p3a`** (`1.17 s`, seamless in-place runway catwalk with linear Z drift stripped)
    - **`wave.p3a`** (`4.71 s`, full-body friendly wave)
    - **`happy_idle.p3a`** (`2.92 s`, expressive upbeat idle)
    - **`thinking.p3a`** (`3.93 s`, MIT `VRMC_vrm_animation` v1.0)
    - **`clap.p3a`** (`3.93 s`, MIT `VRMC_vrm_animation` v1.0)
    - **`relax.p3a`** (`3.93 s`, MIT overhead stretch `VRMC_vrm_animation` v1.0)
  - Full-body `.p3a` clips play automatically on the Home & Lock screen (`!stripBustMode && !kbdPeekMode`), preserving exact top-bar bust framing and locked Gboard keyboard hands.
  - Preloaded in `PerchAssetCache` alongside both 3D rigs and textures (`730 ms` cold start on `RMX1941`).
  - Added **`Clap`** and **`Relax`** to Pose & Animation Studio (`Main.java` `HOME_POSES` / `EVENT_POSES`), verified live on `RMX1941` (`Rumba`, `Hip-Hop`, `Walk`, `Wave`, `Relax`, `Double Peace`).

## v3.9.11 (2026-12-25) — Deeper Curved S-Wave & Nav-Bar Color Bleed
- **AI top bar (`Main.java` `StripBgView`):** Deepened the asymmetric S-wave (`+18 px` cradle under Perch to `-24 px` lift across the status bar), bumped strip window height to `256 px`, strengthened the curved rim stroke (`2.2 px`), and added a `50 px` translucent pastel color bleed (`0x78` → `0x32` → `0x00`) flowing directly through the status/nav bar below.
- **Home screen (`PerchGlShaders.java`):** Deepened the matching S-wave veil amplitude (`0.018`) and bleed depth so the curved tint reads clearly across the top band into the Home sky.

## v3.9.10 (2026-12-25) — Curved S-Wave Top Bar & Home Status-Bar Bleed
- **AI top bar (`Main.java` `StripBgView`):** Replaced the flat horizontal bottom edge with a subtle asymmetric cubic-Bezier S-wave that dips gently under Perch's shoulders and lifts softly across the status bar, paired with an `18 px` translucent pastel color bleed fading into the bar below (window height `220 px`, zero per-frame shader cost via offscreen `Bitmap` cache).
- **Home screen (`PerchGlShaders.java`):** Replaced the straight horizontal status-bar veil with a matching curved S-wave veil bleeding softly into the pastel Home sky.

## v3.9.9 (2026-12-25) — Locked Hands During Peek-Laugh, Instant `PerchA11y` Keystrokes & New Race Lines
- **Locked keyboard hands (`PerchGlRig.java`):** Kept `B_SPINE` and `B_CHEST` pitch at `0` during idle peek/laugh so shoulders and hands never dip beneath Gboard — only `B_NECK` + `B_HEAD` bend forward to peek and back to laugh.
- **Instant real-typing trigger (`res/xml/perch_a11y.xml`):** Reduced `notificationTimeout` from `200 ms` to `20 ms` so real keystrokes (`TYPE_VIEW_TEXT_CHANGED`) drive alternating hand clanks immediately.
- **Updated typing-race dialogue (`PeekHandsView.java`, `assets/reactions.json`):** Replaced `"Race mode ON — chalo!"` with `"Mai tumse fast typing kar sakti hoon!"` and `"Dekhte hain kaun jeetega!"`.

## v3.9.8 (2026-12-25) — Hands Above Gboard Suggestion Bar, Real-Typing Crouch & Playful Race Lines
- **Extended `LIP_OVERLAP_PX` to `48 px` (`PeekHandsView.java`):** All 10 solid 3D fingers now reach cleanly onto Gboard's suggestion/toolbar bar (`PerchPaws` verified above `InputMethod` in WindowManager z-order), with compact fingertip contact shadows strictly inside `y >= rimY` and cached `lastKbLpY` eliminating redundant `updateViewLayout()` calls.
- **Typing-only crouch + fun race dialogue (`PerchGlRig.java`, `PeekHandsView.java`, `assets/reactions.json`):** Removed `"Kya likh rahe ho? Dikhao!"`, `"Java likh rahe ho? Badhiya!"`, and `"Ek DSA problem aur?"`. Added playful Hinglish typing-race lines (`"Mai bhi likhungi! Start!"`, `"Let's see kiski typing fast hai!"`, `"Speed test chalu hai!"`, `"Race mode ON — chalo!"`) triggered on real `PerchA11y` keystrokes alongside an active typing crouch and crisp hand clanks.

## v3.9.7 (2026-12-25) — Solid Hands, Peek-and-Laugh, Dialogue Follow & Real-Typing-Only Taps
- **Fixed black/transparent hand glitch (`PerchGlScene.java`, `PeekHandsView.java`):** Forced opaque `alpha=1.0` + `GL_CULL_FACE` (`GL_BACK`) on keyboard hands, added `depthMask(false)` + `polygonOffset` on outlines and skipped hand inverted-hull outlines inside `kbdPeekMode` so hollow wrist-cuff backfaces never bleed dark onto Gboard. Replaced HWUI `View.setAlpha()` fading with crisp solid visibility + `translationY` landing settle.
- **Dialogue travels WITH her (`PeekHandsView.java`, `Main.java`):** Added `KbdBubbleView` right above her head (leaving the top bar pure serene pastel sky while she's on the keyboard) and increased `LIP_OVERLAP_PX` to `34 px` so her curled fingers rest firmly ON Gboard's bezel.
- **Real-typing-only key presses + Peek → Look → Bend Back & Laugh (`PerchGlRig.java`):** Removed fake idle auto-drumming so her hands strike down strictly on real `PerchA11y` keystrokes. Added an adorable `8.2 s` idle cycle where she bends forward to peek, scans left/right, then leans back and laughs (`M_HAPPY` + giggling `M_AA`).
- **Upgraded flight (`FlyGlOverlay.java`):** Longer sweeping Bezier arc (`640 ms` down / `500 ms` up) with squash-and-stretch, luminous violet halo behind her body, and vivid twin violet/gold comet ribbons.

## v3.9.6 (2026-12-25) — Live 60 fps 3D Keyboard Companion & Top-Bar Flight (`4.45 MB` APK)
- **Replaced choppy 2D PNG swaps with a real live 60 fps 3D `TextureView` (`PeekHandsView.java` + `PerchGlRig` `kbd_peek` + `PerchGlScene` `kbdPeekMode`):** Torso, face, and lower hair clip razor-clean *behind* Gboard's top border via `glScissor`, while BOTH 30-finger articulated 3D hands reach unclipped *over* the rim with grounded contact shadows (`clipRect(0, rimY, w, h)`) and expanding pastel key-press ripples flush ON the keyboard lip. Zero idle CPU/VRAM (EGL context lives strictly while keyboard is open; instant warm start via `PerchAssetCache`).
- **Highly visible single-Perch top-bar ↔ keyboard flight (`FlyGlOverlay.java`, `Main.java`):** Opening the keyboard hides the top-bar portrait (zero duplicate clones!) and launches a sweeping Bezier S-arc (`580 ms` down / `460 ms` up) with vivid dual lavender/gold comet ribbon, mid-air scale pop, dual-character tightly cropped `fly_companion.png` / `fly_avatar_a.png` sprites, instant `meter` `OnLayoutChangeListener` response (~`16 ms`), and a spring landing bounce (`triggerLanding()`).
- **365 KB smaller APK (`4,662,210` B / `4.45 MB`):** Removed all 12 obsolete `kbd_*.png` frames and `home/fly.png`, and added `PerchKbdGL` + `PerchFlyGL` to `scripts/97-perch-perf.sh` (`cpu0-3`, `ni=-8`).

## v3.9.5 (2026-12-25) — Shared Preload Cache, Offscreen Strip Cache, AOT `speed` & Dynamic CPU/GPU Profile
- **Process-wide 3D preload cache (`PerchAssetCache.java`, `PerchGlRig.java`, `PerchGlScene.java`):** Preloads BOTH characters' immutable `.p3d` templates (shared read-only across `HomeWall` & `StripGlView` with per-instance `facePosBuf` and `.duplicate()` buffer reads) plus all 4 decoded texture `Bitmap`s on a low-priority `PerchPreload` thread (`307 ms` warm / `665 ms` cold). Eliminates disk I/O & PNG decode on EGL recreation and character swaps; drops inactive textures only on `TRIM_MEMORY_RUNNING_CRITICAL`.
- **Offscreen `StripBgView` cache + cached clock + adaptive HUD cadence (`Main.java`):** Pre-renders static gradient sky, feathered radial glow, rail, and drop shadow into one cached `ARGB_8888` `Bitmap`, caches `Rules.clock()` once per minute, and paces idle 2D bokeh/twinkles at `10 fps` (`100 ms`) with `30 fps` pop-in bursts (`33 ms`).
- **Urgent display GL priority (`Main.java`):** Raised both `PerchHomeGL` and `PerchStripGL` to `THREAD_PRIORITY_URGENT_DISPLAY` (`nice -8`), matching `RenderThread`.
- **Optional rooted MT6765 CPU/GPU profile (`scripts/97-perch-perf.sh`):** One-shot `cmd package compile -m speed` native ARM64 AOT compile, per-thread CPU affinity (`cpu0-3` 2.0 GHz + exact `ni=-8` for UI/GL/RenderThread; `cpu4-7` 1.5 GHz for GC/watch/preload), sticky `500 us` EAS migrate cost, and a dynamic thermal-safe PowerVR GE8320 + GED GPU profile (`500 MHz` boost / `smart=1` / `tb_margin=15` only while Perch 3D is active, dropping cleanly back to `400 MHz` idle). Verified on `RMX1941`: **`0.00%` jank (`0 / 254`), `6 / 6 / 6 / 7 ms` (p50/p90/p95/p99, down from `10 / 10 / 11 / 23 ms`), `0` missed vsyncs, `35°C` AP / `32°C` battery.**

## v3.9.4 (2026-12-25) — Feather-Soft Home Status Veil & Seamless AI Bar
- **Removed harsh Home status-bar contrast strip (`PerchGlShaders.java`):** Replaced the dark rose-mauve band (`y = 0.126..0.168`) and hairline rule with a feathered pastel lavender veil (`y = 0.112..0.205`, smooth fade-in/out) so the top notch area blends seamlessly into the Home sky.
- **Softened AI Bar (`PerchStrip`) bottom edge (`Main.java`):** Replaced the solid `3 px` purple rail and `8 px` dark drop shadow with a subtle `1.5 px` translucent tint (`0x55bca5de` day / `0x668c72b5` dark) and whisper-soft `6 px` shadow so the top bar melts into light and dark app headers without a hard border.

## v3.9.3 (2026-12-25) — Balanced Auto-Gesture Pacing
- Tuned top-bar 3D auto-gestures (`wave`, `peace`, `think`, `wink`, `doublepeace`) right to the sweet spot: **~1 in 2 new captions (`9.5 s` cooldown) or every `12–16 s` of active idle** (`4.5 s` initial delay, `2.7 s` hold).

## v3.9.2 (2026-12-25) — Calmer Auto-Gesture Pacing
- Tuned top-bar 3D auto-gestures (`wave`, `peace`, `think`, `wink`, `doublepeace`) from every `6.5 s` / every caption down to **~1 in 4 new captions or every `22–28 s` of active idle** (`12–16 s` initial delay, `2.4 s` hold). Explicit event/pose triggers stay instant.

## v3.9.1 (2026-12-25) — Matched 3D Top-Bar Scale, Hands Above Bubble & Playful Gestures
- **Matched `AvatarSample A` top-bar scale to `Default`:** Zoomed `AvatarSample A` (`camZ = 0.92 m`, `tgtY = hy + 0.036 m`) to match `Default (Cream Tee)` (`1.08 m`, `0.048 m`) crown-to-shoulder height inside the `200 px` strip.
- **Widened `StripGlView` (`380×198 px`) & moved above speech bubble:** Horizontal camera target shift pins head at `x ≈ 128 px` with `~250 px` unclipped room so raised 3D hands (`wave`, `peace`, `think`, `wink`, `doublepeace`) float **over** the speech bubble edge/tail without clipping.
- **Frequent playful 3D auto-gestures:** Cycles smoothly through `wave`, `peace`, `think`, `wink`, and `doublepeace` on new captions and active idle (never during `nap`).

## v3.9 (2026-12-25) — Real Live 3D Top Bar (`4.79 MB` APK)
- **Replaced 2D PNG swaps with a real live 3D OpenGL ES 2.0 `TextureView` (`StripGlView`):** Uses a 3-layer hardware-composited `FrameLayout` (`StripBgView` sky + `StripGlView` live `PerchGlRig` + `Stage.Panel` frosted speech bubble & vector doodles) inside the exact same `y = 0..200 px` budget.
- **Zero sudden snaps or choppy lip-sync:** Continuous NLERP pose damping (`7.5`), smooth morph blending (`9.5`), continuous 5-vowel sinusoidal lip-sync (`aa/ih/ou/ee/oh`), real 12-strand 3D hair springs, full 30-finger articulated hands, live 3/4 parallax sway, adaptive **60 fps** speech / **30 fps** idle pacing, and `0.0%` CPU pause when hidden.
- **652 KB smaller APK (`5.03 MB` / `4.79 MiB`):** Removed all `16` obsolete `strip_*.png` files from `assets/` and added `SurfaceTexture` support to `GlHost.java`.

## v3.8 (2026-12-25) — Seamless Peeking Top Bar (`0 px` Extra Height)
- **Replaced circular badge with seamless peeking companion:** Re-rendered `16` wider `300×220` angled 2× supersampled cel-shaded bust frames (`8` per character) whose shoulders bleed flush into the crisp `3 px` bottom rail inside the exact same `y = 0..200 px` budget.
- **Dreamy atmospheric sky & feathered glow:** Multi-stop lavender → lilac → warm blush-cream gradient (with dark twilight variant), drifting soft bokeh puffs, twinkling 4-point sparkles, and cached feathered `RadialGradient` glow behind Perch's head.
- **Frosted speech bubble pill & vector doodles:** Rounded frosted-white pill with soft plum drop shadow, subtle lavender rim, pointer tail aiming at her cheek, `easeOutBack` pop-in (clean empty sky when idle), plus tiny vector anime emotion marks (`?`, `♡` + sparkle, coral anger tick, floating `zZ`).

## v3.7.1 (2026-12-25) — Waist Clearance & OWNverse `Standing` Pose
- **Fixed hands merging into waist/cardigan:** Widened hanging-arm drop from `±1.36`/`±1.29` to `±1.18 rad` across `walk`, `idle`, `peace`, and `wave` after measuring exact `avatar_a.p3d` (`maxWaistX = 0.189 m`, `shX = 0.082 m`) vs `perch.p3d` clearance, giving clean daylight separation on both characters.
- **Exact OWNverse `Standing` pose:** Added `applyStandingExact()` converted from `Standing.json` (`negXZ` VRM 1.0) with all 30 individual finger phalanges, contrapposto stance, positive backward knee flexion, and cardigan-safe hand-on-hip clearance.
- **Matched OWNverse `A-shape`:** Updated `ashape` to exact `±0.88 rad` arms and `±0.085 rad` shoulder slope.

## v3.7 (2026-12-25) — Natural Walk Arms, Landing Settle & Fluid Top Bar
- **Natural parent-space arm & elbow kinematics:** Added `preRot[]` / `addPreRot()` in `PerchGlRig.java` so FK composes `preRotQ * curBodyQ * frameRotQ` — fixing local-vs-parent axis twisting across `walk`, `idle`, `fly`, `dance`, `rumba`, and `hiphop`, with lateral elbow hinge bends, counter-wrist lag, and zero-GC unrolled `setHandCurl()`. Tuned `walk` shoulder drop (`±1.36 rad`), balanced stride swing (`0.28 rad` matching legs), and soft elbow bend (`0.20 + 0.42`).
- **Post-landing cushion & pose-change follow-through:** Added `landSettle` / `triggerLanding()` critically-damped knee-dip, hip drop, and arm cushion on Home settle plus subtle hair/hem whip impulse on pose switches.
- **Fluid 30 fps dual-character top bar (`PerchStrip`):** Added `render-strip.mjs` and 16 `240×240` cel-shaded bust frames (`8` per character: `idle`, `half`, `blink`, `happy`, `talk_aa`, `talk_oh`, `curious`, `sleepy`). `Stage.Panel` dynamically matches the active character, animates smooth double-blinks, caption-synced lip-sync, breathing bob/squash-stretch, head sway, and lavender aura pulse, and pauses cleanly at `0.0%` CPU when hidden.
- **Verified live on `RMX1941`:** `18,089` offline checks passed, `~52.8 MB` steady-state PSS, `0` crashes / `0` GL errors.

## v3.6.1 (2026-12-24) — Editorial Home Header & Clean Nav Shelf
- **Minimalist Home top band (`homeTopBand`):** Fills the top overscan/notch band (`y = 0..200 px`) with borderless editorial typography — thin `sans-serif-light` clock + `AM/PM`, tracked uppercase date, **custom vector battery glyph** (zero emoji), and quiet status dot + uppercase mode label.
- **Readable status bar & frosted nav shelf:** Soft rose-mauve status-bar veil (`y = 0.126..0.168`) keeps white system icons crisp; soft frosted bottom navigation shelf (`y = 0.930..1.000`) frames the real Android nav buttons cleanly apart from Perch (`0.86, 0.57`).
- **Removed distracting background cloud behind head** and added `Rules.timeShort`, `Rules.amPm`, `Rules.dateShort`, and `Rules.batteryBadge` (`18,089` offline unit tests).

## v3.5.0 (2026-12-24) — Initial Open-Source Release
- **Leg-through-shorts clipping fix:** Remapped VRoid `J_Aim_L/R_UpperLeg` skirt/shorts hem weights `1.0` to `L/R_UpperLeg`, dynamic thigh-tracking `B_L/R_HEM`, softened `Double Peace` stance, and refined `Walk`/`Rumba`/`Hip-Hop` clearance.
- **Custom 3D keyboard typing animation:** 6-frame real 3D typing sets per character (`idle`, `blink`, `type_l`, `type_r`, `happy`, `curious`), live alternating L/R tapping synced to privacy-safe `PerchA11y` keystroke pulse, rising pastel sparkles, and `"Typing"` pose in Studio.
- **Live 2-character swap:** Added `AvatarSample A (Cardigan)` (VRM 0.x, `22,878` tris after stripping `1,976` phantom `alpha=0` skirt/collar triangles) alongside `Default (Cream Tee)` (VRM 1.0, `29,240` tris) with instant `GLThread` hot-reload and alpha-masked outlines.
- **56-bone `P3D2` rig:** Strict GLES 2.0-safe palettes with all **30 individual finger phalanges**, exact unit-quaternion `Double Peace` / `Peace`, and full **5-vowel lip-sync (`aa`, `ih`, `ou`, `ee`, `oh`)**.
- **Seamless 3D Live Wallpaper + Lockscreen:** Adaptive `60 / 30 fps`, `0.0%` CPU pause when hidden/in-drawer, horizontal-locked Home rotate, curved swipe-up lockscreen unlock, and `18,081` offline unit tests.
