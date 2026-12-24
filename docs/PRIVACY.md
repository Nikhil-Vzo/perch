# Privacy Contract

Perch is designed to be **100% local, offline, and inspectable**:

1. **Zero `INTERNET` permission:** `AndroidManifest.xml` does not request network access. Nothing can ever be uploaded or phoned home.
2. **No analytics, ads, or crash SDKs:** Zero third-party trackers.
3. **Optional Notification Awareness (`NotifyListener.java`):** Off unless enabled in Android Settings. Reads only the app category and contact/caller display name — **never** message bodies, images, or OTP codes.
4. **Optional Typing Awareness (`PerchA11y.java`):** Off unless enabled in Android Settings.
   - Instant L/R hand tap pulses (`Main.onKeystrokePulse()`) pass **zero text** — only an animation trigger.
   - Optional keyword reactions inspect transient text strictly in RAM, immediately skip password fields and banking/payment packages, and **never** store, log, or display typed text verbatim.
5. **No PIN/password changes:** `LockScreenActivity` is a visual overlay that calls `requestDismissKeyguard()` on swipe/tap — it never sets, intercepts, or replaces Android's lock security.
