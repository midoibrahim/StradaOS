package com.stradaos.launcher;

import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Proceso auxiliar ligero ejecutado bajo UID 2000 (shell, vía ADB inalámbrico / Shizuku) o UID 0 (root):
 *   CLASSPATH=<base.apk> app_process /system/bin com.stradaos.launcher.PanelPrivilegeServer <socket> <token>
 *
 * Mantiene abierto InputManager en memoria para inyectar gestos multitáctiles (arrastre y pellizco en Google Maps)
 * en menos de 0,5 ms por cuadro sin abrir procesos nuevos en cada toque, y lanza actividades en el VirtualDisplay
 * indicado.
 */
public final class PanelPrivilegeServer {

    static final byte CMD_PING = 1;
    static final byte CMD_INJECT_MOTION = 2;
    static final byte CMD_INJECT_KEY = 3;
    static final byte CMD_START_COMPONENT = 4;
    static final byte CMD_START_INTENT = 5;
    static final byte CMD_SHUTDOWN = 6;

    private static Object inputMgr;
    private static Method injectMethod;
    private static Method createForwarderMethod;
    private static Method forwardEventMethod;
    private static Method setDisplayMotion;
    private static Method setDisplayInput;
    private static final java.util.HashMap<Integer, Object> forwarders = new java.util.HashMap<Integer, Object>();

    private PanelPrivilegeServer() { }

    public static void main(String[] args) {
        if (args == null || args.length < 2) {
            System.err.println("Uso: PanelPrivilegeServer <socket> <token>");
            System.exit(2);
            return;
        }
        final String sockName = args[0];
        final String token = args[1];
        try {
            if (Looper.getMainLooper() == null) Looper.prepareMainLooper();
        } catch (Throwable ignored) { }

        initReflection();

        LocalServerSocket server = null;
        try {
            server = new LocalServerSocket(sockName);
        } catch (Throwable e) {
            System.err.println("No se pudo abrir LocalServerSocket " + sockName + ": " + e);
            System.exit(3);
            return;
        }

        System.out.println("STRADA_PANEL_READY uid=" + Process.myUid());
        System.out.flush();

        final LocalServerSocket srv = server;
        while (true) {
            try {
                final LocalSocket client = srv.accept();
                Thread t = new Thread(new Runnable() {
                    public void run() { handleClient(srv, client, token); }
                }, "StradaPanelClient");
                t.setDaemon(true);
                t.start();
            } catch (Throwable e) {
                break;
            }
        }
        try { srv.close(); } catch (Throwable ignored) { }
        System.exit(0);
    }

    private static void initReflection() {
        try {
            Class<?> imCls = Class.forName("android.hardware.input.InputManager");
            Method getInst = imCls.getDeclaredMethod("getInstance");
            getInst.setAccessible(true);
            inputMgr = getInst.invoke(null);
            injectMethod = imCls.getMethod("injectInputEvent", InputEvent.class, int.class);
            injectMethod.setAccessible(true);
            try {
                createForwarderMethod = imCls.getDeclaredMethod("createInputForwarder", int.class);
                createForwarderMethod.setAccessible(true);
            } catch (Throwable ignored) { }
        } catch (Throwable ignored) { }
        String[] fwdIfaces = new String[]{"android.app.IInputForwarder", "android.view.IInputForwarder"};
        for (int i = 0; i < fwdIfaces.length && forwardEventMethod == null; i++) {
            try {
                Class<?> fc = Class.forName(fwdIfaces[i]);
                Method m = fc.getMethod("forwardEvent", InputEvent.class);
                m.setAccessible(true);
                forwardEventMethod = m;
            } catch (Throwable ignored) { }
        }
        try {
            setDisplayInput = InputEvent.class.getDeclaredMethod("setDisplayId", int.class);
            setDisplayInput.setAccessible(true);
        } catch (Throwable ignored) {
            try {
                setDisplayInput = InputEvent.class.getMethod("setDisplayId", int.class);
                setDisplayInput.setAccessible(true);
            } catch (Throwable ignored2) { }
        }
        try {
            setDisplayMotion = MotionEvent.class.getDeclaredMethod("setDisplayId", int.class);
            setDisplayMotion.setAccessible(true);
        } catch (Throwable ignored) {
            try {
                setDisplayMotion = MotionEvent.class.getMethod("setDisplayId", int.class);
                setDisplayMotion.setAccessible(true);
            } catch (Throwable ignored2) { }
        }
    }

