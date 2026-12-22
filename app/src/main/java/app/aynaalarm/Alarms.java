package app.aynaalarm;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;

/** Telefonun saat uygulamasında kurulu sıradaki alarmı izler, aynı ana kendi tetiğini kurar. */
final class Alarms {
    static final String FIRE = "app.aynaalarm.FIRE", PREP = "app.aynaalarm.PREP";
    private static final long PREP_MS = 20 * 60_000L; // hava durumu alarmdan 20 dakika önce alınır

    static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("alarms", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", true); }
    static long skipped(Context c) { return prefs(c).getLong("skip", 0); }

    /** Saat uygulamasındaki sıradaki alarmın zamanı; yoksa 0. Takvim gibi uygulamaların kurdukları sayılmaz. */
    static long nextPhoneAlarm(Context c) {
        AlarmManager.AlarmClockInfo n = c.getSystemService(AlarmManager.class).getNextAlarmClock();
        if (n == null || !isClock(owner(n))) return 0;
        return n.getTriggerTime();
    }

    private static String owner(AlarmManager.AlarmClockInfo n) {
        PendingIntent p = n.getShowIntent();
        return p == null ? null : p.getCreatorPackage();
    }

    static boolean isClock(String pkg) {
        if (pkg == null) return true;
        String s = pkg.toLowerCase(java.util.Locale.ROOT);
        return !s.equals("app.aynaalarm") && (s.contains("clock") || s.contains("alarm"));
    }

    private static PendingIntent fire(Context c, long t) { return pending(c, t, FIRE); }

    private static PendingIntent pending(Context c, long t, String action) {
        return PendingIntent.getBroadcast(c, (int) (t / 1000), new Intent(c, AlarmReceiver.class).setAction(action).putExtra("t", t),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static synchronized void sync(Context c) {
        removeOld(c);
        AlarmManager am = c.getSystemService(AlarmManager.class);
        long now = System.currentTimeMillis(), old = prefs(c).getLong("armed", 0), next = nextPhoneAlarm(c);
        if (!enabled(c) || next == skipped(c)) next = 0;
        // Alarm çalarken "sıradaki alarm değişti" haberi de gelir; o an çalması gereken tetiği iptal etme
        boolean due = enabled(c) && old != 0 && now >= old - 3000 && now < old + 60_000;
        if (old != 0 && old != next) {
            am.cancel(pending(c, old, PREP));
            if (!due) am.cancel(fire(c, old));
        }
        if (next > now) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, fire(c, next));
                prefs(c).edit().putLong("armed", next).commit();
                if (next - PREP_MS > now) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next - PREP_MS, pending(c, next, PREP));
            } catch (SecurityException ignored) { } // Android 12: izin ana ekranda istenir
        } else if (!due) prefs(c).edit().putLong("armed", 0).commit();
    }

    /** 1.0 sürümünde uygulamanın içinden kurulmuş alarmları kaldırır. */
    private static void removeOld(Context c) {
        String s = prefs(c).getString("list", null);
        if (s == null) return;
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                PendingIntent p = PendingIntent.getBroadcast(c, a.getJSONObject(i).getInt("id"),
                        new Intent(c, AlarmReceiver.class).setAction(FIRE), PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
                if (p != null) { c.getSystemService(AlarmManager.class).cancel(p); p.cancel(); }
            }
        } catch (JSONException ignored) { }
        prefs(c).edit().remove("list").commit();
    }

    static long ringingSince(Context c) { return prefs(c).getLong("ringing", 0); }
    static void setRinging(Context c, long t) { prefs(c).edit().putLong("ringing", t).commit(); }
    private Alarms() { }
}
