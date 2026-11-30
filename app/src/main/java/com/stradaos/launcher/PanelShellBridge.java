package com.stradaos.launcher;

import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Base64;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;

/**
 * Puente de privilegios de doble modo para el motor de tarjetas de apps (AppPanelView):
 *   1) Modo A (UID 1000 / StradaOS-platform.apk): inyección y lanzamiento directos en proceso, sin configuración.
 *   2) Modo B (UID 2000 / APK normal en Android 8+): conexión por LocalSocket a {@link PanelPrivilegeServer},
 *      iniciado mediante ADB local (127.0.0.1:5555 o puerto elegido), acceso root (su) o comando de Shizuku/ADB.
 */
public final class PanelShellBridge {

    public interface ConnectCb {
        void onDone(boolean ok, String message);
    }

    public static final int MODE_NONE = 0;
    public static final int MODE_SYSTEM_UID = 1;
    public static final int MODE_SHELL_DAEMON = 2;

    private static final int A_CNXN = 0x4e584e43;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_WRTE = 0x45545257;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_AUTH = 0x48545541;
    private static final int ADB_AUTH_TOKEN = 1;
    private static final int ADB_AUTH_SIGNATURE = 2;
    private static final int ADB_AUTH_RSAPUBLICKEY = 3;

    /** Prefijo ASN.1 DigestInfo para SHA-1 exigido por libcrypto_utils en adbd. */
    private static final byte[] SHA1_DIGEST_INFO = new byte[]{
        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    private static final Object LOCK = new Object();
    private static LocalSocket daemonSock;
    private static DataInputStream daemonIn;
    private static DataOutputStream daemonOut;
    private static int daemonUid = -1;
    private static long lastReconnectTry;
    private static String lastError = "";

    private static boolean directReflected;
    private static Object directInputMgr;
    private static Method directInjectMethod;
    private static Method directCreateForwarder;
    private static Method directForwardEvent;
    private static Method directSetDisplayMotion;
    private static Method directSetDisplayInput;
    private static final java.util.HashMap<Integer, Object> directForwarders = new java.util.HashMap<Integer, Object>();
    private static final java.util.HashSet<Integer> failedForwarderDisplays = new java.util.HashSet<Integer>();
    private static volatile String lastTouchRoute = "none";

    private PanelShellBridge() { }

    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= 26;
    }

    public static boolean hasSystemPrivilege(Context c) {
        if (!isSupported()) return false;
        if (Process.myUid() == Process.SYSTEM_UID) return true;
        try {
            return c.checkCallingOrSelfPermission("android.permission.INJECT_EVENTS")
                == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable e) {
            return false;
        }
    }

    public static int activeMode(Context c) {
        if (!isSupported()) return MODE_NONE;
        if (hasSystemPrivilege(c)) return MODE_SYSTEM_UID;
        if (ensureDaemonConnected(c, false)) return MODE_SHELL_DAEMON;
        return MODE_NONE;
    }

    public static boolean canEmbed(Context c) {
        return activeMode(c) != MODE_NONE;
    }

    public static String statusSummary(Context c) {
        if (!isSupported()) return I18n.t("Requiere Android 8.0 o superior");
        int m = activeMode(c);
        if (m == MODE_SYSTEM_UID) return I18n.t("Activo · Sistema (UID 1000)");
        if (m == MODE_SHELL_DAEMON) return I18n.t("Activo · Puente ADB/Shell") + " (UID " + daemonUid + ")";
        return I18n.t("Sin activar · Usando mapa de StradaOS");
    }

    public static String lastError() {
        return lastError + (lastTouchRoute != null && !"none".equals(lastTouchRoute) ? " [touch=" + lastTouchRoute + "]" : "");
    }

    public static void clearDisplayCache(int displayId) {
        synchronized (LOCK) {
            directForwarders.remove(Integer.valueOf(displayId));
            failedForwarderDisplays.remove(Integer.valueOf(displayId));
        }
    }

    public static String socketName(Context c) {
        return "stradaos_panel_" + c.getPackageName().replace('.', '_');
    }

