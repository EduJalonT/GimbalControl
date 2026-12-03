package com.baseus.gimbalcontrol.mirror;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Tablet: busca el teléfono, se empareja con el código y muestra/controla el visor. */
public class GcMirrorViewerActivity extends Activity implements SurfaceHolder.Callback {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private SurfaceView surfaceView;
    private TextView status;
    private TextView chip;
    private TextView posBtn;
    private volatile int posCount;
    private volatile boolean posRunning;
    private TextView alertView;
    private volatile android.view.Surface surface;

    private NsdManager nsd;
    private NsdManager.DiscoveryListener discovery;
    private final List<NsdServiceInfo> found = new ArrayList<>();
    private ArrayAdapter<String> foundAdapter;
    private AlertDialog chooser;

    private volatile boolean alive;
    private volatile String targetName;
    private volatile String targetHost;
    private volatile int targetPort;
    private volatile String code;
    private volatile Socket socket;
    private volatile GcProto.Sealer tx;
    private volatile DataOutputStream out;
    private Thread netThread;
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService pinger = Executors.newSingleThreadScheduledExecutor();

    private MediaCodec decoder;
    private int vidW, vidH, srcW, srcH;
    private byte[] lastConfig;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        float d = getResources().getDisplayMetrics().density;
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        surfaceView.setOnTouchListener((v, e) -> { sendTouch(e, v.getWidth(), v.getHeight()); return true; });
        root.addView(surfaceView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(16);
        status.setGravity(Gravity.CENTER);
        status.setPadding((int) (24 * d), (int) (12 * d), (int) (24 * d), (int) (12 * d));
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(0xD9201F16);
        sb.setCornerRadius(28 * d);
        status.setBackground(sb);
        root.addView(status, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(Color.WHITE);
        close.setTextSize(18);
        close.setGravity(Gravity.CENTER);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(0x99201F16);
        cb.setCornerRadius(22 * d);
        close.setBackground(cb);
        close.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams((int) (44 * d), (int) (44 * d), Gravity.TOP | Gravity.START);
        clp.setMargins((int) (12 * d), (int) (12 * d), 0, 0);
        root.addView(close, clp);
        close.setOnLongClickListener(v -> { forget(); return true; });

        chip = new TextView(this);
        chip.setTextColor(Color.WHITE);
        chip.setTextSize(13);
        chip.setPadding((int) (14 * d), (int) (6 * d), (int) (14 * d), (int) (6 * d));
        GradientDrawable chb = new GradientDrawable();
        chb.setColor(0x99201F16);
        chb.setCornerRadius(16 * d);
        chip.setBackground(chb);
        chip.setVisibility(View.GONE);
        FrameLayout.LayoutParams chlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        chlp.setMargins(0, (int) (16 * d), (int) (16 * d), 0);
        root.addView(chip, chlp);

        posBtn = new TextView(this);
        posBtn.setTextColor(Color.WHITE);
        posBtn.setTextSize(15);
        posBtn.setGravity(Gravity.CENTER);
        posBtn.setPadding((int) (18 * d), 0, (int) (18 * d), 0);
        posBtn.setVisibility(View.GONE);
        posBtn.setOnClickListener(v -> showPositions());
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (int) (44 * d), Gravity.TOP | Gravity.START);
        plp.setMargins((int) (68 * d), (int) (12 * d), 0, 0);
        root.addView(posBtn, plp);
        stylePos();

        alertView = new TextView(this);
        alertView.setTextColor(0xFF1E1C00);
        alertView.setTextSize(16);
        alertView.setPadding((int) (20 * d), (int) (12 * d), (int) (20 * d), (int) (12 * d));
        GradientDrawable ab = new GradientDrawable();
        ab.setColor(0xFFFFF000);
        ab.setCornerRadius(26 * d);
        alertView.setBackground(ab);
        alertView.setElevation(8 * d);
        alertView.setVisibility(View.GONE);
        alertView.setOnClickListener(v -> alertView.setVisibility(View.GONE));
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        alp.setMargins(0, (int) (16 * d), 0, 0);
        root.addView(alertView, alp);

        setContentView(root);
        hideBars();
        setStatus("Buscando teléfonos con Gimbal Control en esta red…");
        alive = true;
        startDiscovery();
        ui.postDelayed(this::showChooserIfIdle, 2500);
        pinger.scheduleAtFixedRate(() -> send(GcProto.T_PING, new byte[0]), 3, 3, TimeUnit.SECONDS);
    }

