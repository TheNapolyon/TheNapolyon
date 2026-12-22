package app.aynaalarm;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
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
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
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
        draw();
    }

    @Override protected void onPause() { unregisterReceiver(changed); super.onPause(); }
    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { draw(); }
    private boolean has(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private void draw() {
        root.removeAllViews();
        root.addView(Ui.text(this, "Ayna Alarm", 30, Ui.TEXT));
        root.addView(Ui.text(this, "Telefonunun alarmı kendi sesiyle çalar. Aynada fotoğrafın çekilmeden susmaz.", 16, Ui.DIM), Ui.lp(this, MP, WC, 4));
        permissions();
        root.addView(card(), Ui.lp(this, MP, WC, 16));
        root.addView(Ui.button(this, "Yeni alarm kur", true, v -> newAlarm()), Ui.lp(this, MP, WC, 20));
        root.addView(Ui.button(this, "Telefonun alarmlarını aç", false, v -> openClock()), Ui.lp(this, MP, WC, 12));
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

    private boolean go(Intent i) {
        if (i == null) return false;
        try { startActivity(i); return true; } catch (RuntimeException e) { return false; }
    }

    /** Önce Saat uygulamasının kendisi, olmazsa Android'in genel alarm ekranı. */
    private void openClock() {
        for (String p : new String[]{"com.sec.android.app.clockpackage", "com.google.android.deskclock"})
            if (go(getPackageManager().getLaunchIntentForPackage(p))) return;
        if (!go(new Intent(AlarmClock.ACTION_SHOW_ALARMS)))
            Toast.makeText(this, "Saat uygulaması açılamadı. Uygulamalar ekranından Saat'i aç.", Toast.LENGTH_LONG).show();
    }

    /** Alarm telefonun Saat uygulamasına kurulur; gün ve Bixby sesi orada seçilir. */
    private void newAlarm() {
        Calendar n = Calendar.getInstance();
        new TimePickerDialog(this, (v, h, m) -> {
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h)
                    .putExtra(AlarmClock.EXTRA_MINUTES, m).putExtra(AlarmClock.EXTRA_SKIP_UI, false);
            if (go(new Intent(i).setPackage("com.sec.android.app.clockpackage")) || go(i))
                Toast.makeText(this, "Kaydet düğmesi görünürse ona bas", Toast.LENGTH_LONG).show();
            else openClock();
        }, n.get(Calendar.HOUR_OF_DAY), n.get(Calendar.MINUTE), true).show();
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

    @SuppressLint("BatteryLife")
    private void permissions() {
        Uri pkg = Uri.parse("package:" + getPackageName());
        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg);
        if (!has(Manifest.permission.CAMERA)) perm("Kamera izni gerekli: aynadaki seni görmek için", details);
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS))
            perm("Bildirim izni gerekli: alarm ekranının açılması için", details);
        if (!closerOn())
            perm("Erişilebilirlik izni gerekli: fotoğraftan sonra telefonun alarmını kapatması için. Listede \"Yüklü uygulamalar\" altında Ayna Alarm'ı aç",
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
