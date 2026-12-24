package local.c2.perch;

import android.app.Notification;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Perch 3.2 notification awareness.
 *
 * Privacy contract:
 *  - Reads ONLY the notification package, category, and conversation/contact title
 *    (never EXTRA_TEXT / message bodies / big text / inbox lines).
 *  - Contact names travel in-process (RAM only) to Stage; nothing is persisted or logged.
 *  - Handles WhatsApp, Telegram and incoming-call notifications only.
 */
public class NotifyListener extends NotificationListenerService {
    private final Map<String, Long> lastAt = new HashMap<>();
    private long lastUnknownLog = 0L;

    @Override public void onListenerConnected() {
        super.onListenerConnected();
        lastAt.clear();
        android.util.Log.i("Perch", "notification listener connected");
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        try { handle(sbn); } catch (RuntimeException e) { /* never let a malformed notification crash the listener */ }
    }

    private void handle(StatusBarNotification sbn) {
        if (sbn == null) return;
        Notification n = sbn.getNotification();
        if (n == null) return;
        String pkg = sbn.getPackageName();
        if (pkg == null || pkg.isEmpty() || Main.PK.equals(pkg) || "android".equals(pkg) || "com.android.systemui".equals(pkg)) return;

        boolean ongoing = sbn.isOngoing() || (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
        boolean groupSummary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        String kind = Rules.notificationKind(pkg, n.category, n.flags, ongoing, groupSummary);
        if (kind.isEmpty()) return;

        Bundle ex = n.extras;
        if (ex == null) return;

        String appLabel = pkg;
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence l = pm.getApplicationLabel(ai);
            if (l != null && l.length() > 0) appLabel = l.toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {}

        // Conversation title is the contact/group name; never read EXTRA_TEXT or EXTRA_MESSAGES.
        CharSequence conv = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
        String contact = Rules.notificationContact(conv, title, appLabel);

        long now = SystemClock.elapsedRealtime();
        String key = kind + "|" + appLabel + "|" + contact;
        Long prev = lastAt.get(key);
        if (prev != null && now - prev.longValue() < 4500L) return;
        if (lastAt.size() > 64) lastAt.clear();
        lastAt.put(key, now);

        Main.onNotificationEvent(kind, appLabel, contact);
    }

}
