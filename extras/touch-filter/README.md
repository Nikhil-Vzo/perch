# Optional: `touch_filter` — Ghost-Tap Rescue Daemon

Perch began on a **Realme C2 (RMX1941)** whose top ~200 px display strip fired constant phantom touches.

`touch_filter.c` is a standalone, tiny Linux `uinput` daemon (for rooted Android devices only) that:
1. Grabs the raw touchscreen device (`mtk-tpd`, `EVIOCGRAB`).
2. Re-emits clean events through a virtual device (`mtk-tpd-filtered`).
3. Drops any touch slot whose coordinates fall inside the damaged dead strip.

Pair with `wm overscan 0,200,0,0` (Android 9/10) to push the usable viewport cleanly below the dead strip while leaving the damaged band safe and touch-blocked.

> **Important:** Perch itself works **without root** and **without `touch_filter`**. This folder is included solely as an engineering reference for rescuing cracked-screen phones. See `extras/root-scripts/99-touch-filter.sh` for safe single-instance startup (avoids duplicate `EventHub` registrations that drop drag moves).
