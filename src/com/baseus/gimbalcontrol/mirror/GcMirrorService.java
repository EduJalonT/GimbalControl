package com.baseus.gimbalcontrol.mirror;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Surface;
import android.view.WindowManager;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.concurrent.ArrayBlockingQueue;

/** Teléfono: captura la pantalla, la codifica en H.264 y la envía a la tablet emparejada. */
public class GcMirrorService extends Service {
    static final String EXTRA_RESULT = "result";
    static final String EXTRA_DATA = "data";
    private static final String CHANNEL = "gc_mirror";
    private static final int NOTIF_ID = 7302;
    private static final int MAX_SIDE = 1280;

    private static volatile GcMirrorService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaProjection projection;
    private VirtualDisplay display;
    private MediaCodec encoder;
    private Surface inputSurface;
    private Thread drainThread;
    private volatile boolean running;
    private int encW, encH, dispW, dispH;
    private volatile byte[] codecConfig;

    private ServerSocket server;
    private NsdManager nsd;
    private NsdManager.RegistrationListener nsdListener;
    private volatile Client client;
    private int failures;
    private long failureWindow;

    static boolean isRunning() {
        return instance != null && instance.running;
    }

    static boolean isClientConnected() {
        GcMirrorService s = instance;
        return s != null && s.client != null;
    }

    static String clientName() {
        GcMirrorService s = instance;
        Client c = s != null ? s.client : null;
        return c != null ? c.name : "";
    }

    static void dropClient() {
        GcMirrorService s = instance;
        if (s != null && s.client != null) s.client.close();
    }

    /** Envía el estado (batería, almacenamiento, alerta) a la tablet conectada, si la hay. */
    static void sendStatus(byte[] payload) {
        GcMirrorService s = instance;
        Client c = s != null ? s.client : null;
        if (c == null || !c.open) return;
        c.queue.offer(new Object[]{GcProto.T_STATUS, payload});
    }