    private static Method findForwardMethod(Object fwd) {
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

    static boolean dispatchToDisplay(InputEvent ev, int displayId) {
        if (ev == null || displayId <= 0) return false;
        // 1) Android 8–11: IInputForwarder (InputManager.createInputForwarder) encamina directo al VirtualDisplay
        if (inputMgr != null && createForwarderMethod != null) {
            try {
                Integer key = Integer.valueOf(displayId);
                Object fwd = forwarders.get(key);
                if (fwd == null) {
                    fwd = createForwarderMethod.invoke(inputMgr, key);
                    if (fwd != null) forwarders.put(key, fwd);
                }
                if (fwd != null) {
                    Method fm = forwardEventMethod;
                    if (fm == null || !fm.getDeclaringClass().isInstance(fwd)) {
                        fm = findForwardMethod(fwd);
                        if (fm != null) forwardEventMethod = fm;
                    }
                    if (fm != null) {
                        Object res = fm.invoke(fwd, ev);
                        if (!(res instanceof Boolean) || ((Boolean) res).booleanValue()) return true;
                    }
                }
            } catch (Throwable e) {
                forwarders.remove(Integer.valueOf(displayId));
            }
        }
        // 2) Android 10–15: InputEvent.setDisplayId + InputManager.injectInputEvent
        applyDisplayId(ev, displayId);
        return injectEvent(ev, 0);
    }

    static void applyDisplayId(InputEvent ev, int displayId) {
        if (ev == null || displayId < 0) return;
        try {
            if (ev instanceof MotionEvent && setDisplayMotion != null) {
                setDisplayMotion.invoke(ev, Integer.valueOf(displayId));
                return;
            }
        } catch (Throwable ignored) { }
        try {
            if (setDisplayInput != null) setDisplayInput.invoke(ev, Integer.valueOf(displayId));
        } catch (Throwable ignored) { }
    }

    static boolean injectEvent(InputEvent ev, int mode) {
        if (inputMgr == null || injectMethod == null || ev == null) return false;
        try {
            Object r = injectMethod.invoke(inputMgr, ev, Integer.valueOf(mode));
            return r instanceof Boolean ? ((Boolean) r).booleanValue() : true;
        } catch (Throwable e) {
            return false;
        }
    }

    private static void handleClient(LocalServerSocket srv, LocalSocket sock, String expectedToken) {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(sock.getInputStream(), 4096));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(sock.getOutputStream(), 1024));
            String auth = in.readUTF();
            if (expectedToken == null || !expectedToken.equals(auth)) {
                try { sock.close(); } catch (Throwable ignored) { }
                return;
            }
            while (true) {
                int cmd = in.read();
                if (cmd < 0) break;
                switch ((byte) cmd) {
                    case CMD_PING:
                        out.writeByte(1);
                        out.writeInt(Process.myUid());
                        out.flush();
                        break;
                    case CMD_INJECT_MOTION:
                        readAndInjectMotion(in);
                        break;
                    case CMD_INJECT_KEY:
                        readAndInjectKey(in);
                        break;
                    case CMD_START_COMPONENT: {
                        int displayId = in.readInt();
                        String pkg = in.readUTF();
                        String cls = in.readUTF();
                        boolean clearTask = in.readBoolean();
                        boolean ok = execStartComponent(displayId, pkg, cls, clearTask);
                        out.writeBoolean(ok);
                        out.flush();
                        break;
                    }
                    case CMD_START_INTENT: {
                        int displayId = in.readInt();
                        String action = in.readUTF();
                        String uri = in.readUTF();
                        String pkg = in.readUTF();
                        boolean ok = execStartIntent(displayId, action, uri, pkg);
                        out.writeBoolean(ok);
                        out.flush();
                        break;
                    }
                    case CMD_SHUTDOWN:
                        out.writeBoolean(true);
                        out.flush();
                        try { sock.close(); } catch (Throwable ignored) { }
                        try { srv.close(); } catch (Throwable ignored) { }
                        return;
                    default:
                        return;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { sock.close(); } catch (Throwable ignored) { }
        }
    }

    private static void readAndInjectMotion(DataInputStream in) throws Exception {
        int displayId = in.readInt();
        long downDelta = in.readLong();
        int action = in.readInt();
        int count = in.readInt();
        int meta = in.readInt();
        int button = in.readInt();
        int edge = in.readInt();
        int flags = in.readInt();
        if (count <= 0 || count > 10) return;

        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        int actMasked = action & MotionEvent.ACTION_MASK;
        boolean upOrCancel = actMasked == MotionEvent.ACTION_UP || actMasked == MotionEvent.ACTION_CANCEL;
        for (int i = 0; i < count; i++) {
            MotionEvent.PointerProperties pp = new MotionEvent.PointerProperties();
            pp.id = in.readInt();
            int tt = in.readInt();
            pp.toolType = tt == MotionEvent.TOOL_TYPE_FINGER || tt == MotionEvent.TOOL_TYPE_STYLUS
                ? tt : MotionEvent.TOOL_TYPE_FINGER;
            props[i] = pp;

            MotionEvent.PointerCoords pc = new MotionEvent.PointerCoords();
            pc.x = in.readFloat();
            pc.y = in.readFloat();
            float pr = in.readFloat();
            float sz = in.readFloat();
            pc.pressure = upOrCancel ? 0f : (pr > 0f ? pr : 1.0f);
            pc.size = sz > 0f ? sz : 0.1f;
            pc.touchMajor = 8.0f;
            pc.touchMinor = 8.0f;
            pc.toolMajor = 8.0f;
            pc.toolMinor = 8.0f;
            coords[i] = pc;
        }
        long now = SystemClock.uptimeMillis();
        long downTime = Math.max(0L, now - Math.max(0L, downDelta));
        MotionEvent ev = MotionEvent.obtain(downTime, now, action, count, props, coords,
            meta, 0, 1.0f, 1.0f, 0, edge, InputDevice.SOURCE_TOUCHSCREEN, flags);
        try {
            dispatchToDisplay(ev, displayId);
        } finally {
            ev.recycle();
        }
    }

