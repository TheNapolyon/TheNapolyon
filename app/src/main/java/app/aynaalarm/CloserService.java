package app.aynaalarm;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.Notification;
import android.app.PendingIntent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.Locale;

/** Aynada fotoğraf çekilince telefonun alarmının "Kapat" düğmesine kullanıcı yerine basar. */
public class CloserService extends AccessibilityService {
    private static CloserService self;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Notification note;
    private long noteAt, until, markAt, beganAt;
    private String lastSound = "";
    private boolean saw, noteUsed, closed;
    private int tries, logCap;
    private StringBuilder log = new StringBuilder();

    static boolean on() { return self != null; }

    /** Alarm başladı: bu andan sonra gelen Saat bildirimi çalan alarmındır; rapor da sıfırlanır. */
    static void mark() {
        CloserService s = self;
        if (s == null) return;
        s.markAt = SystemClock.elapsedRealtime() - 15_000;
        s.log = new StringBuilder("Alarm: " + new java.util.Date() + "\n");
        s.lastSound = "";
    }

    /** Hangi tür seslerin çaldığını (yalnızca tür numarası) rapora yazar. */
    static void sound(String u) {
        CloserService s = self;
        if (s == null || u.equals(s.lastSound) || s.log.length() > 60_000) return;
        s.lastSound = u;
        s.log.append(SystemClock.elapsedRealtime() - s.markAt - 15_000).append(" ms ses: ").append(u).append('\n');
    }

    /** Verilen süre boyunca çalan telefon alarmını bulup kapatmayı dener. */
    static void begin(long ms) {
        CloserService s = self;
        if (s == null) return;
        s.saw = s.noteUsed = s.closed = false;
        s.tries = 0;
        long now = SystemClock.elapsedRealtime();
        s.log.append('\n').append(new java.util.Date()).append('\n');
        s.logCap = s.log.length() + 15_000;
        s.until = now + ms;
        s.beganAt = now;
        s.h.removeCallbacks(s.step);
        s.h.post(s.step);
    }

    @Override protected void onServiceConnected() { self = this; }
    @Override public boolean onUnbind(android.content.Intent i) { self = null; h.removeCallbacks(step); return super.onUnbind(i); }
    @Override public void onDestroy() { if (self == this) self = null; super.onDestroy(); }
    @Override public void onInterrupt() { }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
                && e.getPackageName() != null && Alarms.isClock(e.getPackageName().toString())
                && e.getParcelableData() instanceof Notification) {
            note = (Notification) e.getParcelableData();
            noteAt = SystemClock.elapsedRealtime();
        }
    }

    private final Runnable step = new Runnable() {
        @Override public void run() {
            long now = SystemClock.elapsedRealtime();
            if (closed) { save("SONUC: kapatildi"); return; }
            if (now > until) { save("SONUC: kapatilamadi, gorulen=" + saw + " bildirim=" + noteUsed + " deneme=" + tries); return; }
            AccessibilityNodeInfo b = findButton();
            if (b != null) {
                saw = true;
                press(b, tries++);
            } else if (!noteUsed && note != null && noteAt >= markAt) {
                PendingIntent p = closeAction(note);
                if (p != null) try { p.send(); noteUsed = true; log.append("bildirimden kapatildi\n"); } catch (PendingIntent.CanceledException ignored) { }
            } else if ((saw || noteUsed) && !RingService.otherAlarmPlaying(CloserService.this)) closed = true;
            else if (!saw && !noteUsed && now - beganAt > 4000 && !RingService.otherAlarmPlaying(CloserService.this)) { save("SONUC: telefon alarmi zaten susmus"); return; }
            h.postDelayed(this, 600);
        }
    };

    private PendingIntent closeAction(Notification n) {
        if (n.actions == null) { log.append("bildirimde dugme yok\n"); return null; }
        for (Notification.Action a : n.actions) {
            log.append("bildirim dugmesi: ").append(a.title).append('\n');
            if (Labels.isClose(a.title)) return a.actionIntent;
        }
        return null;
    }

    private AccessibilityNodeInfo findButton() {
        for (AccessibilityWindowInfo w : getWindows()) {
            AccessibilityNodeInfo r = w.getRoot();
            if (r == null || r.getPackageName() == null || !Alarms.isClock(r.getPackageName().toString())) continue;
            if (!saw && log.length() < logCap) { log.append("PENCERE ").append(r.getPackageName()).append('\n'); dump(r, 0); }
            AccessibilityNodeInfo x = find(r, false);
            if (x == null) x = find(r, true);
            if (x != null) return x;
        }
        return null;
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo n, boolean byId) {
        if (n == null) return null;
        for (int i = 0; i < n.getChildCount(); i++) { // önce en içteki düğme
            AccessibilityNodeInfo x = find(n.getChild(i), byId);
            if (x != null) return x;
        }
        if (!n.isVisibleToUser()) return null;
        boolean hit = byId ? Labels.isCloseId(n.getViewIdResourceName()) : Labels.isClose(n.getText()) || Labels.isClose(n.getContentDescription());
        return hit ? n : null;
    }

    /** Samsung düğmesi sürüme göre dokunma ya da kaydırma ister; sırayla hepsi denenir. */
    private void press(AccessibilityNodeInfo n, int t) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        int k = t % 5;
        log.append("deneme ").append(k).append(' ').append(r.toShortString()).append('\n');
        if (k == 0) {
            for (AccessibilityNodeInfo x = n; x != null; x = x.getParent())
                if (x.isClickable()) { x.performAction(AccessibilityNodeInfo.ACTION_CLICK); return; }
            k = 1;
        }
        float d = 260 * getResources().getDisplayMetrics().density;
        float x = r.exactCenterX(), y = r.exactCenterY(), w = getResources().getDisplayMetrics().widthPixels;
        Path p = new Path();
        p.moveTo(x, y);
        if (k == 2) p.lineTo(Math.min(w - 10, x + d), y);
        else if (k == 3) p.lineTo(Math.max(10, x - d), y);
        else if (k == 4) p.lineTo(x, Math.max(10, y - d));
        else p.lineTo(x + 1, y);
        dispatchGesture(new GestureDescription.Builder().addStroke(
                new GestureDescription.StrokeDescription(p, 0, k == 1 ? 80 : 300)).build(), null, null);
    }

    private void dump(AccessibilityNodeInfo n, int depth) {
        if (n == null || log.length() > logCap) return;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        for (int i = 0; i < depth; i++) log.append(' ');
        log.append(String.format(Locale.ROOT, "%s id=%s t=%s d=%s c=%b v=%b %s\n", n.getClassName(), n.getViewIdResourceName(),
                n.getText(), n.getContentDescription(), n.isClickable(), n.isVisibleToUser(), r.toShortString()));
        for (int i = 0; i < n.getChildCount(); i++) dump(n.getChild(i), depth + 1);
    }

    private void save(String s) { Alarms.prefs(this).edit().putString("report", log.append(s).toString()).apply(); }
}
