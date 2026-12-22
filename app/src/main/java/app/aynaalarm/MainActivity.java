package app.aynaalarm;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int MP = ViewGroup.LayoutParams.MATCH_PARENT, WC = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final String[] D = {"Pt", "Sa", "Ça", "Pe", "Cu", "Ct", "Pz"};
    private LinearLayout root;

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
        Alarms.scheduleAll(this);
        draw();
    }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { draw(); }

    private boolean has(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private void draw() {
        root.removeAllViews();
        root.addView(Ui.text(this, "Ayna Alarm", 30, Ui.TEXT));
        List<Alarms.Alarm> list = Alarms.load(this);
        root.addView(Ui.text(this, nextText(list), 16, Ui.DIM), Ui.lp(this, MP, WC, 4));
        permissions();
        for (Alarms.Alarm a : list) root.addView(card(list, a), Ui.lp(this, MP, WC, 14));
        root.addView(Ui.button(this, "Alarm ekle", true, v -> pick(null)), Ui.lp(this, MP, WC, 20));
        root.addView(Ui.button(this, "Aynayı şimdi dene (ses çalmaz)", false,
                v -> startActivity(new Intent(this, MirrorActivity.class).putExtra("test", true))), Ui.lp(this, MP, WC, 12));
    }

    private String nextText(List<Alarms.Alarm> list) {
        long now = System.currentTimeMillis(), best = Long.MAX_VALUE;
        for (Alarms.Alarm a : list) if (a.on) best = Math.min(best, Alarms.next(a, now));
        if (best == Long.MAX_VALUE) return "Kurulu alarm yok";
        long m = (best - now + 59_999) / 60_000;
        return "Sıradaki alarm " + (m >= 1440 ? m / 1440 + " gün " : "") + (m >= 60 ? m / 60 % 24 + " saat " : "") + m % 60 + " dakika sonra";
    }

    @SuppressLint("BatteryLife")
    private void permissions() {
        Uri pkg = Uri.parse("package:" + getPackageName());
        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg);
        if (!has(Manifest.permission.CAMERA)) perm("Kamera izni gerekli: aynadaki seni görmek için", details);
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS))
            perm("Bildirim izni gerekli: alarm ekranının açılması için", details);
        if (Build.VERSION.SDK_INT >= 34 && !getSystemService(NotificationManager.class).canUseFullScreenIntent())
            perm("Tam ekran izni gerekli: alarmın kilit ekranında açılması için",
                    new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg));
        if (Build.VERSION.SDK_INT >= 31 && !getSystemService(AlarmManager.class).canScheduleExactAlarms())
            perm("Alarm izni gerekli: tam saatinde çalması için", new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg));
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

    private LinearLayout card(List<Alarms.Alarm> list, Alarms.Alarm a) {
        LinearLayout c = Ui.column(this);
        int p = Ui.dp(this, 16);
        c.setPadding(p, p, p, p);
        c.setBackground(Ui.round(this, Ui.CARD, 20));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView time = Ui.text(this, String.format(Locale.ROOT, "%02d:%02d", a.hour, a.minute), 44, a.on ? Ui.TEXT : Ui.DIM);
        time.setOnClickListener(v -> pick(a));
        top.addView(time, new LinearLayout.LayoutParams(0, WC, 1));
        Switch sw = new Switch(this);
        sw.setChecked(a.on);
        sw.setContentDescription("Alarm açık");
        sw.setMinHeight(Ui.dp(this, 48));
        sw.setOnCheckedChangeListener((v, on) -> { a.on = on; commit(list); });
        top.addView(sw);
        c.addView(top);
        LinearLayout days = new LinearLayout(this);
        for (int i = 0; i < 7; i++) {
            int bit = 1 << i;
            boolean sel = (a.days & bit) != 0;
            TextView d = Ui.text(this, D[i], 15, sel ? Ui.BG : Ui.DIM);
            d.setGravity(Gravity.CENTER);
            d.setBackground(Ui.round(this, sel ? Ui.AMBER : 0xFF2A3344, 12));
            d.setOnClickListener(v -> { a.days ^= bit; a.on = true; commit(list); });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1);
            if (i > 0) l.leftMargin = Ui.dp(this, 5);
            days.addView(d, l);
        }
        c.addView(days, Ui.lp(this, MP, WC, 8));
        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.addView(Ui.text(this, a.days == 0 ? "Bir kez çalar" : a.days == 127 ? "Her gün" : "Seçili günlerde", 14, Ui.DIM),
                new LinearLayout.LayoutParams(0, WC, 1));
        TextView del = Ui.text(this, "Sil", 15, 0xFFFF8A80);
        del.setGravity(Gravity.CENTER);
        del.setMinHeight(Ui.dp(this, 48)); del.setMinWidth(Ui.dp(this, 56));
        del.setOnClickListener(v -> new AlertDialog.Builder(this).setMessage("Bu alarm silinsin mi?")
                .setPositiveButton("Sil", (x, y) -> { Alarms.cancel(this, a.id); list.remove(a); commit(list); })
                .setNegativeButton("Vazgeç", null).show());
        foot.addView(del);
        c.addView(foot);
        return c;
    }

    private void commit(List<Alarms.Alarm> list) {
        Alarms.save(this, list);
        Alarms.scheduleAll(this);
        root.post(this::draw);
    }

    private void pick(Alarms.Alarm edit) {
        Calendar n = Calendar.getInstance();
        new TimePickerDialog(this, (v, h, m) -> {
            List<Alarms.Alarm> l = Alarms.load(this);
            Alarms.Alarm t = null;
            int max = 99;
            for (Alarms.Alarm x : l) { max = Math.max(max, x.id); if (edit != null && x.id == edit.id) t = x; }
            if (t == null) { t = new Alarms.Alarm(); t.id = max + 1; l.add(t); }
            t.hour = h; t.minute = m; t.on = true;
            commit(l);
            Toast.makeText(this, nextText(l), Toast.LENGTH_LONG).show();
        }, edit != null ? edit.hour : n.get(Calendar.HOUR_OF_DAY), edit != null ? edit.minute : n.get(Calendar.MINUTE), true).show();
    }
}
