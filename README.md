<div align="center">

<img src="docs/images/perch-logo.png" alt="Perch Logo" width="96" height="96" />

# Perch

<img src="docs/images/hero-showcase.png" alt="Perch — Living 3D VRM companion for Android on 2 GB RAM" width="100%" />

**A living, zero-bloat 3D VRM anime companion for Android — built in pure Java & OpenGL ES 2.0 to run smoothly at 60 fps on 2 GB RAM phones.**

[![Release](https://img.shields.io/github/v/release/Nikhil-Vzo/perch?style=for-the-badge&color=B59ACE&labelColor=3B2C44)](https://github.com/Nikhil-Vzo/perch/releases/latest)
[![Unit Tests](https://img.shields.io/github/actions/workflow/status/Nikhil-Vzo/perch/check.yml?branch=main&style=for-the-badge&label=18%2C167%20TESTS&color=8EC5A2&labelColor=3B2C44)](https://github.com/Nikhil-Vzo/perch/actions)
[![License: MIT](https://img.shields.io/badge/License-MIT-F5CC6A?style=for-the-badge&labelColor=3B2C44)](LICENSE)
[![APK Size](https://img.shields.io/badge/APK-4.9%20MB%20(2%20Models)-DFD3EF?style=for-the-badge&labelColor=3B2C44)](https://github.com/Nikhil-Vzo/perch/releases/latest)
[![OpenGL ES 2.0](https://img.shields.io/badge/OpenGL%20ES-2.0%20Pure%20Java-FFF6E3?style=for-the-badge&labelColor=3B2C44)](docs/ARCHITECTURE.md)
[![Stars](https://img.shields.io/github/stars/Nikhil-Vzo/perch?style=for-the-badge&color=F5CC6A&labelColor=3B2C44)](https://github.com/Nikhil-Vzo/perch/stargazers)

[**Download APK**](#-quick-start) · [**Features**](#-features) · [**Screenshots**](#-live-screenshots) · [**Architecture**](docs/ARCHITECTURE.md) · [**Custom VRM Models**](docs/CUSTOM_MODELS.md) · [**Roadmap**](docs/ROADMAP.md)

</div>

---

> **Why does Perch exist?**  
> Most 3D mobile companions wrap Unity or Godot — shipping **80–150 MB APKs** that swallow 400+ MB of RAM and stutter on budget hardware. **Perch** was engineered from scratch on a rooted **Realme C2 (2 GB RAM, PowerVR GE8320, Helio P22)** — with a cracked top touch strip — using **zero native C++ libraries, zero Unity/Godot bloat, and zero network calls**.

---

## ✨ Features

| Feature | What Perch Does |
| :--- | :--- |
| **🦴 56-Bone VRM Rig (`P3D2`)** | Full humanoid skeleton with **all 30 individual finger phalanges**, split into strict GLES 2.0-safe palettes (`24` core + `16` L-hand + `16` R-hand `< 128 vec4`s) — zero wrist seam, zero Unity bloat. |
| **🎭 Live Character Swap** | Switch instantly between **Default (Cream Tee)** (`VRM1_Constraint_Twist_Sample`, pixiv Inc.) and **AvatarSample A (Cardigan)** (VRoid) right inside Pose & Animation Studio — hot-reloaded on the `GLThread` in under a frame. |
| **⌨️ Custom 3D Keyboard Typing Animation** | Peeks right above Gboard's border with **both full articulated 3D hands** alternating left/right typing taps, pastel key-tap sparkles, blinks, and happy bursts. Zero keys covered. |
| **👄 Full 5-Vowel Lip-Sync** | Sparse blendshape morph targets supporting all 5 vowels (`aa`, `ih`, `ou`, `ee`, `oh`) plus joy, blink, wink, angry, sad, relaxed, and surprised. |
| **💃 Pose & Animation Studio** | `Auto`, `Double Peace` (unit-quaternion exact VRM 1.0 pose), `Peace`, `Standing`, `A-Shape`, `T-Shape`, `Walk`, `Typing`, `Rumba`, `Hip-Hop`, `Wave`, `Happy`, `Think`, `Nap` — plus customizable charging, message, call, and energy settings. |
| **⚡ 0.0% Idle CPU** | Wallpaper-Engine-style pause when hidden, inside apps, or screen off. Adaptive `60 / 30 fps` pacing keeps a 2 GB RAM phone cool and responsive. |
| **🎨 Dynamic Day / Night / Study Worlds** | Warm cream morning, sunlit afternoon, lavender twilight, starry night sky with crescent moon, rolling bokeh hills, and subtle grounded contact shadows. |
| **🔒 Privacy-First & Offline** | **Zero `INTERNET` permission.** Notification listener reads only app + sender name (never message bodies). Typing pulse reads only keystroke timing in RAM — skips passwords & banking apps. |
| **💬 Live 3D Top Bar** | Real OpenGL ES 2.0 3D `TextureView` inside `y = 0..200 px` — true 3D depth, continuous NLERP expressions, 5-vowel lip-sync, 3D hair springs, frosted speech bubble pill + tail, vector doodles (`?`, `♡`, `zZ`), adaptive `60/30 fps`, and `0.0%` CPU pause. |
| **🧪 18,167 Offline Unit Tests** | Pure-Java deterministic rule, transition, physics, and safety checks runnable in CI with zero emulator required. |
| **🛋️ Smooth Border Lounging & Context Reactions** | Smoothly glides down to lie across the top border swinging her leg when idle (`5s | 15s | 30s | 60s` timer + `Sleep / Lounge Now`), reacts to **Flashlight** toggles, **Calculator**, **PDFs**, **Shopping**, **Doomscrolling**, and **Low Battery**. |
| **🌸 3-Tab Studio, Glyph Bar & Sakura Entrances** | Streamlined `Home` · `Studio` · `More` navigation, an animated dot-matrix **Glyph telemetry bar** (`GLES 2.0 · 60 FPS` / `140KB RIG · 0 NET`) replacing the empty top notch inside Perch, and full-body `Home` & `Lockscreen` (`TextureView`) sakura spin entrances. |

---

## 🎭 Her Moods & Expressions

<div align="center">
  <img src="docs/images/moods.png" alt="Perch moods: calm, happy, teasing, playful, annoyed, flustered" width="100%" />
</div>

Perch ships with **13 sparse Face morph targets** (including all 5 vowels `aa`, `ih`, `ou`, `ee`, `oh` for live lip-sync), automatic double-blinks, gaze tracking, and **40+ reactive portrait expressions** synced to your time of day, battery state, app switches, notifications, and typing rhythm.

<details>
<summary><b>▸ All settings & customization options</b></summary>

- **3D Character:** `Default (Cream Tee)` (VRM 1.0) · `AvatarSample A (Cardigan)` (VRM 0.x) — live `GLThread` hot-reload
- **Home & Lock poses / dances:** `Auto`, `Double Peace`, `Peace`, `Standing`, `A-Shape`, `T-Shape`, `Walk`, `Typing`, `Rumba`, `Hip-Hop`, `Wave`, `Happy`, `Think`, `Nap`
- **Event triggers:** Custom pose pickers for charging, messages/notifications, and incoming calls
- **Energy & pacing:** `Calm` / `Lively` / `Party` energy · adaptive `60 / 30 fps` battery pacing · `0.0%` CPU pause when hidden
- **Interactions:** Horizontal-locked Home drag-to-rotate with inertial hair whip · interactive 3D Lockscreen · custom lockscreen greeting name
- **Speech & overlays:** 5-vowel lip-sync toggle · custom 3D keyboard typing hands · corner IST clock · Hinglish captions (optional)
- **Privacy controls:** Opt-in notification sender-name awareness · opt-in RAM-only typing pulse (never reads passwords or banking apps) · zero `INTERNET` permission

</details>

---

## 🎬 Live Demo (Real Device 3D Showcase)

<div align="center">
  <img src="docs/images/perch-demo.gif" width="280" alt="Perch 3D phone showcase featuring live Gboard typing peek, outfit swap Rumba/Hip-Hop, border lounging, Flashlight reaction, and 3D Lockscreen" />
  <br />
  <sub><em>Real-device recordings from a 2 GB RAM Realme C2 (Android 9, PowerVR GE8320) mapped onto a 3D phone over GLSL Shader Lines.</em></sub>
</div>

---

## 📸 Live Screenshots (Equal Showcase for Both Models)

All screenshots below are **unedited captures from a real Realme C2 (2 GB RAM, Android 9, PowerVR GE8320)**:

### Model 1 — `Default (Cream Tee)` (VRM 1.0)

<div align="center">

| Home (`Double Peace`) | Seamless Peeking Top Bar | Gboard 3D Typing + Top Bar |
| :---: | :---: | :---: |
| <img src="docs/images/character-cream-tee.png" width="220" alt="Default Cream Tee Double Peace on Realme C2" /> | <img src="docs/images/top-bar-cream-tee.png" width="220" alt="Default Cream Tee seamless peeking top bar inside Calculator" /> | <img src="docs/images/typing-cream-tee.png" width="220" alt="Default Cream Tee peeking top bar and 3D Gboard typing hands" /> |
| Exact VRM1 quats · zero shorts clipping | Frosted bubble pill · feathered glow | Alternating L/R hands · 5-vowel lip-sync |

</div>

### Model 2 — `AvatarSample A (Cardigan)` (VRM 0.x)

<div align="center">

| Home (`OWNverse Standing`) | Seamless Peeking Top Bar | Gboard 3D Typing + Top Bar |
| :---: | :---: | :---: |
| <img src="docs/images/character-cardigan.png" width="220" alt="AvatarSample A Cardigan Standing pose on Realme C2" /> | <img src="docs/images/top-bar.png" width="220" alt="AvatarSample A seamless peeking top bar with anime emotion mark" /> | <img src="docs/images/typing-cardigan.png" width="220" alt="AvatarSample A peeking top bar and 3D Gboard typing hands" /> |
| Contrapposto stance · clean waist clearance | Anime emotion doodles · `0 px` extra height | Matching 3D bust + teal-nail hands on Gboard |

</div>

<div align="center">

| Home (`Glyph Strip`) | Studio (`Cardigan · Rumba`) | Settings (`Idle Timer & More`) |
| :---: | :---: | :---: |
| <img src="docs/images/home-v319.png" width="220" alt="Perch v3.19 Home with live dot-matrix Glyph top bar" /> | <img src="docs/images/studio-cardigan-v319.png" width="220" alt="Perch v3.19 Studio with AvatarSample A dancing Rumba and Glyph top bar" /> | <img src="docs/images/settings-v319.png" width="220" alt="Perch v3.19 More settings with 5s/15s/30s/60s lounge timer and Sleep Now" /> |
| Live Glyph bar · zero empty notch | Fixed preview · 12 poses · 12 dances | Custom idle timer · Sleep / Lounge Now |

</div>

### Live System Reactions & Interactive Lockscreen (v3.19.0)

<div align="center">

| Border Lounge (Idle) | Flashlight Toggle | Calculator React | 3D Lockscreen Spin |
| :---: | :---: | :---: | :---: |
| <img src="docs/images/border-lounge.png" width="180" alt="Perch smoothly gliding down onto Calculator border swinging leg" /> | <img src="docs/images/flashlight-react.png" width="180" alt="Perch reacting to Flashlight toggle" /> | <img src="docs/images/calculator-react.png" width="180" alt="Perch reacting to Calculator with Off-by-one Never" /> | <img src="docs/images/lockscreen-v318.png" width="180" alt="Perch interactive TextureView 3D Lockscreen with sakura petals" /> |
| Smooth 1s glide & leg swing | `CameraManager` callback | Offline app-aware banter | `TextureView` · drag to spin |

</div>

<div align="center">
  <img src="docs/images/pose-studio.png" width="230" alt="Perch v3.19 Pose and Animation Studio with Glyph top bar" />
  <br />
  <sub><em>Pose &amp; Animation Studio — live Glyph bar, instant GLThread character swap, 12 poses, 12 dances, and per-event triggers.</em></sub>
</div>

---

## 📊 Why Perch vs Typical 3D Companions

| Metric | Typical Unity / Godot Pet | **Perch v3.19.0 (Pure Java + GLES 2.0)** |
| :--- | :---: | :---: |
| **APK Size** | 65–140 MB | **4.9 MB** *(includes 2 full 3D models + live 3D top bar + typing hands!)* |
| **Memory (PSS)** | 220–500 MB | **~23–53 MB** |
| **Native `.so` ABI Risk** | `arm64-v8a` / `armeabi-v7a` bloat | **Zero native `.so` binaries** |
| **Network Permissions** | Often required / analytics | **None (100% offline)** |
| **Idle CPU (in apps / screen off)** | 5–20% | **0.0%** |
| **Articulated Fingers** | Usually merged/stiff | **All 30 individual finger phalanges** |

---

## 🚀 Quick Start

### Option 1 — Install the Release APK (Fastest)
1. Download `Perch-3.19.0.apk` from [**Releases**](https://github.com/Nikhil-Vzo/perch/releases/latest).
2. Install via `adb install -r Perch-3.19.0.apk` (or tap the APK on your phone, Android 9+).
3. Open **Perch** → grant **Display over other apps** → tap **Set Home Wallpaper** → pick **Perch Seamless Home**.
4. *(Optional)* Grant **Usage Access** for app-aware reactions, **Notification Access** for sender-name greetings, or **Typing Access** for instant keystroke-synced hand taps.

### Option 2 — Build From Source & Run 18,167 Unit Tests
Requirements: **JDK 8+**, **Android SDK Build-Tools (`d8`, `aapt`, `zipalign`, `apksigner`)**, and `android.jar` (API 28+).

```powershell
# 1. Run all 18,167 offline JVM unit tests (no Android SDK needed!)
cd app
.\test.ps1

# 2. Build & sign APK (auto-generates a local debug keystore if KEYSTORE_PATH is unset)
$env:ANDROID_HOME = "C:\Path\To\Android\Sdk"
.\build.ps1
```

See [**docs/CUSTOM_MODELS.md**](docs/CUSTOM_MODELS.md) to convert and swap **your own VRM 0.x or VRM 1.0 character** using the included Node.js exporters (`export-p3d.mjs`, `export-avatar-a.mjs`, `render-kbd-peek.mjs`).

---

## 🏗️ How It Works (Architecture)

```text
  .vrm (VRM 0.x / 1.0)
         │
         ▼  export-p3d.mjs / export-avatar-a.mjs (offline, Node.js)
  P3D2 binary + 1024×1024 atlas + repeating-U hair texture
         │
         ├──► PerchGlRig.java      (56-bone FK, 30 fingers, NLERP, 5-vowel morphs, 12 hair springs)
         ├──► PerchGlShaders.java  (GLES 2.0 cel-shading, alpha-masked plum hull outlines, pastel sky)
         └──► PerchGlScene.java    (zero-GC frame loop, live GLThread character swap, bubbles, particles)
                   │
      ┌────────────┼────────────────────┐
      ▼            ▼                    ▼
  HomeWall   LockScreenActivity    PeekHandsView
 (Live WP)   (Interactive 3D)   (Gboard typing overlay)
```

Read the full deep dive in [**docs/ARCHITECTURE.md**](docs/ARCHITECTURE.md) — including the `P3D2` binary format, why GLES 2.0 required splitting hands out of the core bone palette, the `J_Aim_UpperLeg` shorts-clipping fix, and how VRM 0.x phantom alpha-skirt outlines were eliminated.

---

## 🛠️ Origin Story: The Broken-Screen Realme C2

Perch started as an engineering rescue mission on an old **Realme C2 (2 GB RAM, 32 GB storage)** with a damaged top touchscreen strip firing constant ghost taps. Instead of throwing the phone away:

1. A lightweight Linux `uinput` daemon ([`extras/touch-filter/touch_filter.c`](extras/touch-filter/README.md)) intercepts raw `mtk-tpd` events and discards ghost taps in the dead strip.
2. Perch turned the dead space at the top into a **living companion rail** inside apps — and expanded into a full interactive 3D live wallpaper on Home and Lockscreen.
3. Optional Magisk/root tuning scripts live under [`extras/root-scripts/`](extras/root-scripts/) for devices that want GPU pacing and OOM-kill guards (completely optional — Perch works cleanly on unrooted phones too!).

---

## 🗺️ Future Work & Roadmap

Highlights from [**docs/ROADMAP.md**](docs/ROADMAP.md):
- [ ] **`.p3a` Mocap Clip Player** — bake free Mixamo `.fbx` & Shapeweld `.vrma` clips (`Walking`, `Rumba`, `Hip-Hop`) into tiny SLERP keyframe tracks
- [ ] **Matching Top-Strip Portraits** — auto-render `PerchStrip` portraits for `AvatarSample A` and custom imported VRMs
- [ ] **On-Device VRM Importer** — load user-selected `.vrm` files directly from storage without a PC
- [ ] **Custom Dialogue Packs** — shareable JSON reaction packs (study buddies, coding coaches, languages)
- [ ] **Live 3D Keyboard Mode** — optional mini GLES surface synced to typing speed & mood
- [ ] **More Open-Source Avatars** — curated CC0 / VRM 1.0 starter gallery
- [ ] **Wear OS / Tablet Companion Layouts** — adaptive scaling & ambient desk-clock mode

---

## 🔐 Privacy & Security

Perch requests **no `INTERNET` permission** — your data literally cannot leave the device. Read our full privacy contract in [**docs/PRIVACY.md**](docs/PRIVACY.md) and vulnerability reporting guide in [**SECURITY.md**](SECURITY.md).

## 🤝 Contributing

PRs, bug reports, new poses, VRM converter improvements, and custom reaction packs are warmly welcome! Start with [**CONTRIBUTING.md**](CONTRIBUTING.md).

## 📜 License & Attribution

- **Source code:** [MIT License](LICENSE) — © 2026 Nikhil Yadav
- **3D model assets & derived `.p3d`/`.png` textures:** see [**THIRD_PARTY_NOTICES.md**](THIRD_PARTY_NOTICES.md) (`VRM1_Constraint_Twist_Sample` by pixiv Inc. under VRM Public License 1.0; `AvatarSample_A` by VRoid).

---

<div align="center">

### ⭐ If Perch made you smile (or inspired your own lightweight Android 3D project), please leave a star!

*It helps more Android tinkerers and low-RAM phone rescuers discover the project.*

</div>
