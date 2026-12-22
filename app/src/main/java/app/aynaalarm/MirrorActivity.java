package app.aynaalarm;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.Image;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Size;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.OptIn;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ekranda rastgele bir kod gösterir. Ön kamera ekrana değil karşıya baktığı için
 * bu kodu ancak telefon aynaya tutulduğunda görebilir. Aynı karede yüz de varsa
 * fotoğraf çekilir ve alarm susar.
 */
public class MirrorActivity extends ComponentActivity {
    private static final int MP = ViewGroup.LayoutParams.MATCH_PARENT, WC = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final long FALLBACK_MS = 5 * 60_000L;
    private final Handler h = new Handler(Looper.getMainLooper());
    // Ekran kapanırken işlenen son kare çökmesin diye kapatılmaz
    private static final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final SecureRandom rnd = new SecureRandom();
    private String code;
    private boolean test, cameraOk, cameraStarted;
    private volatile boolean done;
    private boolean solving;
    private LinearLayout root;
    private PreviewView preview;
    private TextView status, statusMirror, fallback;
    private FaceDetector faces;
    private ProcessCameraProvider provider;
    private int tick;
    private int left = 10;
    private TextView brief;
    private volatile boolean closedByUser;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        test = getIntent().getBooleanExtra("test", false) && Alarms.ringingSince(this) == 0;
        if (!test && Alarms.ringingSince(this) == 0) { finish(); return; }
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { if (test || done) { Briefing.stop(); finish(); } }
        });
        code = String.valueOf(100000 + rnd.nextInt(900000));
        build();
        h.post(ticker);
        Briefing.prepare(this);
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
        else startCamera();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        // Deneme ekranı ya da eski sonuç açıkken gerçek alarm çalarsa ekranı yenile
        if ((test || done) && Alarms.ringingSince(this) > 0) recreate();
        else if (done) recreate();
    }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        super.onRequestPermissionsResult(r, p, g);
        if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) startCamera();
        else say("Kamera izni yok. Aşağıdaki sorularla susturabilirsin.");
    }

    private void build() {
        root = Ui.column(this);
        root.setBackgroundColor(Color.WHITE);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = Ui.dp(this, 6);
        root.setPadding(p, p, p, p);
        TextView t = Ui.text(this, "Aynanın karşısına geç, ekranı aynaya tut", 22, Ui.BG);
        t.setGravity(Gravity.CENTER);
        root.addView(t, Ui.lp(this, MP, WC, 12));
        status = Ui.text(this, "Kamera açılıyor…", 16, 0xFF4A5568);
        status.setGravity(Gravity.CENTER);
        root.addView(status, Ui.lp(this, MP, WC, 6));

        ImageView qr = new ImageView(this);
        qr.setContentDescription("Ayna kodu");
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qr.setImageBitmap(qrBitmap(code));
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(MP, 0, 1);
        root.addView(qr, ql);

        // Ters yazılır ki aynadan bakınca düz okunsun
        statusMirror = Ui.text(this, "Kamera açılıyor…", 26, Ui.BG);
        statusMirror.setGravity(Gravity.CENTER);
        statusMirror.setScaleX(-1f);
        statusMirror.setMinLines(2);
        root.addView(statusMirror, Ui.lp(this, MP, WC, 4));

        preview = new PreviewView(this);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        root.addView(preview, Ui.lp(this, Ui.dp(this, 96), Ui.dp(this, 128), 8));

        fallback = Ui.button(this, "Aynayla olmuyor, soru çöz", false, v -> questions());
        fallback.setVisibility(View.GONE);
        root.addView(fallback, Ui.lp(this, MP, WC, 10));
        setContentView(root);
    }

    private static Bitmap qrBitmap(String s) {
        try {
            BitMatrix m = new QRCodeWriter().encode(s, BarcodeFormat.QR_CODE, 1000, 1000,
                    Collections.singletonMap(EncodeHintType.MARGIN, 2));
            int w = m.getWidth(), hh = m.getHeight();
            int[] px = new int[w * hh];
            for (int y = 0; y < hh; y++) for (int x = 0; x < w; x++) px[y * w + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
            return Bitmap.createBitmap(px, w, hh, Bitmap.Config.ARGB_8888);
        } catch (WriterException e) { throw new IllegalStateException(e); }
    }

    /** Karanlık odada ekran parlayıp kodu bozmasın diye parlaklık sırayla değişir. */
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (done || solving) return;
            brightness(new float[]{1f, 0.45f, 0.15f}[tick++ % 3]);
            long since = Alarms.ringingSince(MirrorActivity.this);
            boolean late = since > 0 && System.currentTimeMillis() - since > FALLBACK_MS;
            boolean broken = !cameraOk && tick > 6;
            if (!test && (late || broken)) fallback.setVisibility(View.VISIBLE);
            h.postDelayed(this, 1500);
        }
    };

    private void brightness(float v) {
        WindowManager.LayoutParams l = getWindow().getAttributes();
        l.screenBrightness = v;
        getWindow().setAttributes(l);
    }

    private void say(String s) {
        runOnUiThread(() -> {
            if (done || solving) return;
            status.setText(s); statusMirror.setText(s);
        });
    }

    private void startCamera() {
        if (cameraStarted) return;
        cameraStarted = true;
        try {
            faces = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).setMinFaceSize(0.08f).build());
            ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(this);
            f.addListener(() -> {
                try { provider = f.get(); if (!isDestroyed()) bind(); }
                catch (Exception e) { say("Kamera açılamadı"); }
            }, getMainExecutor());
        } catch (Exception e) { say("Kamera açılamadı"); }
    }

    private void bind() {
        Preview pv = new Preview.Builder().build();
        pv.setSurfaceProvider(preview.getSurfaceProvider());
        ImageAnalysis an = new ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setResolutionSelector(new ResolutionSelector.Builder().setResolutionStrategy(
                        new ResolutionStrategy(new Size(2560, 1920), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                .build();
        an.setAnalyzer(exec, this::analyze);
        provider.unbindAll();
        provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, pv, an);
    }

    private long lastCodeSeen;
    private int pass;

    @OptIn(markerClass = ExperimentalGetImage.class)
    private void analyze(ImageProxy im) {
        Image media = im.getImage();
        if (done || solving || media == null) { im.close(); return; }
        cameraOk = true;
        if (!code.equals(readCode(im))) {
            if (SystemClock.elapsedRealtime() - lastCodeSeen > 1500) say("Ekranı aynaya tut, biraz yaklaş");
            im.close();
            return;
        }
        lastCodeSeen = SystemClock.elapsedRealtime();
        int rot = im.getImageInfo().getRotationDegrees();
        faces.process(InputImage.fromMediaImage(media, rot)).addOnCompleteListener(exec, t -> {
            try {
                if (t.isSuccessful() && !t.getResult().isEmpty()) {
                    if (!done) { done = true; Bitmap photo = photo(im, rot); runOnUiThread(() -> success(photo)); }
                } else say("Aynayı gördüm, şimdi yüzünü göster");
            } finally { im.close(); }
        });
    }

    private static Bitmap photo(ImageProxy im, int rot) {
        try {
            Bitmap b = im.toBitmap();
            Matrix m = new Matrix();
            m.postRotate(rot);
            return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        } catch (RuntimeException e) { return null; }
    }

    private String readCode(ImageProxy im) {
        ImageProxy.PlaneProxy y = im.getPlanes()[0];
        ByteBuffer buf = y.getBuffer();
        int stride = y.getRowStride(), w = im.getWidth(), hh = im.getHeight();
        byte[] d = new byte[stride * hh];
        buf.rewind();
        buf.get(d, 0, Math.min(buf.remaining(), d.length));
        pass = (pass + 1) % 3; // kareler sırayla normal, uzak ve yakın mesafe için
        return MirrorCode.read(d, stride, w, hh, pass);
    }

    private void success(Bitmap photo) {
        done = true;
        if (!test) RingService.finish(this);
        h.postDelayed(() -> { if (!isFinishing() && !isDestroyed()) afterPhoto(); }, 1500);
        if (provider != null) provider.unbindAll();
        brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        root.removeAllViews();
        root.setBackgroundColor(Ui.BG);
        TextView t = Ui.text(this, test ? "Deneme başarılı" : "Günaydın!", 32, Ui.TEXT);
        t.setGravity(Gravity.CENTER);
        root.addView(t, Ui.lp(this, MP, WC, 20));
        ImageView iv = new ImageView(this);
        iv.setContentDescription("Aynadaki fotoğrafın");
        if (photo != null) iv.setImageBitmap(photo);
        root.addView(iv, new LinearLayout.LayoutParams(MP, 0, 1));
        brief = Ui.text(this, "", 17, Ui.TEXT);
        root.addView(brief, Ui.lp(this, MP, WC, 12));
        root.addView(Ui.button(this, "Kapat", true, v -> { closedByUser = true; Briefing.stop(); finish(); }), Ui.lp(this, MP, WC, 16));
    }

    /** Telefonun alarmı baştan kapatılamadıysa: fotoğraftan sonra aradan çekilip onu da kapattırır. */
    private void afterPhoto() {
        Context app = getApplicationContext();
        boolean leftover = !test && RingService.otherAlarmPlaying(this);
        if (Briefing.enabled(this)) {
            brief.setText(Briefing.text(this, false));
            // Kalan alarm varsa önce onun susması beklenir
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (Alarms.ringingSince(app) == 0 && !closedByUser) Briefing.speak(app, Briefing.text(app, true));
            }, leftover ? 6000 : 0);
        }
        if (leftover) { CloserService.begin(20_000); finish(); }
    }

    /** Ayna ya da kamera kullanılamıyorsa: arka arkaya 10 çarpma sorusu. Ses bu sırada çalmaya devam eder. */
    private void questions() {
        solving = true;
        if (provider != null) provider.unbindAll();
        brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        int a = 6 + rnd.nextInt(14), b = 6 + rnd.nextInt(14);
        root.removeAllViews();
        root.setBackgroundColor(Ui.BG);
        TextView n = Ui.text(this, "Kalan soru: " + left, 16, Ui.DIM);
        n.setGravity(Gravity.CENTER);
        root.addView(n, Ui.lp(this, MP, WC, 40));
        TextView q = Ui.text(this, a + " × " + b, 48, Ui.TEXT);
        q.setGravity(Gravity.CENTER);
        root.addView(q, Ui.lp(this, MP, WC, 10));
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setTextSize(32); e.setGravity(Gravity.CENTER); e.setTextColor(Ui.TEXT);
        root.addView(e, Ui.lp(this, MP, WC, 10));
        root.addView(Ui.button(this, "Tamam", true, v -> {
            if (e.getText().toString().equals(String.valueOf(a * b))) {
                if (--left == 0) success(null); else questions();
            } else { e.setText(""); e.setHint("Yanlış, tekrar dene"); }
        }), Ui.lp(this, MP, WC, 16));
        e.requestFocus();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (!test && !done && (k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_MUTE)) return true;
        return super.dispatchKeyEvent(e);
    }

    @Override protected void onDestroy() {
        h.removeCallbacks(ticker);
        super.onDestroy();
    }
}
