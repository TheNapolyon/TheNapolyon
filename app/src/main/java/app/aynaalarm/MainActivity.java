package app.aynaalarm;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int MP = ViewGroup.LayoutParams.MATCH_PARENT, WC = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final Locale TR = new Locale("tr", "TR");
    private LinearLayout root;
    private final BroadcastReceiver changed = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { Alarms.sync(MainActivity.this); draw(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView s = new ScrollView(this);
        root = Ui.column(this);
        int p = Ui.dp(this, 20);
        root.setPadding(p, p, p, p);
        s.addView(root);
        setContentView(s);
        // İzinler en başta istenir
        List<String> ask = new ArrayList<>();
        if (!has(Manifest.permission.CAMERA)) ask.add(Manifest.permission.CAMERA);
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)) ask.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!has(Manifest.permission.ACCESS_COARSE_LOCATION)) ask.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        if (!has(Manifest.permission.READ_CALENDAR)) ask.add(Manifest.permission.READ_CALENDAR);
        if (b == null && !ask.isEmpty()) requestPermissions(ask.toArray(new String[0]), 1);
    }

    @Override protected void onResume() {
        super.onResume();
        if (Alarms.ringingSince(this) > 0) {
            RingService.start(this);
            startActivity(new Intent(this, MirrorActivity.class));
        }
        registerReceiver(changed, new IntentFilter(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED));
        Alarms.sync(this);
        Briefing.prepare(this);
        draw();
    }

    @Override protected void onPause() { if (Alarms.ringingSince(this) == 0) Briefing.stop(); unregisterReceiver(changed); super.onPause(); }
    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { Briefing.prepare(this); draw(); }
    private boolean has(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private void draw() {
        root.removeAllViews();
        root.addView(Ui.text(this, "Ayna Alarm", 30, Ui.TEXT));
        root.addView(Ui.text(this, "Telefonunun alarmı çalınca onu kapatır, yerine geçer. Buradan alarm kurman gerekmez.", 16, Ui.DIM), Ui.lp(this, MP, WC, 4));
        permissions();
        root.addView(card(), Ui.lp(this, MP, WC, 16));
        root.addView(briefCard(), Ui.lp(this, MP, WC, 14));
        root.addView(Ui.button(this, "Telefonun alarmlarını aç", true, v -> {
            try { startActivity(new Intent(AlarmClock.ACTION_SHOW_ALARMS)); } catch (RuntimeException ignored) { }
        }), Ui.lp(this, MP, WC, 20));
        root.addView(Ui.button(this, "Aynayı şimdi dene (ses çalmaz)", false,
                v -> startActivity(new Intent(this, MirrorActivity.class).putExtra("test", true))), Ui.lp(this, MP, WC, 12));
        String report = Alarms.prefs(this).getString("report", null);
        if (report != null) root.addView(Ui.button(this, "Son alarmın raporunu paylaş", false, v -> startActivity(Intent.createChooser(
                new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Build.MODEL + " Android " + Build.VERSION.RELEASE + "\n" + report),
                "Raporu paylaş"))), Ui.lp(this, MP, WC, 12));
    }

    private boolean closerOn() {
        String l = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return l != null && l.contains(getPackageName() + "/");
    }

    private LinearLayout card() {
        LinearLayout c = Ui.column(this);
        int p = Ui.dp(this, 18);
        c.setPadding(p, p, p, p);
        c.setBackground(Ui.round(this, Ui.CARD, 20));
        boolean on = Alarms.enabled(this);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.text(this, on ? "Ayna görevi açık" : "Ayna görevi kapalı", 17, on ? Ui.AMBER : Ui.DIM), new LinearLayout.LayoutParams(0, WC, 1));
        Switch sw = new Switch(this);
        sw.setChecked(on);
        sw.setContentDescription("Ayna görevi");
        sw.setMinHeight(Ui.dp(this, 48));
        sw.setOnCheckedChangeListener((v, x) -> {
            Alarms.prefs(this).edit().putBoolean("enabled", x).commit();
            Alarms.sync(this);
            root.post(this::draw);
        });
        top.addView(sw);
        c.addView(top);
        long t = Alarms.nextPhoneAlarm(this);
        if (t == 0) {
            c.addView(Ui.text(this, "Kurulu alarm bulunamadı", 22, Ui.TEXT), Ui.lp(this, MP, WC, 8));
            c.addView(Ui.text(this, "Saat uygulamasında bir alarm açtığında burada kendiliğinden görünür.", 15, Ui.DIM), Ui.lp(this, MP, WC, 4));
            return c;
        }
        boolean skip = t == Alarms.skipped(this);
        c.addView(Ui.text(this, new SimpleDateFormat("HH:mm", TR).format(new Date(t)), 56, on && !skip ? Ui.TEXT : Ui.DIM), Ui.lp(this, MP, WC, 4));
        String day = DateUtils.isToday(t) ? "Bugün" : DateUtils.isToday(t - 86_400_000L) ? "Yarın" : new SimpleDateFormat("d MMMM EEEE", TR).format(new Date(t));
        c.addView(Ui.text(this, day + (!on ? ", ayna istemez" : skip ? ", bu seferlik ayna istemez" : ", çalınca ayna ister"), 16, Ui.DIM));
        if (on) c.addView(Ui.button(this, skip ? "Bu alarmda da ayna iste" : "Bu seferlik ayna isteme", false, v -> {
            Alarms.prefs(this).edit().putLong("skip", skip ? 0 : t).commit();
            Alarms.sync(this);
            draw();
        }), Ui.lp(this, MP, WC, 10));
        return c;
    }

    private LinearLayout briefCard() {
        LinearLayout c = Ui.column(this);
        int p = Ui.dp(this, 18);
        c.setPadding(p, p, p, p);
        c.setBackground(Ui.round(this, Ui.CARD, 20));
        boolean on = Briefing.enabled(this), tr = Briefing.tr(this);
        c.addView(toggle("Sesli günaydın", "brief", on));
        if (!on) return c;
        c.addView(Ui.text(this, "Alarmın en başında saati, havayı ve takvimini okur. Bitince alarm tam sesle çalar.", 15, Ui.DIM));
        LinearLayout lang = new LinearLayout(this);
        for (String l : new String[]{"tr", "en"}) {
            boolean sel = l.equals("tr") == tr;
            TextView t = Ui.text(this, l.equals("tr") ? "Türkçe" : "English", 16, sel ? Ui.BG : Ui.TEXT);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Ui.round(this, sel ? Ui.AMBER : 0xFF2A3344, 14));
            t.setOnClickListener(v -> { Alarms.prefs(this).edit().putString("lang", l).commit(); Briefing.stop(); draw(); });
            LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, Ui.dp(this, 50), 1);
            if (l.equals("en")) q.leftMargin = Ui.dp(this, 8);
            lang.addView(t, q);
        }
        c.addView(lang, Ui.lp(this, MP, WC, 10));
        c.addView(toggle("Arkada kısık melodi", "music", Briefing.musicOn(this)), Ui.lp(this, MP, WC, 6));
        c.addView(small("Şimdi dinle", v -> Briefing.speak(this, Briefing.text(this, true))), Ui.lp(this, MP, WC, 6));
        c.addView(small("Sesi seç", v -> pickVoice()), Ui.lp(this, MP, WC, 8));
        c.addView(small("Telefona yeni ses indir", v -> {
            try { startActivity(new Intent("com.android.settings.TTS_SETTINGS")); }
            catch (RuntimeException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        }), Ui.lp(this, MP, WC, 8));
        return c;
    }

    private TextView small(String s, android.view.View.OnClickListener l) {
        TextView t = Ui.button(this, s, false, l);
        t.setTextSize(16);
        t.setBackground(Ui.round(this, 0xFF2A3344, 14));
        return t;
    }

    private LinearLayout toggle(String s, String key, boolean on) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(Ui.text(this, s, 17, Ui.TEXT), new LinearLayout.LayoutParams(0, WC, 1));
        Switch w = new Switch(this);
        w.setChecked(on);
        w.setContentDescription(s);
        w.setMinHeight(Ui.dp(this, 48));
        w.setOnCheckedChangeListener((v, x) -> { Alarms.prefs(this).edit().putBoolean(key, x).commit(); Briefing.stop(); root.post(this::draw); });
        r.addView(w);
        return r;
    }

    /** Samsung ve Google motorlarındaki, seçili dilde yüklü sesleri listeler; dokununca örnek okur. */
    private void pickVoice() {
        List<String> engines = new ArrayList<>();
        for (String e : new String[]{Briefing.SAMSUNG, Briefing.GOOGLE}) if (Briefing.installed(this, e)) engines.add(e);
        collect(engines, 0, new ArrayList<>(), new ArrayList<>());
    }

    private void collect(List<String> engines, int i, List<String> names, List<String[]> values) {
        if (isFinishing() || isDestroyed()) return;
        boolean tr = Briefing.tr(this);
        if (i >= engines.size()) { showVoices(tr, names, values); return; }
        String e = engines.get(i);
        TextToSpeech[] box = new TextToSpeech[1];
        box[0] = new TextToSpeech(getApplicationContext(), st -> root.post(() -> {
            if (st == TextToSpeech.SUCCESS) {
                int n = 0;
                for (Voice v : Briefing.voices(box[0], tr)) {
                    String place = tr ? "" : " (" + v.getLocale().getCountry() + ")";
                    names.add((e.equals(Briefing.SAMSUNG) ? "Samsung sesi " : "Google sesi ") + ++n + place);
                    values.add(new String[]{e, v.getName()});
                }
            }
            box[0].shutdown();
            collect(engines, i + 1, names, values);
        }), e);
    }

    private void showVoices(boolean tr, List<String> names, List<String[]> values) {
        String k = tr ? "tr" : "en";
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(tr ? "Türkçe ses" : "İngilizce ses");
        if (names.isEmpty()) {
            b.setMessage("Bu dilde yüklü ses bulunamadı. \"Telefona yeni ses indir\" ile Samsung sesini indirebilirsin.").setPositiveButton("Tamam", null).show();
            return;
        }
        String cur = Alarms.prefs(this).getString("voice_" + k, "");
        int sel = -1;
        for (int i = 0; i < values.size(); i++) if (values.get(i)[1].equals(cur)) sel = i;
        b.setSingleChoiceItems(names.toArray(new String[0]), sel, (d, i) -> {
            Alarms.prefs(this).edit().putString("engine_" + k, values.get(i)[0]).putString("voice_" + k, values.get(i)[1]).commit();
            Briefing.speak(this, tr ? "Günaydın. Sesim böyle, beğendin mi?" : "Good morning. This is how I sound.");
        }).setPositiveButton("Tamam", (d, i) -> Briefing.stop()).show();
    }

    @SuppressLint("BatteryLife")
    private void permissions() {
        Uri pkg = Uri.parse("package:" + getPackageName());
        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg);
        if (!has(Manifest.permission.CAMERA)) perm("Kamera izni gerekli: aynadaki seni görmek için", details);
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS))
            perm("Bildirim izni gerekli: alarm ekranının açılması için", details);
        if (Briefing.enabled(this) && !has(Manifest.permission.ACCESS_COARSE_LOCATION)) perm("Konum izni gerekli: hava durumunu okuması için", details);
        if (Briefing.enabled(this) && !has(Manifest.permission.READ_CALENDAR)) perm("Takvim izni gerekli: günün işlerini okuması için", details);
        if (!closerOn())
            perm("Erişilebilirlik izni gerekli: telefonun alarmını senin yerine kapatması için. Listede \"Yüklü uygulamalar\" altında Ayna Alarm'ı aç",
                    new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        if (!Settings.canDrawOverlays(this))
            perm("Üstte görünme izni gerekli: telefonun alarm ekranının üstüne açılması için",
                    new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg));
        if (Build.VERSION.SDK_INT >= 34 && !getSystemService(NotificationManager.class).canUseFullScreenIntent())
            perm("Tam ekran izni gerekli: kilit ekranında açılması için",
                    new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg));
        if (Build.VERSION.SDK_INT >= 31 && !getSystemService(AlarmManager.class).canScheduleExactAlarms())
            perm("Alarm izni gerekli: tam saatinde devreye girmesi için", new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg));
        if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))
            perm("Pil kısıtlamasını kaldır: Samsung uygulamayı uyutmasın",
                    new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg));
    }

    private void perm(String s, Intent i) {
        TextView t = Ui.text(this, s + "  ›", 15, Ui.AMBER);
        int p = Ui.dp(this, 14);
        t.setPadding(p, p, p, p);
        t.setBackground(Ui.round(this, 0xFF33291A, 14));
        t.setOnClickListener(v -> startActivity(i));
        root.addView(t, Ui.lp(this, MP, WC, 12));
    }
}
