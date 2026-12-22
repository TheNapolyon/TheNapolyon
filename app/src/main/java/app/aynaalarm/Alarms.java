package app.aynaalarm;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Alarm kaydı ve kurulumu. Telefon yeniden başlayıp kilitliyken de okunabilen depoda tutulur. */
final class Alarms {
    static final class Alarm { int id, hour, minute, days; boolean on; } // days: bit0=Pzt … bit6=Paz, 0=tek sefer

    static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("alarms", Context.MODE_PRIVATE);
    }

    static List<Alarm> load(Context c) {
        List<Alarm> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Alarm x = new Alarm();
                x.id = o.getInt("id"); x.hour = o.getInt("h"); x.minute = o.getInt("m");
                x.days = o.getInt("d"); x.on = o.getBoolean("on");
                out.add(x);
            }
        } catch (JSONException ignored) { }
        out.sort((p, q) -> (p.hour * 60 + p.minute) - (q.hour * 60 + q.minute));
        return out;
    }

    static void save(Context c, List<Alarm> list) {
        JSONArray a = new JSONArray();
        try {
            for (Alarm x : list)
                a.put(new JSONObject().put("id", x.id).put("h", x.hour).put("m", x.minute).put("d", x.days).put("on", x.on));
        } catch (JSONException e) { throw new IllegalStateException(e); }
        prefs(c).edit().putString("list", a.toString()).commit();
    }

    static long next(Alarm x, long now) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(now);
        k.set(Calendar.HOUR_OF_DAY, x.hour); k.set(Calendar.MINUTE, x.minute);
        k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        for (int i = 0; i < 9; i++) {
            int bit = (k.get(Calendar.DAY_OF_WEEK) + 5) % 7; // Pzt=0
            if (k.getTimeInMillis() > now && (x.days == 0 || (x.days & (1 << bit)) != 0)) return k.getTimeInMillis();
            k.add(Calendar.DAY_OF_MONTH, 1);
            k.set(Calendar.HOUR_OF_DAY, x.hour); k.set(Calendar.MINUTE, x.minute);
        }
        return k.getTimeInMillis();
    }

    private static PendingIntent fire(Context c, int id) {
        return PendingIntent.getBroadcast(c, id, new Intent(c, AlarmReceiver.class).setAction("app.aynaalarm.FIRE").putExtra("id", id),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void cancel(Context c, int id) { c.getSystemService(AlarmManager.class).cancel(fire(c, id)); }

    static void scheduleAll(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent show = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        for (Alarm x : load(c)) {
            cancel(c, x.id);
            if (!x.on) continue;
            try {
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(next(x, System.currentTimeMillis()), show), fire(c, x.id));
            } catch (SecurityException ignored) { } // Android 12: izin ana ekranda istenir
        }
    }

    static long ringingSince(Context c) { return prefs(c).getLong("ringing", 0); }
    static void setRinging(Context c, long t) { prefs(c).edit().putLong("ringing", t).commit(); }
    private Alarms() { }
}
