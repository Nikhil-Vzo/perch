package local.c2.perch;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.os.SystemClock;
import android.text.InputType;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Perch 3.2 opt-in typing awareness (off unless the user enables both the pref and
 * the accessibility service in Settings).
 *
 * Privacy contract:
 *  - Processes only TYPE_VIEW_TEXT_CHANGED events.
 *  - Text is inspected transiently in RAM to derive a coarse pool key (joke/hint);
 *    it is never stored, logged, transmitted, or shown back verbatim.
 *  - Skips password fields, banking/payment packages, our own package and system UI.
 */
public class PerchA11y extends AccessibilityService {
    private String lastKey = "";
    private long lastAt = 0L;
    private long lastEventAt = 0L;

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        lastKey = "";
        lastAt = 0L;
        android.util.Log.i("Perch", "typing accessibility connected");
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        try { handle(e); } catch (RuntimeException ignored) {}
    }

    private void handle(AccessibilityEvent e) {
        if (e == null || e.getEventType() != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) return;
        Context c = getApplicationContext();
        if (c == null) return;
        if (!Main.prefs(c).getBoolean("typing", false)) return;
        CharSequence pkgCs = e.getPackageName();
        String pkg = pkgCs == null ? "" : pkgCs.toString();
        if (pkg.isEmpty() || Main.PK.equals(pkg) || "android".equals(pkg) || "com.android.systemui".equals(pkg)) return;
        if (Rules.isSensitiveTypingPkg(pkg)) return;
        if (e.isPassword()) return;

        // Instant privacy-safe keystroke tap pulse (timestamp only; zero text inspected/stored!)
        Main.onKeystrokePulse();

        long now = SystemClock.elapsedRealtime();
        if (now - lastEventAt < 120L) return; // coalesce per-keystroke bursts
        lastEventAt = now;

        AccessibilityNodeInfo src = null;
        CharSequence text = null;
        try {
            src = e.getSource();
            if (src != null) {
                if (src.isPassword()) return;
                int it = src.getInputType();
                int cls = it & InputType.TYPE_MASK_CLASS;
                int var = it & InputType.TYPE_MASK_VARIATION;
                if (cls == InputType.TYPE_CLASS_TEXT && (var == InputType.TYPE_TEXT_VARIATION_PASSWORD
                        || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) return;
                if (cls == InputType.TYPE_CLASS_NUMBER && var == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return;
                text = src.getText();
            }
        } catch (RuntimeException ignored) {
        } finally {
            if (src != null) { try { src.recycle(); } catch (RuntimeException ignored) {} }
        }
        if (text == null || text.length() == 0) {
            java.util.List<CharSequence> evText = e.getText();
            if (evText != null && !evText.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < evText.size(); i++) {
                    CharSequence part = evText.get(i);
                    if (part != null) sb.append(part);
                }
                text = sb.toString();
            }
        }
        if (text == null || text.length() == 0) return;
        if (text.length() > 120) text = text.subSequence(Math.max(0, text.length() - 120), text.length());

        String key = Rules.typingHint(text.toString());
        if (key.isEmpty()) return;
        if (key.equals(lastKey) && now - lastAt < 4000L) return;
        lastKey = key;
        lastAt = now;
        Main.onTypingEvent(key);
    }

    @Override public void onInterrupt() {}
}
