package app.aynaalarm;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Önce telefonun alarmını kapattırır, bilgilendirmeyi okur, sonra görev tamamlanana kadar kendisi çalar.
 * Kapatılamazsa iki ses karışmasın diye o susana kadar sessiz bekler. Ses kısılırsa yeniden açar.
 */
public class RingService extends Service {
    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private ToneGenerator tone;
    private AudioManager audio;
    private PowerManager.WakeLock wake;
    private int oldVolume = -1;
    private static final long CLOSE_MS = 9000;
    private static volatile boolean ours; // kendi sesimiz çalıyor mu
    private boolean running, loud, opened, played;
    private long startedAt;
    private int quiet;
    static final long MAX_MS = 45 * 60_000L;

    static void start(Context c) { start(c, false); }

    static void start(Context c, boolean alarm) {
        long now = System.currentTimeMillis();
        if (Math.abs(now - Alarms.ringingSince(c)) > MAX_MS) Alarms.setRinging(c, now); // yok ya da yarım kalmış eski kayıt
        c.startForegroundService(new Intent(c, RingService.class).putExtra("alarm", alarm));
    }

    static void finish(Context c) {
        Alarms.setRinging(c, 0);
        c.stopService(new Intent(c, RingService.class));
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        boolean again = i != null && i.getBooleanExtra("alarm", false);
        showNotification();
        if (Alarms.ringingSince(this) == 0) { stopSelf(); return START_NOT_STICKY; }
        if (!running) {
            running = true;
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aynaalarm:ring");
            wake.acquire(60 * 60_000L);
            audio = getSystemService(AudioManager.class);
            startedAt = SystemClock.elapsedRealtime();
            Briefing.stop();
            Briefing.prepare(this);
            CloserService.begin(CLOSE_MS);
            h.post(loop);
        } else if (again) CloserService.begin(20_000); // çalarken ikinci bir telefon alarmı geldi
        return START_STICKY;
    }

    private void showNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel("ring_quiet", "Çalan alarm", NotificationManager.IMPORTANCE_LOW);
        ch.setSound(null, null);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
        Notification n = ring(ch.getId(), false);
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(1, n);
    }

    private Notification ring(String channel, boolean fullScreen) {
        PendingIntent pi = PendingIntent.getActivity(this, 1,
                new Intent(this, MirrorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, channel)
                .setSmallIcon(R.drawable.ic_bell).setContentTitle("Uyanma vakti")
                .setContentText("Susturmak için dokun ve aynanın karşısına geç")
                .setCategory(Notification.CATEGORY_ALARM).setOngoing(true)
                .setContentIntent(pi);
        if (fullScreen) b.setFullScreenIntent(pi, true);
        return b.build();
    }

    /** Başka uygulamanın kilit ekranı üstüne açılabilmesi için "üstte görünme" izni gerekir. */
    private void openMirror() {
        opened = true;
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel("ring_full", "Ayna ekranı", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
        nm.notify(2, ring("ring_full", true));
        try { startActivity(new Intent(this, MirrorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (RuntimeException ignored) { }
    }

    /** Bizimki dışında alarm sesi çalan var mı? */
    static boolean otherAlarmPlaying(Context c) {
        int count = 0;
        for (AudioPlaybackConfiguration p : c.getSystemService(AudioManager.class).getActivePlaybackConfigurations())
            if (p.getAudioAttributes().getUsage() == AudioAttributes.USAGE_ALARM) count++;
        return count > (ours ? 1 : 0);
    }

    private void play() {
        for (int type : new int[]{RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE}) {
            MediaPlayer p = new MediaPlayer();
            try {
                Uri u = RingtoneManager.getActualDefaultRingtoneUri(this, type);
                if (u == null) u = RingtoneManager.getDefaultUri(type);
                p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                p.setDataSource(this, u);
                p.setLooping(true);
                p.prepare();
                p.start();
                player = p;
                ours = true;
                return;
            } catch (Exception e) { p.release(); }
        }
        try { tone = new ToneGenerator(AudioManager.STREAM_ALARM, 100); } catch (RuntimeException ignored) { }
    }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            if (System.currentTimeMillis() - Alarms.ringingSince(RingService.this) > MAX_MS) { finish(RingService.this); return; }
            // Ayna ekranı telefonun alarm ekranını örtmesin diye önce onun kapanması beklenir
            boolean waited = SystemClock.elapsedRealtime() - startedAt > CLOSE_MS;
            if (!opened && (!CloserService.on() || CloserService.closed() || waited)) openMirror();
            if (!loud) {
                // Alarm melodisinin döngü arasındaki kısa boşlukları "kapatıldı" sanma
                quiet = otherAlarmPlaying(RingService.this) ? 0 : quiet + 1;
                if (quiet < 6 && !(CloserService.closed() && quiet > 0)) { h.postDelayed(this, 500); return; }
                loud = true;
                oldVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM);
                if (Briefing.enabled(RingService.this)) Briefing.speak(RingService.this, Briefing.text(RingService.this, true));
            }
            try {
                audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            } catch (SecurityException ignored) { }
            // Önce kısık melodiyle bilgilendirme okunur; biter bitmez alarm tam sesle başlar
            if (Briefing.active()) { h.postDelayed(this, 400); return; }
            if (!played) { played = true; play(); }
            if (tone != null) tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 700);
            Vibrator v = getSystemService(Vibrator.class);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE),
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            h.postDelayed(this, 1000);
        }
    };

    @Override public void onDestroy() {
        h.removeCallbacks(loop);
        getSystemService(NotificationManager.class).cancel(2);
        Briefing.stop();
        if (player != null) { player.stop(); player.release(); }
        ours = false;
        if (tone != null) tone.release();
        if (audio != null && oldVolume >= 0)
            try { audio.setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0); } catch (SecurityException ignored) { }
        if (wake != null && wake.isHeld()) wake.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