    private void hideBars() {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.hide(WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override
    protected void onDestroy() {
        alive = false;
        ui.removeCallbacksAndMessages(null);
        try { if (discovery != null) nsd.stopServiceDiscovery(discovery); } catch (Throwable ignored) {}
        closeSocket();
        sender.shutdownNow();
        pinger.shutdownNow();
        releaseDecoder();
        super.onDestroy();
    }

    private void setStatus(String s) {
        ui.post(() -> {
            status.setText(s);
            status.setVisibility(s == null ? View.GONE : View.VISIBLE);
        });
    }

    private SharedPreferences prefs() {
        return GcMirror.prefs(this);
    }

    private void forget() {
        prefs().edit().clear().apply();
        setStatus("Se olvidaron los teléfonos emparejados.");
    }

    // ---------- descubrimiento ----------

    private void startDiscovery() {
        nsd = getSystemService(NsdManager.class);
        foundAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        discovery = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String t, int e) { setStatus("No se pudo buscar en la red (" + e + ")."); }
            @Override public void onStopDiscoveryFailed(String t, int e) {}
            @Override public void onDiscoveryStarted(String t) {}
            @Override public void onDiscoveryStopped(String t) {}
            @Override public void onServiceFound(NsdServiceInfo s) {
                ui.post(() -> {
                    for (NsdServiceInfo f : found) if (f.getServiceName().equals(s.getServiceName())) return;
                    found.add(s);
                    foundAdapter.add(s.getServiceName());
                    String last = prefs().getString("last_name", null);
                    if (socket == null && targetName == null && s.getServiceName().equals(last)
                            && prefs().getString("code:" + last, null) != null) {
                        if (chooser != null) chooser.dismiss();
                        resolveAndConnect(s);
                    }
                });
            }
            @Override public void onServiceLost(NsdServiceInfo s) {
                ui.post(() -> {
                    for (int i = 0; i < found.size(); i++) {
                        if (found.get(i).getServiceName().equals(s.getServiceName())) {
                            found.remove(i);
                            foundAdapter.remove(s.getServiceName());
                            break;
                        }
                    }
                });
            }
        };
        nsd.discoverServices(GcProto.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery);
    }

    private void showChooserIfIdle() {
        if (!alive || targetName != null || isFinishing()) return;
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Elige el teléfono")
                .setAdapter(foundAdapter, (dlg, which) -> {
                    if (which < found.size()) resolveAndConnect(found.get(which));
                })
                .setNeutralButton("Conectar por IP", (dlg, w) -> askManual())
                .setNegativeButton("Salir", (dlg, w) -> finish());
        if (found.isEmpty()) {
            b.setMessage("Toca el icono de espejado en el visor del teléfono y elige \"Transmitir este visor\". Los dos tienen que estar en la misma Wi-Fi "
                    + "o la tablet conectada al hotspot del teléfono.");
        }
        chooser = b.show();
        chooser.setOnDismissListener(dlg -> chooser = null);
        if (found.isEmpty()) {
            ui.postDelayed(() -> {
                if (chooser != null && targetName == null && !found.isEmpty()) {
                    chooser.dismiss();
                    showChooserIfIdle();
                }
            }, 3000);
        }
    }

    private void askManual() {
        final EditText e = new EditText(this);
        e.setHint("192.168.43.1:40000");
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setText(prefs().getString("manual", ""));
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Conectar por IP")
                .setMessage("Usa la dirección que aparece en el teléfono al tocar el botón del espejado.")
                .setView(e)
                .setPositiveButton("Conectar", (dlg, w) -> {
                    String t = e.getText().toString().trim();
                    int c = t.lastIndexOf(':');
                    try {
                        String host = t.substring(0, c);
                        int port = Integer.parseInt(t.substring(c + 1));
                        prefs().edit().putString("manual", t).apply();
                        connectTo("IP " + host, host, port);
                    } catch (Throwable ex) {
                        setStatus("Dirección no válida.");
                        showChooserIfIdle();
                    }
                })
                .setNegativeButton("Cancelar", (dlg, w) -> showChooserIfIdle())
                .show();
    }

