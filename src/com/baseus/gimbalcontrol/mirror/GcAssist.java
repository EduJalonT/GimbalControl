package com.baseus.gimbalcontrol.mirror;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.BatteryManager;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SearchEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Asistentes del visor: disparador remoto (volumen / control Bluetooth), cuadrícula de tercios,
 * nivel del horizonte, histograma y alertas de batería y almacenamiento.
 */
public final class GcAssist {
    private GcAssist() {}

    static final String K_GRID = "grid", K_LEVEL = "level", K_HIST = "hist", K_SHUTTER = "shutter", K_ALERTS = "alerts";
    private static final String TAG_OVERLAY = "gc_assist_overlay";
    private static final String TAG_BANNER = "gc_assist_banner";
    private static final String[] ANCHORS = {"siv_settings", "longan_fpv_camera", "lp_camera_playback"};

    private static WeakReference<Activity> current = new WeakReference<>(null);
    private static final Handler ui = new Handler(Looper.getMainLooper());

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("gc_assist", Context.MODE_PRIVATE);
    }

    static boolean on(Context c, String k) {
        boolean def = K_SHUTTER.equals(k) || K_ALERTS.equals(k);
        return prefs(c).getBoolean(k, def);
    }

    private static int resId(Context c, String name, String type) {
        return c.getResources().getIdentifier(name, type, c.getPackageName());
    }

    private static View find(Activity a, String name) {
        int id = resId(a, name, "id");
        return id != 0 ? a.getWindow().getDecorView().findViewById(id) : null;
    }

    static float anchorRotation(Activity a) {
        for (String n : ANCHORS) {
            View v = find(a, n);
            if (v != null) return v.getRotation();
        }
        return 0f;
    }

    // ================= ciclo de vida =================

    static void attach(final Activity a) {
        current = new WeakReference<>(a);
        wrapWindow(a);
        setupButton(a);
        GcPositions.setupButton(a);
        Overlay ov = overlay(a, true);
        if (ov != null) ov.refresh();
        Alerts.start(a);
    }

    static void detach(Activity a) {
        if (current.get() == a) current = new WeakReference<>(null);
        Overlay ov = overlay(a, false);
        if (ov != null) ov.stop();
        Alerts.stop();
    }

    // ================= botón del panel =================

    private static void setupButton(final Activity a) {
        final View btn = find(a, "gc_assist_btn");
        if (!(btn instanceof ImageView)) {
            final View root = a.getWindow().getDecorView();
            root.post(() -> { if (current.get() == a && find(a, "gc_assist_btn") instanceof ImageView) setupButton(a); });
            return;
        }
        if (btn.getTag() == null) {
            btn.setTag("gc_assist");
            btn.setClickable(true);
            btn.setOnClickListener(v -> showMenu(a));
            View anchor = null;
            for (String n : ANCHORS) { anchor = find(a, n); if (anchor != null) break; }
            final View fa = anchor;
            if (fa != null) {
                btn.getViewTreeObserver().addOnPreDrawListener(() -> {
                    float r = fa.getRotation();
                    if (btn.getRotation() != r) btn.setRotation(r);
                    return true;
                });
            }
        }
        styleButton((ImageView) btn);
    }

    private static void styleButton(ImageView b) {
        Context c = b.getContext();
        boolean any = on(c, K_GRID) || on(c, K_LEVEL) || on(c, K_HIST) || on(c, K_SHUTTER) || on(c, K_ALERTS);
        int d = resId(c, any ? "gc_assist_on" : "gc_assist_off", "drawable");
        if (d != 0) b.setImageResource(d);
        b.setContentDescription("Asistentes del visor");
    }

    private static void showMenu(final Activity a) {
        final String[] keys = {K_GRID, K_LEVEL, K_HIST, K_SHUTTER, K_ALERTS};
        String[] labels = {
                "Cuadrícula de tercios",
                "Nivel del horizonte",
                "Histograma",
                "Disparar con volumen o control Bluetooth",
                "Alertas de batería y almacenamiento"
        };
        final boolean[] state = new boolean[keys.length];
        for (int i = 0; i < keys.length; i++) state[i] = on(a, keys[i]);
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Asistentes del visor")
                .setMultiChoiceItems(labels, state, (dlg, which, checked) -> {
                    state[which] = checked;
                    prefs(a).edit().putBoolean(keys[which], checked).apply();
                    View b = find(a, "gc_assist_btn");
                    if (b instanceof ImageView) styleButton((ImageView) b);
                    Overlay ov = overlay(a, true);
                    if (ov != null) ov.refresh();
                    if (K_ALERTS.equals(keys[which])) { Alerts.stop(); Alerts.start(a); }
                })
                .setPositiveButton("Listo", null)
                .show();
    }

    // ================= disparador remoto =================

    private static long lastShot;

    static boolean isShutterKey(int k) {
        return k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN
                || k == KeyEvent.KEYCODE_CAMERA || k == KeyEvent.KEYCODE_ENTER
                || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_DPAD_CENTER
                || k == KeyEvent.KEYCODE_HEADSETHOOK || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || k == KeyEvent.KEYCODE_MEDIA_PLAY;
    }

    /** Pulsa el botón de disparo/grabar del visor abierto. Se puede llamar desde cualquier hilo. */
    static void shutter() {
        final Activity a = current.get();
        if (a == null) return;
        a.runOnUiThread(() -> {
            long now = SystemClock.uptimeMillis();
            if (now - lastShot < 700) return;
            lastShot = now;
            String[] ids = {"siv_camera_button", "longan_camera_controll_record", "longan_camera_controll_photo"};
            for (String n : ids) {
                View v = find(a, n);
                if (v != null && v.isShown() && v.isEnabled()) {
                    v.performClick();
                    return;
                }
            }
        });
    }

    private static void wrapWindow(Activity a) {
        Window w = a.getWindow();
        Window.Callback cb = w.getCallback();
        if (cb instanceof KeyWrap || cb == null) return;
        w.setCallback(new KeyWrap(cb, a));
    }

    private static final class KeyWrap implements Window.Callback {
        final Window.Callback d;
        final Context ctx;
        KeyWrap(Window.Callback d, Context ctx) { this.d = d; this.ctx = ctx; }

        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            if (isShutterKey(e.getKeyCode()) && on(ctx, K_SHUTTER)) {
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) shutter();
                return true;
            }
            return d.dispatchKeyEvent(e);
        }
        @Override public boolean dispatchKeyShortcutEvent(KeyEvent e) { return d.dispatchKeyShortcutEvent(e); }
        @Override public boolean dispatchTouchEvent(MotionEvent e) { return d.dispatchTouchEvent(e); }
        @Override public boolean dispatchTrackballEvent(MotionEvent e) { return d.dispatchTrackballEvent(e); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) { return d.dispatchGenericMotionEvent(e); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent e) { return d.dispatchPopulateAccessibilityEvent(e); }
        @Override public View onCreatePanelView(int f) { return d.onCreatePanelView(f); }
        @Override public boolean onCreatePanelMenu(int f, Menu m) { return d.onCreatePanelMenu(f, m); }
        @Override public boolean onPreparePanel(int f, View v, Menu m) { return d.onPreparePanel(f, v, m); }
        @Override public boolean onMenuOpened(int f, Menu m) { return d.onMenuOpened(f, m); }
        @Override public boolean onMenuItemSelected(int f, MenuItem i) { return d.onMenuItemSelected(f, i); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams p) { d.onWindowAttributesChanged(p); }
        @Override public void onContentChanged() { d.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean h) { d.onWindowFocusChanged(h); }
        @Override public void onAttachedToWindow() { d.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { d.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int f, Menu m) { d.onPanelClosed(f, m); }
        @Override public boolean onSearchRequested() { return d.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent e) { return d.onSearchRequested(e); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback c) { return d.onWindowStartingActionMode(c); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback c, int t) { return d.onWindowStartingActionMode(c, t); }
        @Override public void onActionModeStarted(ActionMode m) { d.onActionModeStarted(m); }
        @Override public void onActionModeFinished(ActionMode m) { d.onActionModeFinished(m); }
        @Override public void onPointerCaptureChanged(boolean c) { d.onPointerCaptureChanged(c); }
    }

    // ================= capa: cuadrícula, nivel, histograma =================

    private static Overlay overlay(Activity a, boolean create) {
        ViewGroup content = a.findViewById(android.R.id.content);
        if (content == null) return null;
        View v = content.findViewWithTag(TAG_OVERLAY);
        if (v instanceof Overlay) { v.bringToFront(); return (Overlay) v; }
        if (!create) return null;
        Overlay o = new Overlay(a);
        o.setTag(TAG_OVERLAY);
        content.addView(o, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return o;
    }

    static final class Overlay extends View implements SensorEventListener {
        final Activity act;
        final float dn;
        final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint level = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean grid, lvl, hist;
        float downAngle = Float.NaN;          // ángulo de la gravedad en pantalla (grados, 90 = abajo)
        final float[] bins = new float[64];
        boolean haveHist;
        Bitmap sample;
        boolean copying;
        final Runnable histTick = this::sampleHistogram;
        SensorManager sm;

        Overlay(Activity a) {
            super(a);
            act = a;
            dn = a.getResources().getDisplayMetrics().density;
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.setColor(0x73FFFFFF);
            line.setStrokeWidth(Math.max(1f, dn));
            level.setStrokeWidth(2.5f * dn);
            level.setStrokeCap(Paint.Cap.ROUND);
            text.setColor(Color.WHITE);
            text.setTextSize(13 * dn);
            text.setTextAlign(Paint.Align.CENTER);
            text.setShadowLayer(3 * dn, 0, 0, 0xAA000000);
            box.setColor(0xC71C1B13);
            bar.setColor(0xE6FFFFFF);
        }

        @Override public boolean onTouchEvent(MotionEvent e) { return false; }

        void refresh() {
            grid = on(act, K_GRID);
            lvl = on(act, K_LEVEL);
            hist = on(act, K_HIST);
            setVisibility(grid || lvl || hist ? VISIBLE : GONE);
            if (sm == null) sm = (SensorManager) act.getSystemService(Context.SENSOR_SERVICE);
            if (sm != null) {
                sm.unregisterListener(this);
                if (lvl) {
                    Sensor g = sm.getDefaultSensor(Sensor.TYPE_GRAVITY);
                    if (g == null) g = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                    if (g != null) sm.registerListener(this, g, SensorManager.SENSOR_DELAY_UI);
                }
            }
            removeCallbacks(histTick);
            if (hist) post(histTick);
            bringToFront();
            invalidate();
        }

        void stop() {
            if (sm != null) sm.unregisterListener(this);
            removeCallbacks(histTick);
        }

        @Override protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override public void onSensorChanged(SensorEvent e) {
            float gx = e.values[0], gy = e.values[1];
            int rot = act.getDisplay() != null ? act.getDisplay().getRotation() : 1;
            float dx, dy;                                   // "abajo" en coordenadas de pantalla
            switch (rot) {
                case 1: dx = -gy; dy = -gx; break;          // ROTATION_90
                case 2: dx = gx; dy = -gy; break;           // ROTATION_180
                case 3: dx = gy; dy = gx; break;            // ROTATION_270
                default: dx = -gx; dy = gy; break;          // ROTATION_0
            }
            if (Math.hypot(dx, dy) < 2) return;             // teléfono casi plano: sin referencia
            float ang = (float) Math.toDegrees(Math.atan2(dy, dx));
            if (Float.isNaN(downAngle)) downAngle = ang;
            else {
                float diff = ang - downAngle;
                while (diff > 180) diff -= 360;
                while (diff < -180) diff += 360;
                downAngle += diff * 0.25f;                  // suavizado
            }
            invalidate();
        }

        @Override public void onAccuracyChanged(Sensor s, int a) {}

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (grid) {
                for (int i = 1; i <= 2; i++) {
                    c.drawLine(w * i / 3f, 0, w * i / 3f, h, line);
                    c.drawLine(0, h * i / 3f, w, h * i / 3f, line);
                }
            }
            float rot = anchorRotation(act);
            if (lvl && !Float.isNaN(downAngle)) {
                float nearest = Math.round(downAngle / 90f) * 90f;
                float dev = downAngle - nearest;
                boolean ok = Math.abs(dev) < 0.8f;
                float cx = w / 2f, cy = h / 2f;
                float half = Math.min(w, h) * 0.22f;
                double t = Math.toRadians(downAngle - 90);   // dirección del horizonte real
                float ux = (float) Math.cos(t), uy = (float) Math.sin(t);
                // referencia fija (eje de la pantalla más cercano)
                double tr = Math.toRadians(nearest - 90);
                float rx = (float) Math.cos(tr), ry = (float) Math.sin(tr);
                level.setColor(0x80FFFFFF);
                c.drawLine(cx - rx * half * 1.15f, cy - ry * half * 1.15f, cx - rx * half * 0.85f, cy - ry * half * 0.85f, level);
                c.drawLine(cx + rx * half * 0.85f, cy + ry * half * 0.85f, cx + rx * half * 1.15f, cy + ry * half * 1.15f, level);
                level.setColor(ok ? 0xFFFFF000 : Color.WHITE);
                c.drawLine(cx - ux * half, cy - uy * half, cx + ux * half, cy + uy * half, level);
                c.save();
                c.rotate(rot, cx, cy);
                text.setColor(ok ? 0xFFFFF000 : Color.WHITE);
                c.drawText(String.format(java.util.Locale.US, "%.1f°", Math.abs(dev)), cx, cy - 14 * dn, text);
                c.restore();
            }
            if (hist && haveHist) {
                float bw = 128 * dn, bh = 56 * dn;
                float cx = w / 2f, cy = 16 * dn + bh / 2f;
                c.save();
                c.rotate(rot, cx, cy);
                RectF r = new RectF(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f);
                c.drawRoundRect(r, 12 * dn, 12 * dn, box);
                float pad = 8 * dn;
                float max = 0;
                for (float v : bins) max = Math.max(max, v);
                if (max > 0) {
                    float step = (bw - 2 * pad) / bins.length;
                    for (int i = 0; i < bins.length; i++) {
                        float hh = (bh - 2 * pad) * (bins[i] / max);
                        float x = r.left + pad + i * step;
                        c.drawRect(x, r.bottom - pad - hh, x + step * 0.85f, r.bottom - pad, bar);
                    }
                }
                c.restore();
            }
        }

        private View findPreview(View v, View best) {
            if (v == this || v.getVisibility() != VISIBLE) return best;
            if (v instanceof TextureView || v instanceof SurfaceView) {
                if (best == null || (long) v.getWidth() * v.getHeight() > (long) best.getWidth() * best.getHeight()) return v;
                return best;
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) best = findPreview(g.getChildAt(i), best);
            }
            return best;
        }

        private void sampleHistogram() {
            if (!hist || !isAttachedToWindow()) return;
            postDelayed(histTick, 500);
            if (copying) return;
            View p = findPreview(act.getWindow().getDecorView(), null);
            if (p == null || p.getWidth() <= 0 || p.getHeight() <= 0) return;
            int sw = 96, sh = Math.max(1, 96 * p.getHeight() / p.getWidth());
            try {
                if (p instanceof TextureView) {
                    TextureView tv = (TextureView) p;
                    if (!tv.isAvailable()) return;
                    if (sample == null || sample.getWidth() != sw || sample.getHeight() != sh) sample = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
                    tv.getBitmap(sample);
                    compute(sample);
                } else {
                    SurfaceView sv = (SurfaceView) p;
                    if (sv.getHolder().getSurface() == null || !sv.getHolder().getSurface().isValid()) return;
                    final Bitmap bm = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
                    copying = true;
                    PixelCopy.request(sv, bm, res -> {
                        copying = false;
                        if (res == PixelCopy.SUCCESS) compute(bm);
                    }, new Handler(Looper.getMainLooper()));
                }
            } catch (Throwable t) {
                copying = false;
            }
        }

        private void compute(Bitmap b) {
            int n = b.getWidth() * b.getHeight();
            int[] px = new int[n];
            b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
            java.util.Arrays.fill(bins, 0);
            for (int p : px) {
                int r = (p >> 16) & 255, g = (p >> 8) & 255, bl = p & 255;
                int y = (r * 77 + g * 150 + bl * 29) >> 8;
                bins[y >> 2]++;
            }
            haveHist = true;
            invalidate();
        }
    }

    // ================= alertas =================

    static final class Alerts {
        private static Runnable tick;
        private static int lastPhone = 9, lastGimbal = 9, lastStorage = 9;   // nivel de alerta ya mostrado
        private static long lastPhoneAt, lastGimbalAt, lastStorageAt;
        private static final long REPEAT = 10 * 60 * 1000L;

        static void start(final Activity a) {
            stop();
            tick = new Runnable() {
                @Override public void run() {
                    if (current.get() != a) return;
                    check(a);
                    ui.postDelayed(this, 15000);
                }
            };
            ui.postDelayed(tick, 3000);
        }

        static void stop() {
            if (tick != null) ui.removeCallbacks(tick);
            tick = null;
        }

        /** Nivel de batería del gimbal leído del indicador del visor: 0..4, o -1 si no se sabe. */
        static int gimbalLevel(Activity a) {
            View v = find(a, "iv_battery");
            if (!(v instanceof ImageView) || !v.isShown()) return -1;
            ImageView iv = (ImageView) v;
            if (iv.getAnimation() != null) return 0;   // la app parpadea el icono cuando está agotada
            Drawable d = iv.getDrawable();
            if (d == null || d.getConstantState() == null) return -1;
            String[] names = {"lp_ic_battery_lv1", "lp_ic_battery_lv2", "lp_ic_battery_lv4", "lp_ic_battery_lv3"};
            int[] levels = {1, 2, 3, 4};
            for (int i = 0; i < names.length; i++) {
                int id = resId(a, names[i], "drawable");
                if (id == 0) continue;
                Drawable r = a.getDrawable(id);
                if (r != null && d.getConstantState().equals(r.getConstantState())) return levels[i];
            }
            return -1;
        }

        static void check(Activity a) {
            Intent bi = a.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int pct = -1;
            boolean charging = false;
            if (bi != null) {
                int lv = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), sc = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (lv >= 0 && sc > 0) pct = lv * 100 / sc;
                int st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
            }
            long freeMb = -1;
            try {
                StatFs fs = new StatFs(Environment.getExternalStorageDirectory().getPath());
                freeMb = fs.getAvailableBytes() / (1024L * 1024L);
            } catch (Throwable ignored) {}
            int gl = gimbalLevel(a);

            String alert = null;
            long now = SystemClock.elapsedRealtime();
            if (on(a, K_ALERTS)) {
                int ps = pct < 0 || charging ? 9 : (pct <= 5 ? 0 : (pct <= 15 ? 1 : 9));
                if (ps < 9 && (ps < lastPhone || now - lastPhoneAt > REPEAT)) {
                    alert = ps == 0 ? "Batería del teléfono agotándose (" + pct + "%)" : "Batería del teléfono baja (" + pct + "%)";
                    lastPhoneAt = now;
                }
                lastPhone = ps;
                int gs = gl < 0 ? 9 : (gl == 0 ? 0 : (gl == 1 ? 1 : 9));
                if (alert == null && gs < 9 && (gs < lastGimbal || now - lastGimbalAt > REPEAT)) {
                    alert = gs == 0 ? "Batería del gimbal agotada: cárgalo" : "Batería del gimbal baja";
                    lastGimbalAt = now;
                }
                if (alert != null || gs >= lastGimbal || gs == 9) lastGimbal = gs;
                int ss = freeMb < 0 ? 9 : (freeMb < 500 ? 0 : (freeMb < 2048 ? 1 : 9));
                if (alert == null && ss < 9 && (ss < lastStorage || now - lastStorageAt > REPEAT)) {
                    alert = ss == 0 ? "Almacenamiento casi lleno (" + freeMb + " MB libres)"
                            : String.format(java.util.Locale.US, "Poco espacio libre (%.1f GB)", freeMb / 1024f);
                    lastStorageAt = now;
                }
                if (alert != null || ss >= lastStorage || ss == 9) lastStorage = ss;
            }
            if (alert != null) banner(a, alert, true);
            lastPct = pct; lastCharging = charging; lastGimbal2 = gl; lastFree = freeMb;
            GcMirrorService.sendStatus(encodeStatus(pct, charging, gl, freeMb, alert, true));
        }

        static int lastPct = -1, lastGimbal2 = -1;
        static boolean lastCharging;
        static long lastFree = -1;

        /** Reenvía el estado con un aviso informativo (p. ej. respuesta a una orden de la tablet). */
        static void note(String msg) {
            GcMirrorService.sendStatus(encodeStatus(lastPct, lastCharging, lastGimbal2, lastFree, msg, false));
        }

        static void banner(final Activity a, String msg, boolean warn) {
            ViewGroup content = a.findViewById(android.R.id.content);
            if (content == null) return;
            View old = content.findViewWithTag(TAG_BANNER);
            if (old != null) content.removeView(old);
            float d = a.getResources().getDisplayMetrics().density;
            final TextView t = new TextView(a);
            t.setTag(TAG_BANNER);
            t.setText(warn ? "⚠  " + msg : msg);
            t.setTextColor(0xFF1E1C00);
            t.setTextSize(14);
            t.setGravity(Gravity.CENTER);
            t.setPadding((int) (18 * d), (int) (10 * d), (int) (18 * d), (int) (10 * d));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFFFFF000);
            bg.setCornerRadius(24 * d);
            t.setBackground(bg);
            t.setElevation(8 * d);
            t.setRotation(anchorRotation(a));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            content.addView(t, lp);
            t.setOnClickListener(v -> content.removeView(t));
            t.postDelayed(() -> { if (t.getParent() == content) content.removeView(t); }, 7000);
        }
    }

    /** Estado que se manda a la tablet. */
    static byte[] encodeStatus(int pct, boolean charging, int gimbal, long freeMb, String msg, boolean warn) {
        byte[] al = msg != null ? msg.getBytes(StandardCharsets.UTF_8) : new byte[0];
        ByteBuffer b = ByteBuffer.allocate(1 + 1 + 1 + 8 + 1 + 1 + 1 + 2 + al.length);
        b.put((byte) pct).put((byte) (charging ? 1 : 0)).put((byte) gimbal).putLong(freeMb)
                .put((byte) GcPositions.count).put((byte) (GcPositions.running ? 1 : 0)).put((byte) (warn ? 1 : 0))
                .putShort((short) al.length).put(al);
        return b.array();
    }
}
