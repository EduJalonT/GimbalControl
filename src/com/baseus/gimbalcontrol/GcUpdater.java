package com.baseus.gimbalcontrol;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Busca nuevas versiones en GitHub Releases y las instala. */
public final class GcUpdater {
    private static final String REPO = "EduJalonT/GimbalControl";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String RELEASES = "https://github.com/" + REPO + "/releases";
    private static final String ACTION_INSTALL = "com.baseus.gimbalcontrol.GC_INSTALL_STATUS";
    private static final long DAY = 24L * 60 * 60 * 1000;

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static volatile boolean busy;
    private static boolean receiverRegistered;

    private GcUpdater() {}

    /** Desde el botón de Más: siempre informa del resultado. */
    public static void check(Activity a) {
        start(a, false);
    }

    /** Al abrir la app: como mucho una vez al día y solo avisa si hay versión nueva. */
    public static void checkSilently(Activity a) {
        try {
            SharedPreferences p = a.getSharedPreferences("gc_updater", Context.MODE_PRIVATE);
            long now = System.currentTimeMillis();
            if (now - p.getLong("last", 0) < DAY) return;
            p.edit().putLong("last", now).apply();
        } catch (Throwable ignored) {
            return;
        }
        start(a, true);
    }

    /** Para un android:onClick en cualquier Activity. */
    public static void onClick(Activity a) {
        check(a);
    }

    private static void start(final Activity a, final boolean silent) {
        if (busy) return;
        busy = true;
        if (!silent) toast(a, "Buscando actualizaciones…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    runCheck(a, silent);
                } catch (Throwable t) {
                    if (!silent) toast(a, "No se pudo comprobar si hay actualizaciones. Revisa la conexión a Internet.");
                } finally {
                    busy = false;
                }
            }
        }, "gc-updater").start();
    }

    private static void runCheck(final Activity a, boolean silent) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "GimbalControl-Updater");
        int code = c.getResponseCode();
        if (code == 404) {
            if (!silent) toast(a, "Todavía no hay versiones publicadas en GitHub.");
            return;
        }
        if (code != 200) throw new Exception("HTTP " + code);
        JSONObject rel = new JSONObject(readAll(c.getInputStream()));
        c.disconnect();

        final String tag = rel.optString("tag_name", "");
        final String remote = tag.replaceFirst("^[vV]", "");
        final String local = localVersion(a);
        final String page = rel.optString("html_url", RELEASES);
        String notes = rel.optString("body", "").trim();
        if (notes.length() > 1200) notes = notes.substring(0, 1200) + "…";

        String apkUrl = null;
        long apkSize = -1;
        JSONArray assets = rel.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject as = assets.getJSONObject(i);
                if (as.optString("name", "").toLowerCase().endsWith(".apk")) {
                    apkUrl = as.optString("browser_download_url", null);
                    apkSize = as.optLong("size", -1);
                    break;
                }
            }
        }

        if (remote.isEmpty() || compare(remote, local) <= 0) {
            if (!silent) toast(a, "Ya tienes la última versión (V" + local + ").");
            return;
        }

        final String url = apkUrl;
        final long size = apkSize;
        final String msg = "Versión instalada: V" + local + "\nVersión nueva: V" + remote
                + (size > 0 ? String.format("  (%.1f MB)", size / 1048576.0) : "")
                + (notes.isEmpty() ? "" : "\n\n" + notes);
        UI.post(new Runnable() {
            @Override public void run() {
                if (a.isFinishing() || a.isDestroyed()) return;
                AlertDialog.Builder b = new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Nueva versión disponible")
                        .setMessage(msg)
                        .setNegativeButton("Más tarde", null)
                        .setNeutralButton("Ver en GitHub", (d, w) -> open(a, page));
                if (url != null) {
                    b.setPositiveButton("Actualizar", (d, w) -> install(a, url, remote));
                }
                b.show();
            }
        });
    }

    private static void install(final Activity a, final String url, final String version) {
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Permiso necesario")
                    .setMessage("Para instalar la actualización, permite que Gimbal Control instale aplicaciones. Después vuelve y toca Actualizar otra vez.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Abrir ajustes", (d, w) -> {
                        Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + a.getPackageName()));
                        a.startActivity(i);
                    })
                    .show();
            return;
        }
        final AlertDialog progress = new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Descargando V" + version)
                .setMessage("Preparando…")
                .setCancelable(false)
                .show();
        final Context app = a.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                PackageInstaller.Session session = null;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(30000);
                    c.setRequestProperty("User-Agent", "GimbalControl-Updater");
                    if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                    long total = c.getContentLengthLong();

                    PackageInstaller pi = app.getPackageManager().getPackageInstaller();
                    PackageInstaller.SessionParams params =
                            new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                    params.setAppPackageName(app.getPackageName());
                    if (total > 0) params.setSize(total);
                    int id = pi.createSession(params);
                    session = pi.openSession(id);

                    InputStream in = c.getInputStream();
                    OutputStream out = session.openWrite("base.apk", 0, total > 0 ? total : -1);
                    byte[] buf = new byte[64 * 1024];
                    long done = 0;
                    int last = -1, n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int pct = (int) (done * 100 / total);
                            if (pct != last) {
                                last = pct;
                                UI.post(() -> progress.setMessage(pct + " %"));
                            }
                        }
                    }
                    session.fsync(out);
                    out.close();
                    in.close();
                    c.disconnect();

                    registerReceiver(app);
                    Intent cb = new Intent(ACTION_INSTALL).setPackage(app.getPackageName());
                    PendingIntent pend = PendingIntent.getBroadcast(app, id, cb,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                    session.commit(pend.getIntentSender());
                    session.close();
                    session = null;
                    UI.post(progress::dismiss);
                } catch (Throwable t) {
                    if (session != null) {
                        try { session.abandon(); } catch (Throwable ignored) {}
                    }
                    UI.post(progress::dismiss);
                    toast(app, "No se pudo descargar la actualización.");
                }
            }
        }, "gc-updater-dl").start();
    }

    private static synchronized void registerReceiver(Context app) {
        if (receiverRegistered) return;
        receiverRegistered = true;
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent i) {
                int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(confirm);
                    }
                } else if (status == PackageInstaller.STATUS_FAILURE_CONFLICT
                        || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) {
                    toast(ctx, "No se pudo instalar: el APK publicado no está firmado con la misma clave o es una versión anterior.");
                } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                    toast(ctx, "Actualización cancelada.");
                } else if (status != PackageInstaller.STATUS_SUCCESS) {
                    String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    toast(ctx, "No se pudo instalar la actualización" + (m != null ? ": " + m : "."));
                }
            }
        };
        app.registerReceiver(r, new IntentFilter(ACTION_INSTALL), Context.RECEIVER_NOT_EXPORTED);
    }

    private static String localVersion(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "0";
        }
    }

    /** Compara "2.10.1" con "2.9": números de izquierda a derecha. */
    static int compare(String x, String y) {
        String[] a = x.split("[^0-9]+"), b = y.split("[^0-9]+");
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            long p = i < a.length && !a[i].isEmpty() ? Long.parseLong(a[i]) : 0;
            long q = i < b.length && !b[i].isEmpty() ? Long.parseLong(b[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static void open(Activity a, String url) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable ignored) {}
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        in.close();
        return o.toString("UTF-8");
    }

    private static void toast(final Context c, final String s) {
        UI.post(() -> Toast.makeText(c.getApplicationContext(), s, Toast.LENGTH_LONG).show());
    }
}
