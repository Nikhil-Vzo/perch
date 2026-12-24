# Changelog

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
