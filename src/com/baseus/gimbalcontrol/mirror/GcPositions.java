package com.baseus.gimbalcontrol.mirror;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;

import java.lang.reflect.Method;

/**
 * Posiciones guardadas del gimbal. Usa los comandos de puntos que el firmware ya trae para el
 * timelapse en movimiento: el gimbal guarda su posición actual como punto (hasta 5) y luego
 * recorre todos los puntos en el tiempo indicado.
 */
public final class GcPositions {
    private GcPositions() {}

    static final int MAX = 5;
    static final byte OP_SAVE = 1, OP_RUN = 2, OP_RUN_RECORD = 3, OP_STOP = 4, OP_CLEAR = 5;

    static volatile int count;
    static volatile boolean running;
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static Runnable finish;

    // ---------- comandos al gimbal (por reflexión sobre las clases de la app) ----------

    private static Object cmd(String name) throws Exception {
        @SuppressWarnings({"unchecked", "rawtypes"})
        Class<? extends Enum> c = (Class<? extends Enum>) Class.forName("e.e.a.e.c");
        return Enum.valueOf(c, name);
    }

    private static void send(String name, byte arg) throws Exception {
        Class<?> c = Class.forName("e.e.a.e.c");
        Method m = Class.forName("e.e.a.e.a").getMethod("a", c, byte.class);
        m.invoke(null, cmd(name), arg);
    }

    private static void send(String name, int arg) throws Exception {
        Class<?> c = Class.forName("e.e.a.e.c");
        Method m = Class.forName("e.e.a.e.a").getMethod("a", c, int.class);
        m.invoke(null, cmd(name), arg);
    }

    static boolean connected() {
        try {
            Object mgr = Class.forName("e.i.b.c").getMethod("d").invoke(null);
            return (Boolean) mgr.getClass().getMethod("b").invoke(mgr);
        } catch (Throwable t) {
            return true;   // si no se puede saber, se intenta igual
        }
    }

    // ---------- acciones ----------

    /** Ejecuta una acción. Devuelve un mensaje para mostrar. */
    static String perform(byte op, int seconds) {
        if (!connected()) return "Conecta el gimbal por Bluetooth para usar las posiciones";
        try {
            switch (op) {
                case OP_SAVE:
                    if (running) return "Espera a que termine el recorrido";
                    if (count >= MAX) return "Ya hay " + MAX + " posiciones guardadas";
                    send("ADD_POINT", (byte) (count + 1));
                    count++;
                    refresh();
                    return "Posición " + count + " guardada";
                case OP_RUN:
                case OP_RUN_RECORD:
                    if (count < 2) return "Guarda al menos 2 posiciones";
                    if (running) return "Ya está recorriendo";
                    final boolean rec = op == OP_RUN_RECORD;
                    if (rec) GcAssist.shutter();
                    final int secs = Math.max(2, seconds);
                    ui.postDelayed(() -> {
                        try { send("START_EXE", secs); } catch (Throwable ignored) {}
                    }, rec ? 800 : 0);
                    running = true;
                    if (finish != null) ui.removeCallbacks(finish);
                    finish = () -> {
                        running = false;
                        if (rec) GcAssist.shutter();
                        refresh();
                    };
                    ui.postDelayed(finish, secs * 1000L + (rec ? 1800 : 600));
                    refresh();
                    return "Recorriendo " + count + " posiciones en " + label(secs) + (rec ? " y grabando" : "");
                case OP_STOP:
                    send("STOP_EXE", 0);
                    if (finish != null) {
                        ui.removeCallbacks(finish);
                        Runnable f = finish;
                        finish = null;
                        f.run();
                    }
                    running = false;
                    refresh();
                    return "Recorrido detenido";
                case OP_CLEAR:
                    if (running) return "Detén el recorrido antes de borrar";
                    for (int i = count; i >= 1; i--) send("REMOVE_POINT", (byte) i);
                    count = 0;
                    refresh();
                    return "Posiciones borradas";
            }
        } catch (Throwable t) {
            return "El gimbal no aceptó el comando";
        }
        return null;
    }

    static String label(int s) {
        return s < 60 ? s + " s" : (s % 60 == 0 ? (s / 60) + " min" : (s / 60) + " min " + (s % 60) + " s");
    }

    static final int[] DURATIONS = {10, 20, 30, 60, 120, 300};

    // ---------- interfaz en el visor ----------

    static void setupButton(final Activity a) {
        int id = a.getResources().getIdentifier("gc_pos_btn", "id", a.getPackageName());
        final View root = a.getWindow().getDecorView();
        final View btn = id != 0 ? root.findViewById(id) : null;
        if (!(btn instanceof ImageView)) {
            root.post(() -> {
                if (id != 0 && root.findViewById(id) instanceof ImageView) setupButton(a);
            });
            return;
        }
        if (btn.getTag() == null) {
            btn.setTag("gc_pos");
            btn.setClickable(true);
            btn.setOnClickListener(v -> showMenu(a));
            btn.getViewTreeObserver().addOnPreDrawListener(() -> {
                float r = GcAssist.anchorRotation(a);
                if (btn.getRotation() != r) btn.setRotation(r);
                return true;
            });
        }
        style((ImageView) btn);
    }

    static void refresh() {
        GcAssist.Alerts.note(null);
        final Activity a = GcMirror.resumed.get();
        if (a == null) return;
        a.runOnUiThread(() -> {
            int id = a.getResources().getIdentifier("gc_pos_btn", "id", a.getPackageName());
            View v = id != 0 ? a.getWindow().getDecorView().findViewById(id) : null;
            if (v instanceof ImageView) style((ImageView) v);
        });
    }

    private static void style(ImageView b) {
        String n = running ? "gc_pos_on" : (count > 0 ? "gc_pos_wait" : "gc_pos_off");
        int d = b.getResources().getIdentifier(n, "drawable", b.getContext().getPackageName());
        if (d != 0) b.setImageResource(d);
        b.setContentDescription("Posiciones guardadas");
    }

    private static void act(Activity a, byte op, int secs) {
        String msg = perform(op, secs);
        if (msg != null) {
            GcAssist.Alerts.banner(a, msg, false);
            GcAssist.Alerts.note(msg);
        }
    }

    static void showMenu(final Activity a) {
        final java.util.List<String> labels = new java.util.ArrayList<>();
        final java.util.List<Runnable> actions = new java.util.ArrayList<>();
        if (running) {
            labels.add("Detener recorrido");
            actions.add(() -> act(a, OP_STOP, 0));
        }
        labels.add("Guardar posición actual  (" + count + " de " + MAX + ")");
        actions.add(() -> act(a, OP_SAVE, 0));
        if (count >= 2 && !running) {
            labels.add("Recorrer posiciones…");
            actions.add(() -> pickDuration(a, OP_RUN));
            labels.add("Grabar video mientras recorre…");
            actions.add(() -> pickDuration(a, OP_RUN_RECORD));
        }
        if (count > 0 && !running) {
            labels.add("Borrar posiciones");
            actions.add(() -> act(a, OP_CLEAR, 0));
        }
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Posiciones del gimbal")
                .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private static void pickDuration(final Activity a, final byte op) {
        String[] l = new String[DURATIONS.length];
        for (int i = 0; i < l.length; i++) l[i] = label(DURATIONS[i]);
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(op == OP_RUN_RECORD ? "Duración de la toma" : "Duración del recorrido")
                .setItems(l, (d, w) -> act(a, op, DURATIONS[w]))
                .setNegativeButton("Cancelar", null)
                .show();
    }
}
