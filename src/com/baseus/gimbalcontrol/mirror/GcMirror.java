package com.baseus.gimbalcontrol.mirror;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/** Punto de entrada del espejado: botón en los visores, código de emparejamiento e inyección táctil. */
public final class GcMirror {
    private static final String[] VIEWFINDERS = {
            "com.dy.capture.activity.CameraControlActivity",
            "cap.phone.preview.CAPLPPreviewActivity"
    };
    private static final String TAG_BUTTON = "gc_mirror_button";

    static volatile WeakReference<Activity> resumed = new WeakReference<>(null);
    private static Context app;

    private GcMirror() {}

    public static void install(Application application) {
        app = application.getApplicationContext();
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityResumed(Activity a) {
                resumed = new WeakReference<>(a);
                if (isViewfinder(a)) { addButton(a); fixBleStatus(a); GcAssist.attach(a); }
            }
            @Override public void onActivityPaused(Activity a) {
                if (resumed.get() == a) resumed = new WeakReference<>(null);
                if (isViewfinder(a)) GcAssist.detach(a);
            }
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
    }

    /** Desde Más: abrir el receptor en la tablet. */
    public static void openViewer(Activity a) {
        a.startActivity(new Intent(a, GcMirrorViewerActivity.class));
    }

    static boolean isViewfinder(Activity a) {
        String n = a.getClass().getName();
        for (String v : VIEWFINDERS) if (v.equals(n)) return true;
        return false;
    }

