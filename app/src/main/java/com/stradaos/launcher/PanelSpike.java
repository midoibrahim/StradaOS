package com.stradaos.launcher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;

/**
 * PRUEBA DE FASE 1 (temporal, se borra cuando la fase 2 empiece).
 *
 * Responde una sola pregunta: ¿una app en una página oculta sigue viva con su display virtual encendido?
 * Monta dos paneles del motor real ({@link AppPanelView}) con dos apps distintas y las somete a las tres
 * situaciones que el plan necesita, en orden, escribiendo lo que ve en cada una:
 *
 *   1. Las dos visibles: los dos displays existen y las dos apps arrancan.
 *   2. La B oculta con GONE: el TextureView se destruye y el display queda SIN superficie (releaseSurfaceOnly).
 *   3. La B "aparcada": sigue VISIBLE pero fuera de la pantalla, así conserva su superficie y sigue dibujando.
 *
 * Lo que no puede saber desde dentro (si el proceso de la app sigue vivo, si su actividad sigue RESUMED, si el
 * audio sigue sonando) se comprueba por fuera con dumpsys; la lista está en docs/panel-spike.md.
 *
 * Se lanza solo a mano, nunca desde el inicio:
 *
 *   adb shell am start -n com.stradaos.launcher.debug/com.stradaos.launcher.PanelSpike \
 *       --ez go true --es pkgA com.android.settings --es pkgB com.spotify.music
 */
public class PanelSpike extends Activity {

    private static final String TAG = "PanelSpike";

    // Ritmo de la prueba, en milisegundos. Se puede cambiar aquí y volver a compilar.
    private static final long T_BOTH_UP = 7000;    // las dos visibles, ya con la app arrancada
    private static final long T_HIDDEN = 15000;    // la B oculta con GONE
    private static final long T_BACK = 17000;      // la B vuelve a verse
    private static final long T_REATTACHED = 25000; // la B otra vez con superficie
    private static final long T_PARKED = 27000;    // la B aparcada fuera de la pantalla
    private static final long T_END = 35000;       // informe final

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ArrayList<String> report = new ArrayList<String>();
    private SharedPreferences prefs;
    private AppPanelView panelA, panelB;
    private TextView stageTv;
    private String pkgA = "com.android.settings", pkgB = "com.android.deskclock";
    private float s = 1f;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        // La prueba no corre por accidente: hay que pedirla con --ez go true.
        if (getIntent() == null || !getIntent().getBooleanExtra("go", false)) {
            Log.i(TAG, "sin --ez go true, no hago nada");
            finish();
            return;
        }

        String a = getIntent().getStringExtra("pkgA");
        String bb = getIntent().getStringExtra("pkgB");
        if (a != null && a.length() > 0) pkgA = a;
        if (bb != null && bb.length() > 0) pkgB = bb;

        prefs = getSharedPreferences("launcher", MODE_PRIVATE);
        s = Math.max(1f, getResources().getDisplayMetrics().density);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        // Rótulo grande: lo que salga en una captura dice en qué paso va.
        stageTv = new TextView(this);
        stageTv.setTextColor(Color.WHITE);
        stageTv.setTextSize(20);
        stageTv.setPadding(24, 18, 24, 18);
        root.addView(stageTv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout row = new FrameLayout(this);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rlp.topMargin = Math.round(70 * s);
        root.addView(row, rlp);

        panelA = newPanel(pkgA);
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT);
        alp.width = Math.round(getResources().getDisplayMetrics().widthPixels * 0.55f);
        alp.gravity = Gravity.LEFT;
        row.addView(panelA, alp);