    static String addressText() {
        GcMirrorService s = instance;
        if (s == null || s.server == null) return null;
        String ip = localIp();
        return ip == null ? null : ip + ":" + s.server.getLocalPort();
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (running) return START_NOT_STICKY;
        if (intent == null || !intent.hasExtra(EXTRA_DATA)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        try {
            MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
            Intent data = intent.getParcelableExtra(EXTRA_DATA);
            projection = m.getMediaProjection(intent.getIntExtra(EXTRA_RESULT, 0), data);
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { main.post(GcMirrorService.this::stopSelf); }
            }, main);
            instance = this;
            running = true;
            startCapture();
            startServer();
            watchRotation();
        } catch (Throwable t) {
            running = false;
            stopSelf();
        }
        GcMirror.refreshButton();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        main.removeCallbacksAndMessages(null);
        if (client != null) client.close();
        try { if (server != null) server.close(); } catch (Throwable ignored) {}
        try { if (nsd != null && nsdListener != null) nsd.unregisterService(nsdListener); } catch (Throwable ignored) {}
        stopCapture();
        try { if (projection != null) projection.stop(); } catch (Throwable ignored) {}
        instance = null;
        GcMirror.refreshButton();
        super.onDestroy();
    }

    // ---------- captura y codificación ----------

    private void computeSize() {
        Rect r = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
        dispW = r.width();
        dispH = r.height();
        float scale = Math.min(1f, (float) MAX_SIDE / Math.max(dispW, dispH));
        encW = Math.max(16, ((int) (dispW * scale)) / 16 * 16);
        encH = Math.max(16, ((int) (dispH * scale)) / 16 * 16);
    }

    private void startCapture() throws Exception {
        computeSize();
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        f.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000);
        f.setInteger(MediaFormat.KEY_PRIORITY, 0);
        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        encoder.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        inputSurface = encoder.createInputSurface();
        encoder.start();
        codecConfig = null;
        int dpi = getResources().getDisplayMetrics().densityDpi;
        display = projection.createVirtualDisplay("GimbalControlMirror", encW, encH, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, inputSurface, null, null);
        final MediaCodec enc = encoder;
        drainThread = new Thread(() -> drain(enc), "gc-mirror-enc");
        drainThread.start();
        Client c = client;
        if (c != null) c.sendConfig();
    }

    private void stopCapture() {
        MediaCodec enc = encoder;
        encoder = null;
        try { if (display != null) display.release(); } catch (Throwable ignored) {}
        display = null;
        try { if (enc != null) enc.signalEndOfInputStream(); } catch (Throwable ignored) {}
        try { if (drainThread != null) drainThread.join(500); } catch (Throwable ignored) {}
        try { if (enc != null) { enc.stop(); enc.release(); } } catch (Throwable ignored) {}
        try { if (inputSurface != null) inputSurface.release(); } catch (Throwable ignored) {}
        inputSurface = null;
    }

    private void drain(MediaCodec enc) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (running && enc == encoder) {
            int idx;
            try {
                idx = enc.dequeueOutputBuffer(info, 100_000);
            } catch (Throwable t) {
                return;
            }
            if (idx < 0) continue;
            try {
                ByteBuffer buf = enc.getOutputBuffer(idx);
                if (buf != null && info.size > 0) {
                    byte[] data = new byte[info.size];
                    buf.position(info.offset);
                    buf.get(data);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) codecConfig = data;
                    Client c = client;
                    if (c != null) c.sendVideo(info.flags, info.presentationTimeUs, data);
                }
                enc.releaseOutputBuffer(idx, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
            } catch (Throwable t) {
                return;
            }
        }
    }

    void requestKeyFrame() {
        try {
            Bundle b = new Bundle();
            b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            MediaCodec enc = encoder;
            if (enc != null) enc.setParameters(b);
        } catch (Throwable ignored) {}
    }

    private void watchRotation() {
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (!running) return;
                Rect r = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
                boolean landNow = r.width() > r.height();
                boolean landEnc = dispW > dispH;
                if (landNow != landEnc) {
                    stopCapture();
                    try { startCapture(); } catch (Throwable t) { stopSelf(); return; }
                }
                main.postDelayed(this, 700);
            }
        }, 700);
    }

    // ---------- red ----------

    private void startServer() throws Exception {
        server = new ServerSocket(0);
        final int port = server.getLocalPort();
        Thread t = new Thread(() -> {
            while (running) {
                try {
                    Socket s = server.accept();
                    s.setTcpNoDelay(true);
                    new Thread(() -> handshake(s), "gc-mirror-hs").start();
                } catch (Throwable e) {
                    if (!running) return;
                }
            }
        }, "gc-mirror-accept");
        t.start();

        nsd = getSystemService(NsdManager.class);
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName("Gimbal Control · " + Build.MODEL);
        info.setServiceType(GcProto.SERVICE_TYPE);
        info.setPort(port);
        nsdListener = new NsdManager.RegistrationListener() {
            @Override public void onRegistrationFailed(NsdServiceInfo s, int e) {}
            @Override public void onUnregistrationFailed(NsdServiceInfo s, int e) {}
            @Override public void onServiceRegistered(NsdServiceInfo s) {}
            @Override public void onServiceUnregistered(NsdServiceInfo s) {}
        };
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, nsdListener);
    }

    private synchronized boolean throttled() {
        long now = System.currentTimeMillis();
        if (now - failureWindow > 60_000) { failureWindow = now; failures = 0; }
        return failures >= 5;
    }

    private synchronized void fail() {
        failures++;
    }

    private void handshake(Socket s) {
        try {
            if (throttled()) { s.close(); return; }
            s.setSoTimeout(8000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
            byte[] nS = GcProto.nonce();
            out.write(GcProto.MAGIC);
            out.write(nS);
            out.writeUTF(Build.MODEL);
            out.flush();

            byte[] magic = new byte[4];
            in.readFully(magic);
            if (!GcProto.same(magic, GcProto.MAGIC)) { s.close(); return; }
            byte[] nC = new byte[16];
            in.readFully(nC);
            byte[] proof = new byte[32];
            in.readFully(proof);
            String name = in.readUTF();

            String code = GcMirror.hostCode(this);
            if (!GcProto.same(proof, GcProto.hmac(code, "gc-cli", nS, nC))) {
                fail();
                out.writeByte(0);
                out.flush();
                s.close();
                return;
            }
            out.writeByte(1);
            out.write(GcProto.hmac(code, "gc-srv", nS, nC));
            out.flush();
            s.setSoTimeout(15000);

            byte[] key = GcProto.hmac(code, "gc-key", nS, nC);
            Client c = new Client(s, in, out, key, name);
            Client old = client;
            client = c;
            if (old != null) old.close();
            c.start();
            c.sendConfig();
            byte[] cfg = codecConfig;
            if (cfg != null) c.sendVideo(MediaCodec.BUFFER_FLAG_CODEC_CONFIG, 0, cfg);
            requestKeyFrame();
            GcMirror.refreshButton();
        } catch (Throwable t) {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    private final class Client {
        final Socket socket;
        final DataInputStream in;
        final DataOutputStream out;
        final GcProto.Sealer tx, rx;
        final String name;
        final ArrayBlockingQueue<Object[]> queue = new ArrayBlockingQueue<>(45);
        volatile boolean open = true;
        volatile boolean waitKey = true;

        Client(Socket s, DataInputStream in, DataOutputStream out, byte[] key, String name) throws Exception {
            this.socket = s;
            this.in = in;
            this.out = out;
            this.name = name;
            this.tx = new GcProto.Sealer(key, 1, true);
            this.rx = new GcProto.Sealer(key, 2, false);
        }

        void start() {
            new Thread(this::writer, "gc-mirror-tx").start();
            new Thread(this::reader, "gc-mirror-rx").start();
        }

        void sendConfig() {
            ByteBuffer b = ByteBuffer.allocate(16);
            b.putInt(encW).putInt(encH).putInt(dispW).putInt(dispH);
            queue.clear();
            queue.offer(new Object[]{GcProto.T_CONFIG, b.array()});
        }

        void sendVideo(int flags, long pts, byte[] data) {
            boolean key = (flags & (MediaCodec.BUFFER_FLAG_KEY_FRAME | MediaCodec.BUFFER_FLAG_CODEC_CONFIG)) != 0;
            if (waitKey && !key) return;
            if (key) waitKey = false;
            ByteBuffer b = ByteBuffer.allocate(12 + data.length);
            b.putInt(flags).putLong(pts).put(data);
            if (!queue.offer(new Object[]{GcProto.T_VIDEO, b.array()})) {
                queue.clear();
                byte[] cfg = codecConfig;
                if (cfg != null) {
                    ByteBuffer c = ByteBuffer.allocate(12 + cfg.length);
                    c.putInt(MediaCodec.BUFFER_FLAG_CODEC_CONFIG).putLong(0).put(cfg);
                    queue.offer(new Object[]{GcProto.T_VIDEO, c.array()});
                }
                waitKey = true;
                requestKeyFrame();
            }
        }

        private void writer() {
            try {
                while (open) {
                    Object[] m = queue.poll(1, java.util.concurrent.TimeUnit.SECONDS);
                    if (m == null) {
                        tx.write(out, GcProto.T_PING, new byte[0], 0, 0);
                        continue;
                    }
                    byte[] d = (byte[]) m[1];
                    tx.write(out, (Byte) m[0], d, 0, d.length);
                }
            } catch (Throwable t) {
                close();
            }
        }

        private void reader() {
            try {
                while (open) {
                    byte[] m = rx.read(in);
                    ByteBuffer b = ByteBuffer.wrap(m);
                    byte type = b.get();
                    if (type == GcProto.T_TOUCH) {
                        int action = b.get();
                        int index = b.get();
                        int n = b.get();
                        int[] ids = new int[n];
                        float[] xs = new float[n], ys = new float[n];
                        for (int i = 0; i < n; i++) {
                            ids[i] = b.get();
                            xs[i] = clamp(b.getFloat());
                            ys[i] = clamp(b.getFloat());
                        }
                        Rect r = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
                        GcMirror.inject(action, index, ids, xs, ys, r.width(), r.height());
                    } else if (type == GcProto.T_KEYFRAME) {
                        requestKeyFrame();
                    } else if (type == GcProto.T_SHUTTER) {
                        GcAssist.shutter();
                    } else if (type == GcProto.T_POS) {
                        final byte op = b.get();
                        final int secs = b.getInt();
                        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                            String msg = GcPositions.perform(op, secs);
                            if (msg != null) {
                                android.app.Activity act = GcMirror.resumed.get();
                                if (act != null) GcAssist.Alerts.banner(act, msg, false);
                                GcAssist.Alerts.note(msg);
                            }
                        });
                    }
                }
            } catch (Throwable t) {
                close();
            }
        }

        void close() {
            if (!open) return;
            open = false;
            try { socket.close(); } catch (Throwable ignored) {}
            if (client == this) client = null;
            GcMirror.refreshButton();
        }
    }

    private static float clamp(float v) {
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }

    static String localIp() {
        try {
            String best = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address)) continue;
                    String n = ni.getName();
                    if (n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan")) return a.getHostAddress();
                    if (best == null && !n.startsWith("rmnet")) best = a.getHostAddress();
                }
            }
            return best;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------- notificación ----------

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Espejado", NotificationManager.IMPORTANCE_LOW));
        Intent stop = new Intent(this, GcMirrorStopReceiver.class);
        PendingIntent pStop = PendingIntent.getBroadcast(this, 0, stop, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(getApplicationInfo().icon)
                .setContentTitle("Espejado activo")
                .setContentText("Código: " + GcMirror.pretty(GcMirror.hostCode(this)))
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Detener", pStop).build())
                .build();
    }
}