    // ---------- código de emparejamiento ----------

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("gc_mirror", Context.MODE_PRIVATE);
    }

    static String hostCode(Context c) {
        SharedPreferences p = prefs(c);
        String code = p.getString("host_code", null);
        if (code == null) {
            code = GcProto.newCode();
            p.edit().putString("host_code", code).apply();
        }
        return code;
    }

    static String renewHostCode(Context c) {
        String code = GcProto.newCode();
        prefs(c).edit().putString("host_code", code).apply();
        return code;
    }

    static String pretty(String code) {
        return code.length() == 6 ? code.substring(0, 3) + " " + code.substring(3) : code;
    }

    // ---------- botón en el visor ----------

    private static final String[] ANCHORS = {"siv_settings", "longan_fpv_camera", "lp_camera_playback"};

    private static int resId(Context c, String name, String type) {
        return c.getResources().getIdentifier(name, type, c.getPackageName());
    }

    /** El aviso "Bluetooth no está conectado" gira con el teléfono. Se mantiene en el mismo borde que
     *  le asigna la app, pero centrado a lo largo de ese borde y siempre dentro de la pantalla. */
    private static void fixBleStatus(Activity a) {
        View root = a.getWindow().getDecorView();
        for (String name : new String[]{"ble_status_view", "lp_ble_status_view"}) {
            int id = resId(a, name, "id");
            final View v = id != 0 ? root.findViewById(id) : null;
            if (v == null || v.getTag(id) != null) continue;
            v.setTag(id, Boolean.TRUE);
            final boolean bc01 = name.equals("ble_status_view");
            final float origP = 25f * a.getResources().getDisplayMetrics().density;   // pivote del BC02
            v.getViewTreeObserver().addOnPreDrawListener(() -> {
                centerBle(v, bc01, origP);
                return true;
            });
        }
    }

    private static void centerBle(View v, boolean bc01, float origP) {
        if (!(v.getParent() instanceof View)) return;
        View p = (View) v.getParent();
        float w = v.getWidth(), h = v.getHeight(), pw = p.getWidth(), ph = p.getHeight();
        if (w <= 0 || h <= 0 || pw <= 0 || ph <= 0) return;
        float dn = v.getResources().getDisplayMetrics().density;
        float r = v.getRotation() % 360f;
        if (r > 180f) r -= 360f;
        if (r <= -180f) r += 360f;
        int q = Math.round(r / 90f);            // -2..2 → orientación más cercana
        float l = v.getLeft(), tp = v.getTop();
        float cx, cy;
        if (q == -1 || q == 1) {
            // vertical: el texto corre a lo largo del alto de la pantalla
            cy = ph / 2f;
            if (bc01) cx = q == -1 ? l + 45f * dn + h / 2f : v.getRight() - h / 2f;
            else {
                float px = origP, py = origP;
                cx = q == -1 ? l + px - py + h / 2f : l + px + py - h / 2f;
            }
            cx = Math.max(h / 2f, Math.min(pw - h / 2f, cx));
        } else {
            cx = pw / 2f;
            if (bc01) cy = tp + h / 2f;
            else cy = (q == 0) ? tp + h / 2f : tp + 2f * origP - h / 2f;
            cy = Math.max(h / 2f, Math.min(ph - h / 2f, cy));
        }
        float tx = cx - (l + w / 2f), ty = cy - (tp + h / 2f);
        if (v.getPivotX() != w / 2f || v.getPivotY() != h / 2f) { v.setPivotX(w / 2f); v.setPivotY(h / 2f); }
        if (Math.abs(v.getTranslationX() - tx) > 0.5f) v.setTranslationX(tx);
        if (Math.abs(v.getTranslationY() - ty) > 0.5f) v.setTranslationY(ty);
    }
    private static void addButton(final Activity a) {
        View root = a.getWindow().getDecorView();
        int id = resId(a, "gc_mirror_btn", "id");
        final View btn = id != 0 ? root.findViewById(id) : null;
        if (!(btn instanceof ImageView)) {
            root.post(() -> { if (resumed.get() == a && root.findViewById(id) instanceof ImageView) addButton(a); });
            return;
        }
        if (btn.getTag() == null) {
            btn.setTag(TAG_BUTTON);
            btn.setClickable(true);
            btn.setOnClickListener(v -> onButton(a));
            View anchor = null;
            for (String n : ANCHORS) {
                int aid = resId(a, n, "id");
                View v = aid != 0 ? root.findViewById(aid) : null;
                if (v != null) { anchor = v; break; }
            }
            final View fa = anchor;
            if (fa != null) {
                btn.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                    @Override public boolean onPreDraw() {
                        float r = fa.getRotation();
                        if (btn.getRotation() != r) btn.setRotation(r);
                        return true;
                    }
                });
            }
        }
        styleButton((ImageView) btn);
    }

    static void refreshButton() {
        final Activity a = resumed.get();
        if (a == null) return;
        a.runOnUiThread(() -> {
            int id = resId(a, "gc_mirror_btn", "id");
            View v = id != 0 ? a.getWindow().getDecorView().findViewById(id) : null;
            if (v instanceof ImageView) styleButton((ImageView) v);
        });
    }

    private static void styleButton(ImageView b) {
        boolean on = GcMirrorService.isRunning();
        boolean linked = GcMirrorService.isClientConnected();
        String name = !on ? "gc_mirror_off" : (linked ? "gc_mirror_on" : "gc_mirror_wait");
        int d = resId(b.getContext(), name, "drawable");
        if (d != 0) b.setImageResource(d);
        b.setContentDescription(!on ? "Espejar" : (linked ? "Espejando" : "Esperando tablet"));
    }
    private static void onButton(final Activity a) {
        if (!GcMirrorService.isRunning()) {
            String[] items = {
                    "Transmitir este visor\nOtro dispositivo lo ve y lo controla con un código",
                    "Ver y controlar otro teléfono\nEste dispositivo hace de monitor y control remoto"
            };
            new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Espejado")
                    .setItems(items, (dlg, which) -> {
                        if (which == 0) a.startActivity(new Intent(a, GcMirrorPermissionActivity.class));
                        else openViewer(a);
                    })
                    .setNegativeButton("Cancelar", null)
                    .show();
            return;
        }
        showHostDialog(a);
    }

    static void showHostDialog(final Activity a) {
        String code = hostCode(a);
        String ip = GcMirrorService.addressText();
        String state = GcMirrorService.isClientConnected()
                ? "Conectado a: " + GcMirrorService.clientName()
                : "Esperando que la tablet se conecte…";
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Espejado activo")
                .setMessage("Código de emparejamiento:\n\n" + pretty(code) + "\n\n" + state
                        + (ip != null ? "\n\nConexión manual: " + ip : "")
                        + "\n\nEn la tablet abre el visor de Gimbal Control, toca el icono de espejado y elige \"Ver y controlar otro teléfono\".")
                .setPositiveButton("Cerrar", null)
                .setNeutralButton("Nuevo código", (dlg, w) -> {
                    renewHostCode(a);
                    GcMirrorService.dropClient();
                    showHostDialog(a);
                })
                .setNegativeButton("Detener", (dlg, w) -> {
                    a.stopService(new Intent(a, GcMirrorService.class));
                    refreshButton();
                })
                .show();
    }

    // ---------- control desde la tablet ----------

    private static long downTime;
    private static final MotionEvent.PointerProperties[] PROPS = new MotionEvent.PointerProperties[10];
    private static final MotionEvent.PointerCoords[] COORDS = new MotionEvent.PointerCoords[10];

    static {
        for (int i = 0; i < 10; i++) {
            PROPS[i] = new MotionEvent.PointerProperties();
            COORDS[i] = new MotionEvent.PointerCoords();
        }
    }

    /** Coordenadas normalizadas (0..1) respecto a la pantalla completa del teléfono. */
    static void inject(final int actionMasked, final int index, final int[] ids, final float[] xs, final float[] ys,
                       final int dispW, final int dispH) {
        final Activity a = resumed.get();
        if (a == null) return;
        a.runOnUiThread(() -> {
            try {
                View decor = a.getWindow().getDecorView();
                int[] loc = new int[2];
                decor.getLocationOnScreen(loc);
                int n = Math.min(ids.length, 10);
                MotionEvent.PointerProperties[] pp = new MotionEvent.PointerProperties[n];
                MotionEvent.PointerCoords[] pc = new MotionEvent.PointerCoords[n];
                for (int i = 0; i < n; i++) {
                    pp[i] = PROPS[i];
                    pp[i].clear();
                    pp[i].id = ids[i];
                    pp[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
                    pc[i] = COORDS[i];
                    pc[i].clear();
                    pc[i].x = xs[i] * dispW - loc[0];
                    pc[i].y = ys[i] * dispH - loc[1];
                    pc[i].pressure = 1f;
                    pc[i].size = 1f;
                }
                long now = SystemClock.uptimeMillis();
                if (actionMasked == MotionEvent.ACTION_DOWN) downTime = now;
                int action = actionMasked;
                if (actionMasked == MotionEvent.ACTION_POINTER_DOWN || actionMasked == MotionEvent.ACTION_POINTER_UP) {
                    action = actionMasked | (index << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
                }
                MotionEvent ev = MotionEvent.obtain(downTime, now, action, n, pp, pc, 0, 0, 1f, 1f, 0, 0,
                        InputDevice.SOURCE_TOUCHSCREEN, 0);
                a.dispatchTouchEvent(ev);
                ev.recycle();
            } catch (Throwable ignored) {}
        });
    }
}