    private void resolveAndConnect(NsdServiceInfo s) {
        setStatus("Conectando con " + s.getServiceName() + "…");
        nsd.resolveService(s, new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo si, int e) {
                setStatus("No se pudo encontrar " + si.getServiceName() + ".");
                ui.postDelayed(() -> { if (targetName == null) showChooserIfIdle(); }, 1500);
            }
            @Override public void onServiceResolved(NsdServiceInfo si) {
                ui.post(() -> connectTo(si.getServiceName(), si.getHost().getHostAddress(), si.getPort()));
            }
        });
    }

    private void connectTo(String name, String host, int port) {
        targetName = name;
        targetHost = host;
        targetPort = port;
        String saved = prefs().getString("code:" + name, null);
        if (saved != null) {
            code = saved;
            startNet();
        } else {
            askCode(name, null);
        }
    }

    private void askCode(String name, String error) {
        final EditText e = new EditText(this);
        e.setHint("ABC123");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setFilters(new InputFilter[]{new InputFilter.AllCaps(), new InputFilter.LengthFilter(7)});
        e.setGravity(Gravity.CENTER);
        e.setTextSize(28);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Código de emparejamiento")
                .setMessage((error != null ? error + "\n\n" : "") + "Escribe el código de 6 caracteres que aparece en " + name
                        + " al tocar el botón del espejado.")
                .setView(e)
                .setCancelable(false)
                .setPositiveButton("Emparejar", (dlg, w) -> {
                    code = GcProto.normalizeCode(e.getText().toString());
                    startNet();
                })
                .setNegativeButton("Cancelar", (dlg, w) -> {
                    targetName = null;
                    showChooserIfIdle();
                })
                .show();
    }

    // ---------- conexión ----------

    private void startNet() {
        if (netThread != null && netThread.isAlive()) return;
        netThread = new Thread(this::netLoop, "gc-viewer-net");
        netThread.start();
    }

    private void netLoop() {
        int attempt = 0;
        while (alive && targetName != null) {
            String name = targetName;
            try {
                setStatus(attempt == 0 ? "Conectando con " + name + "…" : "Reconectando con " + name + "…");
                Socket s = new Socket();
                s.connect(new InetSocketAddress(targetHost, targetPort), 5000);
                s.setTcpNoDelay(true);
                s.setSoTimeout(15000);
                socket = s;
                DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 1 << 16));
                DataOutputStream o = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));

                byte[] magic = new byte[4];
                in.readFully(magic);
                if (!GcProto.same(magic, GcProto.MAGIC)) throw new Exception("protocolo");
                byte[] nS = new byte[16];
                in.readFully(nS);
                String host = in.readUTF();
                byte[] nC = GcProto.nonce();
                String c = code;
                o.write(GcProto.MAGIC);
                o.write(nC);
                o.write(GcProto.hmac(c, "gc-cli", nS, nC));
                o.writeUTF(Build.MODEL);
                o.flush();
                int ok = in.read();
                if (ok != 1) {
                    closeSocket();
                    prefs().edit().remove("code:" + name).apply();
                    ui.post(() -> askCode(name, "Código incorrecto."));
                    return;
                }
                byte[] proof = new byte[32];
                in.readFully(proof);
                if (!GcProto.same(proof, GcProto.hmac(c, "gc-srv", nS, nC))) throw new Exception("servidor no válido");
                byte[] key = GcProto.hmac(c, "gc-key", nS, nC);
                GcProto.Sealer rx = new GcProto.Sealer(key, 1, false);
                tx = new GcProto.Sealer(key, 2, true);
                out = o;
                prefs().edit().putString("code:" + name, c).putString("last_name", name).apply();
                attempt = 0;
                setStatus("Conectado con " + host + ". Esperando imagen…");
                readLoop(in, rx);
            } catch (Throwable t) {
                // se reintenta abajo
            }
            closeSocket();
            if (!alive || targetName == null) return;
            attempt++;
            setStatus("Se perdió la conexión. Reconectando…");
            try { Thread.sleep(Math.min(5000, 1000L * attempt)); } catch (InterruptedException e) { return; }
        }
    }

    private void readLoop(DataInputStream in, GcProto.Sealer rx) throws Exception {
        boolean shown = false;
        while (alive) {
            byte[] m = rx.read(in);
            ByteBuffer b = ByteBuffer.wrap(m);
            byte type = b.get();
            if (type == GcProto.T_CONFIG) {
                int ew = b.getInt(), eh = b.getInt(), dw = b.getInt(), dh = b.getInt();
                onConfig(ew, eh, dw, dh);
            } else if (type == GcProto.T_VIDEO) {
                int flags = b.getInt();
                long pts = b.getLong();
                byte[] data = new byte[b.remaining()];
                b.get(data);
                if ((flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) lastConfig = data;
                if (feed(flags, pts, data) && !shown) {
                    shown = true;
                    setStatus(null);
                }
            } else if (type == GcProto.T_STATUS) {
                int pct = b.get();
                boolean charging = b.get() == 1;
                int gimbal = b.get();
                long freeMb = b.getLong();
                posCount = b.get();
                posRunning = b.get() == 1;
                boolean warn = b.get() == 1;
                byte[] al = new byte[b.getShort()];
                b.get(al);
                ui.post(this::stylePos);
                onStatus(pct, charging, gimbal, freeMb, al.length > 0 ? new String(al, java.nio.charset.StandardCharsets.UTF_8) : null, warn);
                if (false) {
                    shown = true;
                    setStatus(null);
                }
            }
        }
    }

    private void stylePos() {
        float d = getResources().getDisplayMetrics().density;
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(22 * d);
        boolean act = posRunning;
        g.setColor(act ? 0xFFFFF000 : 0x99201F16);
        if (!act && posCount > 0) g.setStroke((int) (2 * d), 0xFFFFF000);
        posBtn.setBackground(g);
        posBtn.setTextColor(act ? 0xFF1E1C00 : (posCount > 0 ? 0xFFFFF000 : Color.WHITE));
        posBtn.setText(act ? "Recorriendo…" : "Posiciones  " + posCount + "/" + GcPositions.MAX);
        posBtn.setVisibility(tx != null ? View.VISIBLE : View.GONE);
    }

    private void sendPos(byte op, int secs) {
        ByteBuffer b = ByteBuffer.allocate(5);
        b.put(op).putInt(secs);
        send(GcProto.T_POS, b.array());
    }

    private void showPositions() {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        if (posRunning) { labels.add("Detener recorrido"); acts.add(() -> sendPos(GcPositions.OP_STOP, 0)); }
        labels.add("Guardar posición actual  (" + posCount + " de " + GcPositions.MAX + ")");
        acts.add(() -> sendPos(GcPositions.OP_SAVE, 0));
        if (posCount >= 2 && !posRunning) {
            labels.add("Recorrer posiciones…"); acts.add(() -> pickDuration(GcPositions.OP_RUN));
            labels.add("Grabar video mientras recorre…"); acts.add(() -> pickDuration(GcPositions.OP_RUN_RECORD));
        }
        if (posCount > 0 && !posRunning) { labels.add("Borrar posiciones"); acts.add(() -> sendPos(GcPositions.OP_CLEAR, 0)); }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Posiciones del gimbal")
                .setMessage(posCount < 2 ? "Mueve el gimbal tocando el visor y guarda cada posición. Con 2 o más puedes hacer un recorrido." : null)
                .setItems(labels.toArray(new String[0]), (dl, w) -> acts.get(w).run())
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void pickDuration(final byte op) {
        String[] l = new String[GcPositions.DURATIONS.length];
        for (int i = 0; i < l.length; i++) l[i] = GcPositions.label(GcPositions.DURATIONS[i]);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(op == GcPositions.OP_RUN_RECORD ? "Duración de la toma" : "Duración del recorrido")
                .setItems(l, (dl, w) -> sendPos(op, GcPositions.DURATIONS[w]))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void onStatus(int pct, boolean charging, int gimbal, long freeMb, String alert, boolean warn) {
        StringBuilder s = new StringBuilder();
        if (pct >= 0) s.append("Teléfono ").append(pct).append('%').append(charging ? " ⚡" : "");
        if (gimbal >= 0) {
            if (s.length() > 0) s.append("  ·  ");
            s.append("Gimbal ").append(gimbal == 0 ? "agotado" : gimbal * 25 + "%");
        }
        if (freeMb >= 0) {
            if (s.length() > 0) s.append("  ·  ");
            s.append(String.format(java.util.Locale.US, "%.1f GB libres", freeMb / 1024f));
        }
        final String txt = s.toString();
        ui.post(() -> {
            chip.setText(txt);
            chip.setVisibility(txt.isEmpty() ? View.GONE : View.VISIBLE);
            if (alert != null) {
                alertView.setText(warn ? "⚠  " + alert : alert);
                alertView.setVisibility(View.VISIBLE);
                alertView.bringToFront();
                ui.removeCallbacks(hideAlert);
                ui.postDelayed(hideAlert, 10000);
                if (warn) try {
                    android.media.ToneGenerator tg = new android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 80);
                    tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 400);
                    ui.postDelayed(tg::release, 800);
                } catch (Throwable ignored) {}
            }
        });
    }

    private final Runnable hideAlert = () -> alertView.setVisibility(View.GONE);

    /** Volumen o control Bluetooth en la tablet: dispara/graba en el teléfono. */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        if (GcAssist.isShutterKey(e.getKeyCode()) && tx != null) {
            if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) send(GcProto.T_SHUTTER, new byte[0]);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void closeSocket() {
        Socket s = socket;
        socket = null;
        tx = null;
        out = null;
        try { if (s != null) s.close(); } catch (Throwable ignored) {}
    }

    private void send(byte type, byte[] data) {
        final GcProto.Sealer t = tx;
        final DataOutputStream o = out;
        if (t == null || o == null) return;
        try {
            sender.execute(() -> {
                try { t.write(o, type, data, 0, data.length); } catch (Throwable e) { closeSocket(); }
            });
        } catch (Throwable ignored) {}
    }

    // ---------- video ----------

    private void onConfig(int ew, int eh, int dw, int dh) {
        synchronized (this) {
            if (ew != vidW || eh != vidH) releaseDecoder();
            vidW = ew; vidH = eh; srcW = dw; srcH = dh;
        }
        ui.post(this::fitSurface);
    }

    private void fitSurface() {
        if (srcW == 0 || srcH == 0) return;
        int W = root.getWidth(), H = root.getHeight();
        if (W == 0 || H == 0) { ui.postDelayed(this::fitSurface, 50); return; }
        float ar = (float) srcW / srcH;
        int w = W, h = (int) (W / ar);
        if (h > H) { h = H; w = (int) (H * ar); }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        lp.width = w;
        lp.height = h;
        lp.gravity = Gravity.CENTER;
        surfaceView.setLayoutParams(lp);
    }

    private synchronized boolean feed(int flags, long pts, byte[] data) {
        android.view.Surface s = surface;
        if (s == null || vidW == 0) return false;
        try {
            if (decoder == null) {
                if ((flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && lastConfig == null) {
                    send(GcProto.T_KEYFRAME, new byte[0]);
                    return false;
                }
                MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, vidW, vidH);
                f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
                decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                decoder.configure(f, s, null, 0);
                decoder.start();
                if ((flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    queue(lastConfig, 0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG);
                    send(GcProto.T_KEYFRAME, new byte[0]);
                }
            }
            queue(data, pts, flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean rendered = false;
            int idx;
            while ((idx = decoder.dequeueOutputBuffer(info, 0)) >= 0 || idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (idx >= 0) {
                    decoder.releaseOutputBuffer(idx, true);
                    rendered = true;
                }
            }
            return rendered;
        } catch (Throwable t) {
            releaseDecoder();
            send(GcProto.T_KEYFRAME, new byte[0]);
            return false;
        }
    }

    private void queue(byte[] data, long pts, int flags) {
        int in = decoder.dequeueInputBuffer(30_000);
        if (in < 0) {
            send(GcProto.T_KEYFRAME, new byte[0]);
            return;
        }
        ByteBuffer buf = decoder.getInputBuffer(in);
        buf.clear();
        buf.put(data);
        decoder.queueInputBuffer(in, 0, data.length, pts, flags);
    }

    private synchronized void releaseDecoder() {
        MediaCodec d = decoder;
        decoder = null;
        try { if (d != null) { d.stop(); d.release(); } } catch (Throwable ignored) {}
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        surface = h.getSurface();
        send(GcProto.T_KEYFRAME, new byte[0]);
    }

    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {}

    @Override public void surfaceDestroyed(SurfaceHolder h) {
        surface = null;
        releaseDecoder();
    }

    // ---------- control táctil ----------

    private void sendTouch(MotionEvent e, int w, int h) {
        if (w == 0 || h == 0) return;
        int n = Math.min(e.getPointerCount(), 10);
        ByteBuffer b = ByteBuffer.allocate(3 + n * 9);
        b.put((byte) e.getActionMasked());
        b.put((byte) e.getActionIndex());
        b.put((byte) n);
        for (int i = 0; i < n; i++) {
            b.put((byte) e.getPointerId(i));
            b.putFloat(e.getX(i) / w);
            b.putFloat(e.getY(i) / h);
        }
        send(GcProto.T_TOUCH, b.array());
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideBars();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        ui.postDelayed(this::fitSurface, 100);
    }
}
