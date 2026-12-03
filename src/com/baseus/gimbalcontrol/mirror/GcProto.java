package com.baseus.gimbalcontrol.mirror;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Protocolo del espejado.
 *
 * Saludo (en claro):
 *   servidor -> "GCM1" + nonceS(16) + nombre(UTF)
 *   cliente  -> "GCM1" + nonceC(16) + HMAC(código, "gc-cli"|nS|nC)
 *   servidor -> 1 byte (1 = ok, 0 = código incorrecto) + HMAC(código, "gc-srv"|nS|nC)
 * Después, cada mensaje va cifrado con AES-GCM: int largo + (tipo + datos) cifrados.
 */
final class GcProto {
    static final String SERVICE_TYPE = "_gimbalctl._tcp.";
    static final byte[] MAGIC = {'G', 'C', 'M', '1'};

    static final byte T_CONFIG = 1;   // int w, int h
    static final byte T_VIDEO = 2;    // int flags, long pts, bytes
    static final byte T_TOUCH = 3;    // byte action, byte index, byte n, n * (byte id, float x, float y)
    static final byte T_PING = 4;
    static final byte T_KEYFRAME = 5;
    static final byte T_SHUTTER = 6;  // tablet -> teléfono: disparar/grabar
    static final byte T_POS = 8;      // tablet -> teléfono: byte op, int segundos (posiciones guardadas)
    static final byte T_STATUS = 7;   // teléfono -> tablet: byte %bat, byte cargando, byte gimbal, long MB libres, short n + alerta UTF-8

    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RNG = new SecureRandom();

    private GcProto() {}

    static String newCode() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++) b.append(ALPHABET.charAt(RNG.nextInt(ALPHABET.length())));
        return b.toString();
    }

    static String normalizeCode(String s) {
        return s == null ? "" : s.trim().toUpperCase().replace(" ", "").replace("-", "");
    }

    static byte[] nonce() {
        byte[] n = new byte[16];
        RNG.nextBytes(n);
        return n;
    }

    static byte[] hmac(String code, String label, byte[] a, byte[] b) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(code.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        m.update(label.getBytes(StandardCharsets.UTF_8));
        m.update(a);
        m.update(b);
        return m.doFinal();
    }

    static boolean same(byte[] a, byte[] b) {
        return MessageDigest.isEqual(a, b);
    }

    static void readFully(DataInputStream in, byte[] b) throws IOException {
        in.readFully(b);
    }

    /** Canal cifrado en una dirección. */
    static final class Sealer {
        private final Cipher c;
        private final SecretKeySpec key;
        private final int dir;
        private long counter;

        Sealer(byte[] k, int dir, boolean encrypt) throws Exception {
            this.key = new SecretKeySpec(k, 0, 16, "AES");
            this.dir = dir;
            this.c = Cipher.getInstance("AES/GCM/NoPadding");
            this.encrypt = encrypt;
        }

        private final boolean encrypt;

        private GCMParameterSpec iv() {
            ByteBuffer b = ByteBuffer.allocate(12);
            b.putInt(dir);
            b.putLong(counter++);
            return new GCMParameterSpec(128, b.array());
        }

        synchronized void write(DataOutputStream out, byte type, byte[] data, int off, int len) throws Exception {
            c.init(Cipher.ENCRYPT_MODE, key, iv());
            byte[] plain = new byte[len + 1];
            plain[0] = type;
            System.arraycopy(data, off, plain, 1, len);
            byte[] sealed = c.doFinal(plain);
            out.writeInt(sealed.length);
            out.write(sealed);
            out.flush();
        }

        byte[] read(DataInputStream in) throws Exception {
            int len = in.readInt();
            if (len <= 16 || len > 8 * 1024 * 1024) throw new IOException("largo inválido");
            byte[] sealed = new byte[len];
            in.readFully(sealed);
            c.init(Cipher.DECRYPT_MODE, key, iv());
            return c.doFinal(sealed);
        }
    }
}
