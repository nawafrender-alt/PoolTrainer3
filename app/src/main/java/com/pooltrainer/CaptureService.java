package com.pooltrainer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.WindowManager;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public class CaptureService extends Service {

    private MediaProjection projection;
    private VirtualDisplay vd;
    private ImageReader reader;
    private HandlerThread ht;
    private Handler handler;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private OverlayView overlay;
    private final Detector detector = new Detector();
    private byte[] bytes;
    private long lastRun = 0, lastGoodAt = 0;
    private OverlayView.Frame lastGood;
    private int capW, capH, screenW, screenH;
    private volatile boolean down = false;
    private FloatingMenu menu;
    private volatile List<float[]> memBalls;
    private volatile long memAt = 0;
    private static final String GAME_PKG = "com.plato.android.mena";
    private SharedPreferences sp;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        if (i == null || "STOP".equals(i.getAction())) {
            doShutdown();
            stopSelf();
            return START_NOT_STICKY;
        }
        startFg();
        if (projection != null) return START_NOT_STICKY;
        int code = i.getIntExtra("code", 0);
        Intent data = i.getParcelableExtra("data");
        if (data == null) { stopSelf(); return START_NOT_STICKY; }
        sp = getSharedPreferences("cfg", Context.MODE_PRIVATE);
        try {
            startCapture(code, data);
        } catch (Throwable t) {
            doShutdown();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startFg() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("pool", "pool", NotificationManager.IMPORTANCE_LOW));
        }
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "pool") : new Notification.Builder(this);
        Notification n = nb.setContentTitle("مساعد البلياردو شغّال")
                .setContentText("للإيقاف افتح التطبيق واضغط إيقاف")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(1, n);
        }
    }

    private void startCapture(int code, Intent data) {
        ht = new HandlerThread("pool-capture");
        ht.start();
        handler = new Handler(ht.getLooper());

        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        float scale = Math.min(1f, 720f / Math.min(screenW, screenH));
        capW = Math.round(screenW * scale);
        capH = Math.round(screenH * scale);

        // الطبقة الشفافة
        overlay = new OverlayView(this);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                screenW, screenH,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                            : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        wm.addView(overlay, lp);

        menu = new FloatingMenu(this, wm, sp, new Runnable() {
            @Override public void run() {
                main.post(new Runnable() { @Override public void run() { doShutdown(); stopSelf(); } });
            }
        }, new Runnable() {
            @Override public void run() { runMemTest(); }
        });
        menu.show();
        startMemThread();

        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = mpm.getMediaProjection(code, data);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                main.post(new Runnable() {
                    @Override public void run() { doShutdown(); stopSelf(); }
                });
            }
        }, handler);

        reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2);
        vd = projection.createVirtualDisplay("pool", capW, capH, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);
        reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            @Override
            public void onImageAvailable(ImageReader r) {
                Image img = null;
                try {
                    img = r.acquireLatestImage();
                    if (img == null) return;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastRun < 70) return;
                    lastRun = now;
                    process(img);
                } catch (Throwable t) {
                    // نتجاهل إطار تالف
                } finally {
                    if (img != null) img.close();
                }
            }
        }, handler);
    }

    private void toast(final String t) {
        main.post(new Runnable() {
            @Override public void run() { android.widget.Toast.makeText(CaptureService.this, t, android.widget.Toast.LENGTH_LONG).show(); }
        });
    }

    private void runMemTest() {
        toast("جاري اختبار الذاكرة... قد ياخذ دقيقة");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    RootMem.Diag d = RootMem.diagnose(GAME_PKG);
                    if (d.hot) {
                        sp.edit().putString("hotStart", Long.toString(d.hotStart)).putLong("hotLen", d.hotLen)
                                .putFloat("ballSize", d.ballSize).apply();
                    }
                    RootMem.writeRootFile("/sdcard/Download/pooltrainer_mem.txt", d.report);
                    toast(d.hot ? "✅ لقيت بيانات الكرات. التقرير: Download/pooltrainer_mem.txt"
                                : "ما لقيت مربعات الكرات. التقرير: Download/pooltrainer_mem.txt");
                } catch (Throwable t) {
                    toast("فشل اختبار الذاكرة: " + t);
                }
            }
        }).start();
    }

    private void startMemThread() {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                int pid = -1, fails = 0;
                while (!down) {
                    int sleep = 800;
                    try {
                        long len = sp.getLong("hotLen", 0);
                        if (sp.getInt("src", 1) != 0 && len > 0) {
                            sleep = 170;
                            if (pid <= 0 || fails > 6) { pid = RootMem.findPid(GAME_PKG); fails = 0; }
                            if (pid > 0) {
                                List<float[]> b = RootMem.readBalls(pid,
                                        Long.parseLong(sp.getString("hotStart", "0")), len, sp.getFloat("ballSize", 0f));
                                if (b != null && !b.isEmpty()) { memBalls = b; memAt = SystemClock.uptimeMillis(); fails = 0; }
                                else fails++;
                            }
                        }
                        Thread.sleep(sleep);
                    } catch (Throwable e) {
                        try { Thread.sleep(500); } catch (Throwable x) { }
                    }
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    /** يدمج كرات الذاكرة (بكسلات الشاشة) مع كرات الشاشة: احتياطي ودقة أعلى للكرات الملتصقة */
    private void mergeMemory(Detector.Result res) {
        List<float[]> mem = memBalls;
        if (mem == null) return;
        float sx = screenW / (float) capW, sy = screenH / (float) capH;
        List<float[]> cap = new ArrayList<float[]>();
        for (float[] m : mem) cap.add(new float[]{m[0] / sx, m[1] / sy});
        // إزاحة متوسطة من المطابقات مع كرات الشاشة
        double ox = 0, oy = 0;
        int n = 0;
        for (float[] m : cap) {
            float best = 1e9f;
            float[] bv = null;
            for (float[] v : res.balls) {
                float dd = (float) Math.hypot(v[0] - m[0], v[1] - m[1]);
                if (dd < best) { best = dd; bv = v; }
            }
            if (bv != null && best < 1.2f * res.r) { ox += bv[0] - m[0]; oy += bv[1] - m[1]; n++; }
        }
        if (n >= 3) {
            for (float[] m : cap) { m[0] += (float) (ox / n); m[1] += (float) (oy / n); }
        }
        List<float[]> out = new ArrayList<float[]>();
        for (float[] m : cap) {
            if (m[0] < res.L + 0.5f * res.r || m[0] > res.R - 0.5f * res.r
                    || m[1] < res.T + 0.5f * res.r || m[1] > res.B - 0.5f * res.r) continue;
            if (Math.hypot(m[0] - res.cx, m[1] - res.cy) < 0.9f * res.r) continue;       // البيضاء
            if (res.ringOk && Math.hypot(m[0] - res.gx, m[1] - res.gy) < 1.0f * res.r) continue; // دائرة الاصطدام
            boolean dup = false;
            for (float[] o : out) if (Math.hypot(o[0] - m[0], o[1] - m[1]) < 0.6f * res.r) { dup = true; break; }
            if (!dup) out.add(m);
        }
        int src = sp.getInt("src", 1);
        if (src == 2 || out.size() >= res.balls.size()) {
            if (!out.isEmpty() || src == 2) res.balls = out;
        }
    }

    private void process(Image img) {
        Image.Plane p = img.getPlanes()[0];
        ByteBuffer buf = p.getBuffer();
        int rs = p.getRowStride();
        int need = buf.remaining();
        if (bytes == null || bytes.length != need) bytes = new byte[need];
        buf.get(bytes);

        Detector.Cfg cfg = new Detector.Cfg();
        cfg.radiusScale = 0.7f + sp.getInt("radius", 30) / 100f;
        cfg.wallAdjust = (sp.getInt("wall", 20) - 20) * 0.5f;
        int bounces = sp.getInt("bounces", 3);

        Detector.Result res = detector.analyze(bytes, capW, capH, rs, cfg);
        if (sp.getInt("src", 1) != 0 && res.tableOk && res.aimOk
                && SystemClock.uptimeMillis() - memAt < 600) {
            mergeMemory(res);
        }
        List<TrajectoryPredictor.Seg> segs = Planner.plan(res, bounces, sp.getInt("power", 50), sp.getBoolean("long", true),
                0.5f + sp.getInt("wallE", 40) / 100f, 0.7f + sp.getInt("wallKt", 30) / 100f);

        OverlayView.Frame f = new OverlayView.Frame();
        f.sx = screenW / (float) capW;
        f.sy = screenH / (float) capH;
        f.segs = segs;
        f.det = res;
        f.offX = sp.getInt("offx", 20) - 20;
        f.offY = sp.getInt("offy", 20) - 20;
        f.debug = sp.getBoolean("debug", false);
        f.showObj = sp.getBoolean("obj", true);

        long now = SystemClock.uptimeMillis();
        if (res.aimOk && segs.size() > 0) {
            lastGood = f;
            lastGoodAt = now;
            overlay.setFrame(f);
        } else if (lastGood != null && now - lastGoodAt < 350) {
            lastGood.debug = f.debug;
            overlay.setFrame(lastGood);       // نثبّت الرسم لحظة عشان ما يومض
        } else {
            overlay.setFrame(f);              // بدون مسار، وفي وضع التصحيح يرسم الكشف
        }
    }

    private void doShutdown() {
        if (down) return;
        down = true;
        try { if (reader != null) reader.setOnImageAvailableListener(null, null); } catch (Throwable t) { }
        try { if (vd != null) vd.release(); } catch (Throwable t) { }
        try { if (reader != null) reader.close(); } catch (Throwable t) { }
        try { if (projection != null) projection.stop(); } catch (Throwable t) { }
        try { if (menu != null) menu.remove(); } catch (Throwable t) { }
        try { if (overlay != null && wm != null) wm.removeView(overlay); } catch (Throwable t) { }
        try { if (ht != null) ht.quitSafely(); } catch (Throwable t) { }
        overlay = null;
    }

    @Override
    public void onDestroy() {
        doShutdown();
        super.onDestroy();
    }
}
