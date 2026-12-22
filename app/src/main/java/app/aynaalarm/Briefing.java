package app.aynaalarm;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/** Alarmın başında saati, havayı ve takvimi sesli okur. */
final class Briefing {
    static final String SAMSUNG = "com.samsung.SMT", GOOGLE = "com.google.android.tts";
    private static final AudioAttributes ALARM = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private static final Handler h = new Handler(Looper.getMainLooper());
    private static TextToSpeech tts;
    private static MediaPlayer music;
    private static boolean active;
    private static int turn; // eski istekler yeni konuşmaya karışmasın

    static boolean tr(Context c) { return "tr".equals(Alarms.prefs(c).getString("lang", "tr")); }
    static boolean enabled(Context c) { return Alarms.prefs(c).getBoolean("brief", true); }
    static boolean musicOn(Context c) { return Alarms.prefs(c).getBoolean("music", true); }
    private static boolean has(Context c, String p) { return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    // ---- Hava ----

    /** Konumu ve havayı önceden alır; böylece fotoğraf çekilince bekletmez. */
    static void prepare(Context ctx) { prepare(ctx, () -> { }); }

    static void prepare(Context ctx, Runnable done) {
        Context c = ctx.getApplicationContext();
        if (!enabled(c)) { done.run(); return; }
        SharedPreferences p = Alarms.prefs(c);
        if (has(c, Manifest.permission.ACCESS_COARSE_LOCATION)) try {
            LocationManager lm = c.getSystemService(LocationManager.class);
            Location best = null;
            for (String s : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(s);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            if (best != null) store(p, best);
            else if (android.os.Build.VERSION.SDK_INT >= 30 && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, null, c.getMainExecutor(), l -> { if (l != null) { store(p, l); fetch(p, () -> { }); } });
        } catch (RuntimeException ignored) { }
        fetch(p, done);
    }

    /** Yaklaşık 1 km'ye yuvarlanır; hava için yeterli. */
    private static void store(SharedPreferences p, Location l) {
        p.edit().putString("loc", String.format(Locale.ROOT, "latitude=%.2f&longitude=%.2f", l.getLatitude(), l.getLongitude())).apply();
    }

    private static void fetch(SharedPreferences p, Runnable done) {
        String loc = p.getString("loc", null);
        if (loc == null || Math.abs(System.currentTimeMillis() - p.getLong("wAt", 0)) < 15 * 60_000L) { done.run(); return; }
        new Thread(() -> {
            HttpURLConnection u = null;
            try {
                u = (HttpURLConnection) new URL("https://api.open-meteo.com/v1/forecast?" + loc + "&current=temperature_2m"
                        + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&forecast_days=1&timezone=auto").openConnection();
                u.setConnectTimeout(4000); u.setReadTimeout(4000);
                InputStream in = u.getInputStream();
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[4096];
                for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
                String s = o.toString("UTF-8");
                parse(s); // bozuk yanıtı saklama
                p.edit().putString("w", s).putLong("wAt", System.currentTimeMillis()).commit();
            } catch (Exception ignored) { } finally { if (u != null) u.disconnect(); done.run(); }
        }).start();
    }

    private static BriefText.Weather parse(String s) throws Exception {
        JSONObject j = new JSONObject(s), d = j.getJSONObject("daily");
        BriefText.Weather w = new BriefText.Weather();
        w.now = (int) Math.round(j.getJSONObject("current").getDouble("temperature_2m"));
        w.max = (int) Math.round(d.getJSONArray("temperature_2m_max").getDouble(0));
        w.min = (int) Math.round(d.getJSONArray("temperature_2m_min").getDouble(0));
        w.rain = d.getJSONArray("precipitation_probability_max").optInt(0, 0);
        w.code = d.getJSONArray("weather_code").getInt(0);
        return w;
    }

    private static BriefText.Weather weather(Context c) {
        SharedPreferences p = Alarms.prefs(c);
        long at = p.getLong("wAt", 0);
        Calendar a = Calendar.getInstance(), b = Calendar.getInstance();
        a.setTimeInMillis(at);
        if (System.currentTimeMillis() - at > 3 * 3600_000L || a.get(Calendar.DAY_OF_YEAR) != b.get(Calendar.DAY_OF_YEAR)) return null;
        try { return parse(p.getString("w", "")); } catch (Exception e) { return null; }
    }

    // ---- Takvim ----

    private static List<BriefText.Event> events(Context c) {
        if (!has(c, Manifest.permission.READ_CALENDAR)) return null;
        long now = System.currentTimeMillis();
        Calendar end = Calendar.getInstance();
        end.set(Calendar.HOUR_OF_DAY, 23); end.set(Calendar.MINUTE, 59); end.set(Calendar.SECOND, 59);
        int today = (int) (Math.floorDiv(now + TimeZone.getDefault().getOffset(now), 86_400_000L) + 2440588);
        Uri.Builder u = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(u, now);
        ContentUris.appendId(u, end.getTimeInMillis());
        List<BriefText.Event> out = new ArrayList<>();
        try (Cursor q = c.getContentResolver().query(u.build(), new String[]{CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.START_DAY, CalendarContract.Instances.END_DAY},
                CalendarContract.Instances.VISIBLE + "=1", null, CalendarContract.Instances.BEGIN)) {
            while (q != null && q.moveToNext()) {
                BriefText.Event e = new BriefText.Event();
                e.title = q.getString(0);
                if (e.title == null || e.title.trim().isEmpty()) continue;
                e.allDay = q.getInt(2) == 1;
                if (e.allDay ? q.getInt(3) > today || q.getInt(4) < today : q.getLong(1) < now) continue;
                Calendar k = Calendar.getInstance();
                k.setTimeInMillis(q.getLong(1));
                e.hour = k.get(Calendar.HOUR_OF_DAY); e.minute = k.get(Calendar.MINUTE);
                out.add(e);
            }
        } catch (RuntimeException e) { return null; }
        return out;
    }

    static String text(Context c, boolean speech) {
        Calendar k = Calendar.getInstance();
        return BriefText.build(tr(c), speech, k.get(Calendar.HOUR_OF_DAY), k.get(Calendar.MINUTE), (k.get(Calendar.DAY_OF_WEEK) + 5) % 7,
                k.get(Calendar.DAY_OF_MONTH), k.get(Calendar.MONTH), weather(c), events(c));
    }

    // ---- Ses ----

    interface Ready { void go(TextToSpeech t); }

    static boolean installed(Context c, String engine) {
        try { c.getPackageManager().getPackageInfo(engine, 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; }
    }

    static List<Voice> voices(TextToSpeech t, boolean tr) {
        List<Voice> out = new ArrayList<>();
        try {
            Set<Voice> all = t.getVoices();
            if (all != null) for (Voice v : all) {
                Set<String> f = v.getFeatures();
                String l = v.getLocale().getLanguage();
                if ((tr ? l.equals("tr") || l.equals("tur") : l.equals("en") || l.equals("eng")) && !v.isNetworkConnectionRequired()
                        && (f == null || !f.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))) out.add(v);
            }
        } catch (RuntimeException ignored) { }
        out.sort((a, b) -> a.getName().compareTo(b.getName()));
        return out;
    }

    /** Sırayla: seçilen ses, Samsung, telefonun varsayılanı, Google. Dili konuşabilen ilk motor kullanılır. */
    static void speak(Context ctx, String s) {
        Context c = ctx.getApplicationContext();
        stop();
        active = true;
        int my = turn;
        boolean tr = tr(c);
        SharedPreferences p = Alarms.prefs(c);
        String chosen = p.getString("engine_" + (tr ? "tr" : "en"), null);
        List<String> order = new ArrayList<>();
        if (chosen != null && installed(c, chosen)) order.add(chosen);
        if (!order.contains(SAMSUNG) && installed(c, SAMSUNG)) order.add(SAMSUNG);
        order.add(null);
        if (!order.contains(GOOGLE) && installed(c, GOOGLE)) order.add(GOOGLE);
        if (musicOn(c)) startMusic(c);
        // Konuşma motoru yanıt vermez ya da takılırsa melodi açık kalmasın
        h.postDelayed(() -> { if (my == turn && tts == null) stop(); }, 15_000);
        h.postDelayed(() -> { if (my == turn) stop(); }, 120_000);
        attempt(c, s, tr, order, 0, my, p.getString("voice_" + (tr ? "tr" : "en"), null), chosen);
    }

    private static void attempt(Context c, String s, boolean tr, List<String> order, int i, int my, String voice, String chosen) {
        if (my != turn) return;
        if (i >= order.size()) { stop(); return; }
        final TextToSpeech[] box = new TextToSpeech[1];
        box[0] = new TextToSpeech(c, st -> h.post(() -> {
            TextToSpeech t = box[0];
            if (my != turn) { t.shutdown(); return; }
            boolean ok = st == TextToSpeech.SUCCESS;
            if (ok) try {
                int l = t.setLanguage(tr ? new Locale("tr", "TR") : Locale.US);
                if (l < 0 && !tr) l = t.setLanguage(Locale.UK);
                ok = l >= 0;
                if (ok && voice != null && order.get(i) != null && order.get(i).equals(chosen))
                    for (Voice v : voices(t, tr)) if (v.getName().equals(voice)) t.setVoice(v);
            } catch (RuntimeException e) { ok = false; }
            if (ok) {
                tts = t;
                t.setAudioAttributes(ALARM);
                t.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { h.postDelayed(() -> { if (my == turn) stop(); }, 1500); }
                    @Override public void onError(String id) { h.post(() -> { if (my == turn) stop(); }); }
                });
                ok = t.speak(s, TextToSpeech.QUEUE_FLUSH, new Bundle(), "brief") == TextToSpeech.SUCCESS;
            }
            if (!ok) { tts = null; t.shutdown(); attempt(c, s, tr, order, i + 1, my, voice, chosen); }
        }), order.get(i));
    }

    /** Bixby'deki gibi konuşmanın arkasında kısık melodi. */
    private static void startMusic(Context c) {
        MediaPlayer m = new MediaPlayer();
        try {
            Uri u = RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_ALARM);
            if (u == null) { m.release(); return; }
            m.setAudioAttributes(ALARM);
            m.setDataSource(c, u);
            m.setLooping(true);
            m.setVolume(0.08f, 0.08f);
            m.prepare();
            m.start();
            music = m;
        } catch (Exception e) { m.release(); }
    }

    /** Bilgilendirme sürüyor mu? Konuşma motoru yanıt vermezse en geç 15 saniyede biter. */
    static boolean active() { return active; }

    static void stop() {
        turn++;
        active = false;
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        if (music != null) { music.release(); music = null; }
    }
    private Briefing() { }
}