        panelB = newPanel(pkgB);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT);
        blp.width = Math.round(getResources().getDisplayMetrics().widthPixels * 0.45f);
        blp.gravity = Gravity.RIGHT;
        row.addView(panelB, blp);

        setContentView(root);

        note("Motor: " + PanelShellBridge.statusSummary(this));
        note("Soportado: " + PanelShellBridge.isSupported() + " · incrustar: " + PanelShellBridge.canEmbed(this)
                + " · modo: " + PanelShellBridge.activeMode(this));
        note("A = " + pkgA + "   B = " + pkgB);
        dump("arranque");

        stage("1/4 las dos visibles");
        h.postDelayed(new Runnable() { public void run() {
            dump("las dos visibles");
            stage("2/4 B oculta (GONE, display sin superficie)");
            panelB.setVisibility(View.GONE);
        }}, T_BOTH_UP);

        h.postDelayed(new Runnable() { public void run() {
            dump("B oculta con GONE");
            stage("3/4 B vuelve a verse (se reengancha la superficie)");
            panelB.setVisibility(View.VISIBLE);
        }}, T_HIDDEN);

        h.postDelayed(new Runnable() { public void run() {
            dump("B de vuelta");
            stage("4/4 B aparcada fuera de la pantalla (superficie viva)");
            // Aparcada: sigue VISIBLE, así el TextureView conserva su superficie, pero nadie la ve.
            panelB.setTranslationX(panelB.getWidth() + 80);
        }}, T_REATTACHED);

        h.postDelayed(new Runnable() { public void run() {
            dump("B aparcada");
            stage("fin");
            write();
        }}, T_PARKED);

        h.postDelayed(new Runnable() { public void run() {
            dump("fin");
            write();
            Log.i(TAG, "listo: " + file().getAbsolutePath());
        }}, T_END);
    }

    /** Un panel del motor real, con la app que se le pida. */
    private AppPanelView newPanel(String pkg) {
        // AppPanelView toma la app de esta preferencia; se pone antes de crear cada panel y se deja como estaba.
        String before = prefs.getString("panel_app", null);
        prefs.edit().putString("panel_app", pkg).commit();
        AppPanelView v = new AppPanelView(this, s, 20 * s, prefs, new AppPanelView.Host() {
            public void onPickPanelApp() { }
            public void onPanelMenu() { }
            public void onFlipToVideo() { }
            public void onOpenFullscreen(ComponentName cn) { }
            public String defaultPanelPkg() { return pkgA; }
        }, false);
        prefs.edit().putString("panel_app", before).commit();
        v.setPageActive(true);
        return v;
    }

    private void stage(String t) {
        if (stageTv != null) stageTv.setText("Fase 1 · " + t);
        Log.i(TAG, "paso: " + t);
    }

    /** Estado de los dos paneles en este instante. */
    private void dump(String when) {
        StringBuilder sb = new StringBuilder();
        sb.append("== ").append(when).append(" ==\n");
        sb.append("A visible=").append(panelA != null ? vis(panelA) : "-").append('\n');
        sb.append(panelA != null ? panelA.diag() : "").append('\n');
        sb.append("B visible=").append(panelB != null ? vis(panelB) : "-").append('\n');
        sb.append(panelB != null ? panelB.diag() : "").append('\n');
        String txt = sb.toString();
        note(txt);
        Log.i(TAG, txt);
    }

    private String vis(View v) {
        if (v == null) return "-";
        String st = v.getVisibility() == View.VISIBLE ? "VISIBLE"
                : v.getVisibility() == View.GONE ? "GONE" : "INVISIBLE";
        return st + " tx=" + Math.round(v.getTranslationX()) + " " + v.getWidth() + "x" + v.getHeight();
    }

    private void note(String line) {
        report.add(line);
    }

    private File file() {
        File dir = getExternalFilesDir("spike");
        if (dir == null) dir = getFilesDir();
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "spike.txt");
    }

    /** Informe completo, para poder leerlo sin logcat. */
    private void write() {
        try {
            FileOutputStream fo = new FileOutputStream(file(), false);
            OutputStreamWriter w = new OutputStreamWriter(fo, "UTF-8");
            for (String l : report) { w.write(l); w.write("\n"); }
            w.close();
            fo.close();
        } catch (Throwable e) {
            Log.i(TAG, "no pude escribir el informe: " + e);
        }
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (panelA != null) panelA.release();
        if (panelB != null) panelB.release();
        super.onDestroy();
    }
}