    private static void readAndInjectKey(DataInputStream in) throws Exception {
        int displayId = in.readInt();
        int keyCode = in.readInt();
        long now = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0, -1, 0,
            KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD);
        KeyEvent up = new KeyEvent(now, now + 15, KeyEvent.ACTION_UP, keyCode, 0, 0, -1, 0,
            KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD);
        dispatchToDisplay(down, displayId);
        dispatchToDisplay(up, displayId);
    }

    private static boolean execStartComponent(int displayId, String pkg, String cls, boolean clearTask) {
        if (pkg == null || pkg.length() == 0) return false;
        String comp = cls != null && cls.length() > 0 ? (pkg + "/" + cls) : null;
        List<String> args = new ArrayList<String>();
        args.add("/system/bin/cmd");
        args.add("activity");
        args.add("start-activity");
        args.add("--user");
        args.add("0");
        if (displayId >= 0) {
            args.add("--display");
            args.add(String.valueOf(displayId));
            args.add("--windowingMode");
            args.add("1");
        }
        args.add("-a");
        args.add("android.intent.action.MAIN");
        args.add("-c");
        args.add("android.intent.category.LAUNCHER");
        // 0x10000000 = NEW_TASK, 0x00200000 = RESET_TASK_IF_NEEDED, 0x00008000 = CLEAR_TASK
        int flags = clearTask ? 0x10008000 : 0x10200000;
        args.add("-f");
        args.add(String.valueOf(flags));
        if (comp != null) {
            args.add("-n");
            args.add(comp);
        } else {
            args.add(pkg);
        }
        if (runCmd(args)) return true;

        // Respaldo para Android 8–9 donde «am start» no acepta --windowingMode
        List<String> fb = new ArrayList<String>();
        fb.add("/system/bin/am");
        fb.add("start");
        if (displayId >= 0) {
            fb.add("--display");
            fb.add(String.valueOf(displayId));
        }
        fb.add("-a");
        fb.add("android.intent.action.MAIN");
        fb.add("-c");
        fb.add("android.intent.category.LAUNCHER");
        fb.add("-f");
        fb.add(String.valueOf(flags));
        if (comp != null) {
            fb.add("-n");
            fb.add(comp);
        } else {
            fb.add(pkg);
        }
        return runCmd(fb);
    }

    private static boolean execStartIntent(int displayId, String action, String uri, String pkg) {
        List<String> args = new ArrayList<String>();
        args.add("/system/bin/cmd");
        args.add("activity");
        args.add("start-activity");
        args.add("--user");
        args.add("0");
        if (displayId >= 0) {
            args.add("--display");
            args.add(String.valueOf(displayId));
            args.add("--windowingMode");
            args.add("1");
        }
        args.add("-a");
        args.add(action != null && action.length() > 0 ? action : "android.intent.action.VIEW");
        if (uri != null && uri.length() > 0) {
            args.add("-d");
            args.add(uri);
        }
        args.add("-f");
        args.add(String.valueOf(0x10000000));
        if (pkg != null && pkg.length() > 0) args.add(pkg);
        if (runCmd(args)) return true;

        List<String> fb = new ArrayList<String>();
        fb.add("/system/bin/am");
        fb.add("start");
        if (displayId >= 0) {
            fb.add("--display");
            fb.add(String.valueOf(displayId));
        }
        fb.add("-a");
        fb.add(action != null && action.length() > 0 ? action : "android.intent.action.VIEW");
        if (uri != null && uri.length() > 0) {
            fb.add("-d");
            fb.add(uri);
        }
        fb.add("-f");
        fb.add(String.valueOf(0x10000000));
        if (pkg != null && pkg.length() > 0) fb.add(pkg);
        return runCmd(fb);
    }

    private static boolean runCmd(List<String> cmd) {
        try {
            java.lang.Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            byte[] buf = new byte[512];
            StringBuilder sb = new StringBuilder();
            int n;
            while ((n = p.getInputStream().read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
            int rc = p.waitFor();
            String out = sb.toString();
            return rc == 0 && !out.contains("Error:") && !out.contains("SecurityException");
        } catch (Throwable e) {
            return false;
        }
    }
}