    public static synchronized String getOrCreateToken(Context c) {
        File f = new File(c.getFilesDir(), "panel_daemon.tok");
        try {
            if (f.exists() && f.length() >= 16) {
                byte[] b = readAll(f);
                String t = new String(b, "UTF-8").trim();
                if (t.length() >= 16) return t;
            }
        } catch (Throwable ignored) { }
        byte[] rnd = new byte[16];
        new SecureRandom().nextBytes(rnd);
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < rnd.length; i++) {
            int v = rnd[i] & 0xFF;
            if (v < 16) sb.append('0');
            sb.append(Integer.toHexString(v));
        }
        String tok = sb.toString();
        try {
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(tok.getBytes("UTF-8"));
            fos.close();
            f.setReadable(false, false);
            f.setReadable(true, true);
        } catch (Throwable ignored) { }
        return tok;
    }

    /** Comando listo para pegar en ADB desde PC, LADB, aShell o Shizuku (rish). */
    public static String manualStartCommand(Context c) {
        String apk = c.getPackageCodePath();
        String sock = socketName(c);
        String tok = getOrCreateToken(c);
        return "CLASSPATH=" + apk + " app_process /system/bin com.stradaos.launcher.PanelPrivilegeServer "
            + sock + " " + tok + " >/dev/null 2>&1 &";
    }

    public static String adbPcCommand(Context c) {
        String pkg = c.getPackageName();
        String sock = socketName(c);
        String tok = getOrCreateToken(c);
        return "adb shell \"CLASSPATH=$(pm path " + pkg + " | cut -d: -f2) app_process /system/bin "
            + "com.stradaos.launcher.PanelPrivilegeServer " + sock + " " + tok + " >/dev/null 2>&1 &\"";
    }

    /** true si el motor intentó reconectar hace poco: un toque que falla en ese momento no significa que la app murió. */
    public static boolean reconnectingRecently() {
        synchronized (LOCK) {
            return lastReconnectTry > 0 && SystemClock.elapsedRealtime() - lastReconnectTry < 5000;
        }
    }

    public static boolean ensureDaemonConnected(Context c, boolean forceNow) {
        synchronized (LOCK) {
            if (daemonSock != null && daemonOut != null) {
                try {
                    daemonOut.writeByte(PanelPrivilegeServer.CMD_PING);
                    daemonOut.flush();
                    int ok = daemonIn.readByte();
                    daemonUid = daemonIn.readInt();
                    if (ok == 1) return true;
                } catch (Throwable e) {
                    closeDaemonLocked();
                }
            }
            long now = SystemClock.elapsedRealtime();
            if (!forceNow && lastReconnectTry > 0 && now - lastReconnectTry < 2500) return false;
            lastReconnectTry = now;
            return tryConnectSocketLocked(c);
        }
    }

    private static boolean tryConnectSocketLocked(Context c) {
        LocalSocket s = null;
        try {
            s = new LocalSocket();
            s.connect(new LocalSocketAddress(socketName(c), LocalSocketAddress.Namespace.ABSTRACT));
            s.setSoTimeout(1500);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 1024));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), 4096));
            out.writeUTF(getOrCreateToken(c));
            out.writeByte(PanelPrivilegeServer.CMD_PING);
            out.flush();
            int ok = in.readByte();
            int uid = in.readInt();
            if (ok == 1) {
                s.setSoTimeout(3000);
                daemonSock = s;
                daemonIn = in;
                daemonOut = out;
                daemonUid = uid;
                lastError = "";
                return true;
            }
        } catch (Throwable ignored) {
        }
        if (s != null) try { s.close(); } catch (Throwable ignored) { }
        return false;
    }

    private static void closeDaemonLocked() {
        if (daemonSock != null) {
            try { daemonSock.close(); } catch (Throwable ignored) { }
        }
        daemonSock = null;
        daemonIn = null;
        daemonOut = null;
        daemonUid = -1;
    }

    // ── Arranque por Root (su) o ADB inalámbrico local (127.0.0.1:puerto) ──

    public static void connectViaRoot(final Context c, final ConnectCb cb) {
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            public void run() {
                boolean ok = false;
                String msg;
                try {
                    String cmd = manualStartCommand(c);
                    java.lang.Process p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
                    p.waitFor();
                    for (int i = 0; i < 12; i++) {
                        Thread.sleep(150);
                        if (ensureDaemonConnected(c, true)) { ok = true; break; }
                    }
                    msg = ok ? I18n.t("Puente activado con acceso root")
                             : I18n.t("Este equipo no concedió acceso root (prueba con ADB inalámbrico)");
                } catch (Throwable e) {
                    lastError = String.valueOf(e);
                    msg = I18n.t("No se encontró acceso root en esta pantalla");
                }
                final boolean fok = ok;
                final String fmsg = msg;
                h.post(new Runnable() { public void run() { if (cb != null) cb.onDone(fok, fmsg); } });
            }
        }, "StradaPanelRoot").start();
    }

    public static void connectViaLocalAdb(final Context c, final int port, final ConnectCb cb) {
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            public void run() {
                boolean ok = false;
                String msg;
                try {
                    String err = startDaemonOverLocalAdb(c, port);
                    if (err == null) {
                        for (int i = 0; i < 16; i++) {
                            Thread.sleep(180);
                            if (ensureDaemonConnected(c, true)) { ok = true; break; }
                        }
                        msg = ok ? I18n.t("Puente ADB conectado correctamente")
                                 : I18n.t("ADB aceptó la orden pero el servicio no respondió");
                    } else {
                        lastError = err;
                        msg = err;
                    }
                } catch (Throwable e) {
                    lastError = String.valueOf(e);
                    msg = I18n.t("Error al conectar con ADB local") + ": " + e.getMessage();
                }
                final boolean fok = ok;
                final String fmsg = msg;
                h.post(new Runnable() { public void run() { if (cb != null) cb.onDone(fok, fmsg); } });
            }
        }, "StradaPanelAdb").start();
    }

    private static String startDaemonOverLocalAdb(Context c, int port) {
        Socket sock = null;
        try {
            KeyPair kp = loadOrCreateAdbKeyPair(c);
            sock = new Socket();
            sock.connect(new InetSocketAddress("127.0.0.1", port), 3500);
            sock.setSoTimeout(15000);
            InputStream in = sock.getInputStream();
            OutputStream out = sock.getOutputStream();

            sendAdbPacket(out, A_CNXN, 0x01000000, 4096, "host::stradaos\0".getBytes("UTF-8"));
            boolean sentSignature = false;

            while (true) {
                AdbMsg m = readAdbPacket(in);
                if (m == null) return I18n.t("ADB cerró la conexión (¿autorizaste la ventana de depuración?)");
                if (m.cmd == A_AUTH && m.arg0 == ADB_AUTH_TOKEN) {
                    if (!sentSignature) {
                        sentSignature = true;
                        byte[] sig = signAdbToken(kp.getPrivate(), m.payload);
                        sendAdbPacket(out, A_AUTH, ADB_AUTH_SIGNATURE, 0, sig);
                    } else {
                        byte[] pub = encodeAndroidRsaPublicKey((RSAPublicKey) kp.getPublic());
                        sendAdbPacket(out, A_AUTH, ADB_AUTH_RSAPUBLICKEY, 0, pub);
                    }
                } else if (m.cmd == A_CNXN) {
                    break;
                }
            }

            String shellCmd = "shell:" + manualStartCommand(c) + "\0";
            sendAdbPacket(out, A_OPEN, 1, 0, shellCmd.getBytes("UTF-8"));
            long deadline = SystemClock.elapsedRealtime() + 3000;
            while (SystemClock.elapsedRealtime() < deadline) {
                sock.setSoTimeout(800);
                try {
                    AdbMsg m = readAdbPacket(in);
                    if (m == null || m.cmd == A_CLSE) break;
                    if (m.cmd == A_WRTE) sendAdbPacket(out, A_OKAY, 1, m.arg0, null);
                } catch (Throwable timeout) {
                    break;
                }
            }
            return null;
        } catch (java.net.ConnectException ce) {
            return I18n.t("No hay ADB activo en 127.0.0.1:{}. Activa «Depuración inalámbrica» o ejecuta «adb tcpip 5555» una vez.")
                .replace("{}", String.valueOf(port));
        } catch (Throwable e) {
            return I18n.t("No se pudo conectar por ADB") + ": " + e.getMessage();
        } finally {
            if (sock != null) try { sock.close(); } catch (Throwable ignored) { }
        }
    }

    private static final class AdbMsg {
        int cmd, arg0, arg1;
        byte[] payload;
    }

    private static void sendAdbPacket(OutputStream out, int cmd, int arg0, int arg1, byte[] payload) throws Exception {
        int len = payload == null ? 0 : payload.length;
        int sum = 0;
        if (payload != null) {
            for (int i = 0; i < payload.length; i++) sum += (payload[i] & 0xFF);
        }
        ByteBuffer hdr = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        hdr.putInt(cmd);
        hdr.putInt(arg0);
        hdr.putInt(arg1);
        hdr.putInt(len);
        hdr.putInt(sum);
        hdr.putInt(cmd ^ 0xFFFFFFFF);
        out.write(hdr.array());
        if (len > 0) out.write(payload);
        out.flush();
    }

    private static AdbMsg readAdbPacket(InputStream in) throws Exception {
        byte[] hb = readExact(in, 24);
        if (hb == null) return null;
        ByteBuffer hdr = ByteBuffer.wrap(hb).order(ByteOrder.LITTLE_ENDIAN);
        AdbMsg m = new AdbMsg();
        m.cmd = hdr.getInt();
        m.arg0 = hdr.getInt();
        m.arg1 = hdr.getInt();
        int len = hdr.getInt();
        hdr.getInt(); // checksum
        hdr.getInt(); // magic
        if (len < 0 || len > 1024 * 1024) return null;
        m.payload = len == 0 ? new byte[0] : readExact(in, len);
        return m;
    }

    private static byte[] readExact(InputStream in, int len) throws Exception {
        byte[] b = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(b, off, len - off);
            if (n < 0) return null;
            off += n;
        }
        return b;
    }

    private static byte[] signAdbToken(PrivateKey priv, byte[] token) throws Exception {
        byte[] msg = new byte[SHA1_DIGEST_INFO.length + token.length];
        System.arraycopy(SHA1_DIGEST_INFO, 0, msg, 0, SHA1_DIGEST_INFO.length);
        System.arraycopy(token, 0, msg, SHA1_DIGEST_INFO.length, token.length);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, priv);
        return cipher.doFinal(msg);
    }

    private static byte[] encodeAndroidRsaPublicKey(RSAPublicKey pub) throws Exception {
        int words = 64; // 2048 bits / 32
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n = pub.getModulus();
        BigInteger r = BigInteger.ONE.shiftLeft(2048);
        BigInteger rr = r.multiply(r).mod(n);
        BigInteger rem = n.remainder(r32);
        BigInteger n0inv = rem.modInverse(r32).negate().mod(r32);

        ByteBuffer buf = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(words);
        buf.putInt(n0inv.intValue());
        buf.put(toLittleEndian256(n));
        buf.put(toLittleEndian256(rr));
        buf.putInt(pub.getPublicExponent().intValue());

        String b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP);
        return (b64 + " stradaos@android\0").getBytes("UTF-8");
    }

    private static byte[] toLittleEndian256(BigInteger v) {
        byte[] be = v.toByteArray();
        byte[] le = new byte[256];
        int srcEnd = be.length;
        for (int i = 0; i < 256; i++) {
            int srcIdx = srcEnd - 1 - i;
            le[i] = srcIdx >= 0 ? be[srcIdx] : 0;
        }
        return le;
    }

    private static KeyPair loadOrCreateAdbKeyPair(Context c) throws Exception {
        File privF = new File(c.getFilesDir(), "adb_rsa.pk8");
        File pubF = new File(c.getFilesDir(), "adb_rsa.pub");
        if (privF.exists() && pubF.exists()) {
            try {
                KeyFactory kf = KeyFactory.getInstance("RSA");
                PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(readAll(privF)));
                java.security.PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(readAll(pubF)));
                return new KeyPair(pub, priv);
            } catch (Throwable ignored) { }
        }
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        FileOutputStream fo1 = new FileOutputStream(privF);
        fo1.write(kp.getPrivate().getEncoded());
        fo1.close();
        privF.setReadable(false, false);
        privF.setReadable(true, true);
        FileOutputStream fo2 = new FileOutputStream(pubF);
        fo2.write(kp.getPublic().getEncoded());
        fo2.close();
        return kp;
    }

    private static byte[] readAll(File f) throws Exception {
        FileInputStream fis = new FileInputStream(f);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
        fis.close();
        return bos.toByteArray();
    }

    // ── Inyección de toques, teclas y lanzamiento de actividades en el VirtualDisplay ──

    private static void ensureDirectReflection(Context c) {
        if (directReflected) return;
        directReflected = true;
        try {
            Class<?> imCls = Class.forName("android.hardware.input.InputManager");
            try {
                Method getInst = imCls.getDeclaredMethod("getInstance");
                getInst.setAccessible(true);
                directInputMgr = getInst.invoke(null);
            } catch (Throwable e) {
                if (c != null) directInputMgr = c.getApplicationContext().getSystemService("input");
            }
            if (directInputMgr != null) {
                directInjectMethod = imCls.getMethod("injectInputEvent", InputEvent.class, int.class);
                directInjectMethod.setAccessible(true);
            }
            try {
                directCreateForwarder = imCls.getDeclaredMethod("createInputForwarder", int.class);
                directCreateForwarder.setAccessible(true);
            } catch (Throwable ignored) { }
        } catch (Throwable ignored) { }
        String[] fwdIfaces = new String[]{"android.app.IInputForwarder", "android.view.IInputForwarder"};
        for (int i = 0; i < fwdIfaces.length && directForwardEvent == null; i++) {
            try {
                Class<?> fc = Class.forName(fwdIfaces[i]);
                Method m = fc.getMethod("forwardEvent", InputEvent.class);
                m.setAccessible(true);
                directForwardEvent = m;
            } catch (Throwable ignored) { }
        }
        try {
            directSetDisplayInput = InputEvent.class.getDeclaredMethod("setDisplayId", int.class);
            directSetDisplayInput.setAccessible(true);
        } catch (Throwable ignored) {
            try {
                directSetDisplayInput = InputEvent.class.getMethod("setDisplayId", int.class);
                directSetDisplayInput.setAccessible(true);
            } catch (Throwable ignored2) { }
        }
        try {
            directSetDisplayMotion = MotionEvent.class.getDeclaredMethod("setDisplayId", int.class);
            directSetDisplayMotion.setAccessible(true);
        } catch (Throwable ignored) {
            try {
                directSetDisplayMotion = MotionEvent.class.getMethod("setDisplayId", int.class);
                directSetDisplayMotion.setAccessible(true);
            } catch (Throwable ignored2) { }
        }
    }

    private static Method findForwardMethodOnInstance(Object fwd) {
        if (fwd == null) return null;
        try {
            Method[] ms = fwd.getClass().getMethods();
            for (int i = 0; i < ms.length; i++) {
                Method m = ms[i];
                String n = m.getName();
                if (("forwardEvent".equals(n) || "forwardInputEvent".equals(n))
                        && m.getParameterTypes().length == 1
                        && m.getParameterTypes()[0].isAssignableFrom(InputEvent.class)) {
                    m.setAccessible(true);
                    return m;
                }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static boolean dispatchDirectEvent(Context c, InputEvent ev, int displayId) {
        ensureDirectReflection(c);
        if (directInputMgr == null) return false;
        Integer key = Integer.valueOf(displayId);

        // Ruta 1 (Android 8–11, idéntica a K7 de CarBox): IInputForwarder encamina directo al VirtualDisplay
        if (directCreateForwarder != null && !failedForwarderDisplays.contains(key)) {
            try {
                Object fwd = directForwarders.get(key);
                if (fwd == null) {
                    fwd = directCreateForwarder.invoke(directInputMgr, key);
                    if (fwd != null) directForwarders.put(key, fwd);
                    else failedForwarderDisplays.add(key);
                }
                if (fwd != null) {
                    Method fm = directForwardEvent;
                    if (fm == null || !fm.getDeclaringClass().isInstance(fwd)) {
                        fm = findForwardMethodOnInstance(fwd);
                        if (fm != null) directForwardEvent = fm;
                    }
                    if (fm != null) {
                        Object r = fm.invoke(fwd, ev);
                        boolean ok = !(r instanceof Boolean) || ((Boolean) r).booleanValue();
                        if (ok) {
                            lastTouchRoute = "FWD/OK";
                            return true;
                        }
                    }
                    directForwarders.remove(key);
                    failedForwarderDisplays.add(key);
                }
            } catch (Throwable e) {
                directForwarders.remove(key);
                failedForwarderDisplays.add(key);
                lastError = String.valueOf(e.getCause() != null ? e.getCause() : e);
            }
        }

        // Ruta 2 (Android 10–15): InputEvent.setDisplayId(displayId) + InputManager.injectInputEvent(ev, 0)
        if (directInjectMethod == null) return false;
        try {
            if (directSetDisplayInput != null) directSetDisplayInput.invoke(ev, key);
            else if (ev instanceof MotionEvent && directSetDisplayMotion != null) directSetDisplayMotion.invoke(ev, key);
            Object r = directInjectMethod.invoke(directInputMgr, ev, Integer.valueOf(0));
            boolean ok = !(r instanceof Boolean) || ((Boolean) r).booleanValue();
            lastTouchRoute = ok ? "IM/OK" : "IM/false";
            return ok;
        } catch (Throwable e) {
            lastTouchRoute = "IM/err";
            lastError = String.valueOf(e.getCause() != null ? e.getCause() : e);
            return false;
        }
    }

    public static boolean injectMotion(Context c, MotionEvent src, int displayId, float scaleX, float scaleY) {
        if (src == null || displayId <= 0 || !isSupported()) return false;
        int count = src.getPointerCount();
        if (count <= 0 || count > 10) return false;

        if (hasSystemPrivilege(c)) {
            int actMasked = src.getActionMasked();
            boolean upOrCancel = actMasked == MotionEvent.ACTION_UP || actMasked == MotionEvent.ACTION_CANCEL;
            MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
            MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
            for (int i = 0; i < count; i++) {
                MotionEvent.PointerProperties pp = new MotionEvent.PointerProperties();
                src.getPointerProperties(i, pp);
                if (pp.toolType != MotionEvent.TOOL_TYPE_FINGER && pp.toolType != MotionEvent.TOOL_TYPE_STYLUS) {
                    pp.toolType = MotionEvent.TOOL_TYPE_FINGER;
                }
                props[i] = pp;

                MotionEvent.PointerCoords pc = new MotionEvent.PointerCoords();
                src.getPointerCoords(i, pc);
                // getX(i)/getY(i) devuelven siempre coordenadas locales de la TextureView (0..vw, 0..vh)
                pc.x = src.getX(i) * scaleX;
                pc.y = src.getY(i) * scaleY;
                pc.pressure = upOrCancel ? 0f : (pc.pressure > 0f ? pc.pressure : 1.0f);
                pc.size = pc.size > 0f ? pc.size : 0.1f;
                if (pc.touchMajor <= 0f) pc.touchMajor = 8.0f;
                if (pc.touchMinor <= 0f) pc.touchMinor = 8.0f;
                if (pc.toolMajor <= 0f) pc.toolMajor = 8.0f;
                if (pc.toolMinor <= 0f) pc.toolMinor = 8.0f;
                coords[i] = pc;
            }
            long now = SystemClock.uptimeMillis();
            long downDelta = Math.max(0L, src.getEventTime() - src.getDownTime());
            long downTime = actMasked == MotionEvent.ACTION_DOWN ? now : Math.max(0L, now - downDelta);
            MotionEvent copy = MotionEvent.obtain(downTime, now, src.getAction(),
                count, props, coords, src.getMetaState(), 0,
                1.0f, 1.0f, 0, src.getEdgeFlags(), InputDevice.SOURCE_TOUCHSCREEN, src.getFlags());
            try {
                return dispatchDirectEvent(c, copy, displayId);
            } finally {
                copy.recycle();
            }
        }

        synchronized (LOCK) {
            if (!ensureDaemonConnected(c, false)) return false;
            try {
                daemonOut.writeByte(PanelPrivilegeServer.CMD_INJECT_MOTION);
                daemonOut.writeInt(displayId);
                long downDelta = Math.max(0L, src.getEventTime() - src.getDownTime());
                daemonOut.writeLong(downDelta);
                daemonOut.writeInt(src.getAction());
                daemonOut.writeInt(count);
                daemonOut.writeInt(src.getMetaState());
                daemonOut.writeInt(src.getButtonState());
                daemonOut.writeInt(src.getEdgeFlags());
                daemonOut.writeInt(src.getFlags());
                MotionEvent.PointerProperties pp = new MotionEvent.PointerProperties();
                MotionEvent.PointerCoords pc = new MotionEvent.PointerCoords();
                for (int i = 0; i < count; i++) {
                    src.getPointerProperties(i, pp);
                    src.getPointerCoords(i, pc);
                    daemonOut.writeInt(pp.id);
                    daemonOut.writeInt(pp.toolType);
                    daemonOut.writeFloat(src.getX(i) * scaleX);
                    daemonOut.writeFloat(src.getY(i) * scaleY);
                    daemonOut.writeFloat(pc.pressure);
                    daemonOut.writeFloat(pc.size);
                }
                daemonOut.flush();
                lastTouchRoute = "DAEMON/OK";
                return true;
            } catch (Throwable e) {
                closeDaemonLocked();
                return false;
            }
        }
    }

    public static boolean injectBack(Context c, int displayId) {
        return injectKey(c, displayId, KeyEvent.KEYCODE_BACK);
    }

    public static boolean injectKey(Context c, int displayId, int keyCode) {
        if (displayId <= 0 || !isSupported()) return false;
        if (hasSystemPrivilege(c)) {
            long now = SystemClock.uptimeMillis();
            KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0, -1, 0,
                KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD);
            KeyEvent up = new KeyEvent(now, now + 15, KeyEvent.ACTION_UP, keyCode, 0, 0, -1, 0,
                KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD);
            boolean a = dispatchDirectEvent(c, down, displayId);
            boolean b = dispatchDirectEvent(c, up, displayId);
            return a || b;
        }
        synchronized (LOCK) {
            if (!ensureDaemonConnected(c, false)) return false;
            try {
                daemonOut.writeByte(PanelPrivilegeServer.CMD_INJECT_KEY);
                daemonOut.writeInt(displayId);
                daemonOut.writeInt(keyCode);
                daemonOut.flush();
                return true;
            } catch (Throwable e) {
                closeDaemonLocked();
                return false;
            }
        }
    }

    public static boolean launchComponentOnDisplay(Context c, ComponentName cn, int displayId, boolean clearTask) {
        if (cn == null || !isSupported()) return false;
        if (!hasSystemPrivilege(c)) {
            synchronized (LOCK) {
                if (ensureDaemonConnected(c, false)) {
                    try {
                        daemonOut.writeByte(PanelPrivilegeServer.CMD_START_COMPONENT);
                        daemonOut.writeInt(displayId);
                        daemonOut.writeUTF(cn.getPackageName());
                        daemonOut.writeUTF(cn.getClassName());
                        daemonOut.writeBoolean(clearTask);
                        daemonOut.flush();
                        if (daemonIn.readBoolean()) return true;
                    } catch (Throwable e) {
                        closeDaemonLocked();
                    }
                }
            }
        }
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setComponent(cn);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | (clearTask ? Intent.FLAG_ACTIVITY_CLEAR_TASK : Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            Bundle opts = makeDisplayOptions(displayId);
            if (opts != null) c.startActivity(i, opts);
            else c.startActivity(i);
            return true;
        } catch (Throwable e) {
            lastError = String.valueOf(e);
            return false;
        }
    }

    public static boolean launchIntentOnDisplay(Context c, Intent intent, int displayId) {
        if (intent == null || !isSupported()) return false;
        if (!hasSystemPrivilege(c)) {
            synchronized (LOCK) {
                if (ensureDaemonConnected(c, false)) {
                    try {
                        daemonOut.writeByte(PanelPrivilegeServer.CMD_START_INTENT);
                        daemonOut.writeInt(displayId);
                        daemonOut.writeUTF(intent.getAction() != null ? intent.getAction() : Intent.ACTION_VIEW);
                        Uri d = intent.getData();
                        daemonOut.writeUTF(d != null ? d.toString() : "");
                        daemonOut.writeUTF(intent.getPackage() != null ? intent.getPackage() : "");
                        daemonOut.flush();
                        if (daemonIn.readBoolean()) return true;
                    } catch (Throwable e) {
                        closeDaemonLocked();
                    }
                }
            }
        }
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Bundle opts = makeDisplayOptions(displayId);
            if (opts != null) c.startActivity(intent, opts);
            else c.startActivity(intent);
            return true;
        } catch (Throwable e) {
            lastError = String.valueOf(e);
            return false;
        }
    }

    private static Bundle makeDisplayOptions(int displayId) {
        if (Build.VERSION.SDK_INT < 26 || displayId < 0) return null;
        try {
            ActivityOptions ao = ActivityOptions.makeBasic();
            ao.setLaunchDisplayId(displayId);
            try {
                Method wm = ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class);
                wm.setAccessible(true);
                wm.invoke(ao, Integer.valueOf(1)); // WINDOWING_MODE_FULLSCREEN
            } catch (Throwable ignored) { }
            return ao.toBundle();
        } catch (Throwable e) {
            return null;
        }
    }
}
