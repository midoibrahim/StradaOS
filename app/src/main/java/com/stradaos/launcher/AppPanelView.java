package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Motor de panel de aplicación incrustado («Panel Engine») inspirado en CarBox y adaptado a los temas de StradaOS.
 * Renderiza Google Maps, Waze, Spotify o cualquier app instalada dentro de la tarjeta del inicio sobre un
 * {@link TextureView} con esquinas redondeadas reales (sin huecos de SurfaceView), permitiendo superponer las tarjetas
 * flotantes de Carbono, el reproductor deslizable de Premium Cards y el carrusel de «Mapa y video».
 */
public class AppPanelView extends FrameLayout {

    public interface Host {
        void onPickPanelApp();
        void onPanelMenu();
        void onFlipToVideo();
        void onOpenFullscreen(ComponentName cn);
        String defaultPanelPkg();
    }

    /**
     * Escalera de banderas probada en Android 8–15:
     * incluye VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH (0x0040) y VIRTUAL_DISPLAY_FLAG_TRUSTED (0x0400) primero para que
     * InputDispatcher registre ViewportVirtual («touch VIRTUAL» en vez de «touch NONE»), seguido de los respaldos de CarBox.
     */
    private static final int[] DISPLAY_FLAGS = new int[]{
        0x0668, // TRUSTED | SYSTEM_DECOR | SUPPORTS_TOUCH | INSECURE_KEYGUARD | OWN_CONTENT_ONLY
        0x0468, // TRUSTED | SUPPORTS_TOUCH | INSECURE_KEYGUARD | OWN_CONTENT_ONLY
        0x0628, // TRUSTED | SYSTEM_DECOR | INSECURE_KEYGUARD | OWN_CONTENT_ONLY
        0x0428, // TRUSTED | INSECURE_KEYGUARD | OWN_CONTENT_ONLY
        0x004b, // PUBLIC | PRESENTATION | SUPPORTS_TOUCH | OWN_CONTENT_ONLY
        0x0049, // PUBLIC | SUPPORTS_TOUCH | OWN_CONTENT_ONLY
        0x000b, // PUBLIC | PRESENTATION | OWN_CONTENT_ONLY
        0x0009, // PUBLIC | OWN_CONTENT_ONLY
        0x0003, // PUBLIC | PRESENTATION
        0x0008  // OWN_CONTENT_ONLY
    };

    private static final String[] DISPLAY_NAMES = new String[]{
        "TaskView@StradaOS",
        "AppViewVirtualDisplay@StradaOS",
        "AppView"
    };

    private final float s;
    private final float cornerPx;
    private final SharedPreferences prefs;
    private final Host host;
    private final Handler h = new Handler(Looper.getMainLooper());

    private final FrameLayout viewport;
    private TextureView tex;
    private final LinearLayout loadingBox;
    private final TextView loadingTitle;
    private final TextView loadingSub;
    private final LinearLayout pill;
    private final GradientDrawable viewportBg = new GradientDrawable();
    private final GradientDrawable pillBg = new GradientDrawable();
    private final java.util.ArrayList<PanelGlyph> glyphs = new java.util.ArrayList<PanelGlyph>();
    private final boolean showVideoFlip;

    private Surface surface;
    // El display virtual y la app alojada viven en el proceso, no en la actividad: si Main se destruye y se vuelve a crear
    // (sin que muera el proceso), el panel nuevo toma el mismo display con su superficie nueva y Maps no se relanza.
    // Aquí solo hay números y el VirtualDisplay: ninguna vista ni superficie (esas se sueltan en detach()).
    private static VirtualDisplay virtualDisplay;
    private static int displayId = -1;
    private static int vdWidth;
    private static int vdHeight;
    private static int vdDpi;
    private float leftInsetPx, rightInsetPx;
    /** Mientras el reproductor se desliza, el display virtual no se redimensiona cuadro a cuadro: una sola vez al final. */
    private boolean deferResize;
    private final Runnable resizeRun = new Runnable() {
        public void run() {
            deferResize = false;
            resizeDisplayIfNeeded(tex.getWidth(), tex.getHeight());
        }
    };
    private boolean pageActive = true;
    private static boolean launched;
    private long lastLaunchAt;
    private int frames;
    private static int usedFlags;
    private ComponentName currentComp;
    private Intent pendingIntent;

    public AppPanelView(final Context c, float scale, float radiusPx, SharedPreferences p, final Host hs, boolean showVideoFlip_) {
        super(c);
        s = scale;
        cornerPx = radiusPx;
        prefs = p;
        host = hs;
        showVideoFlip = showVideoFlip_;

        viewport = new FrameLayout(c);
        viewportBg.setCornerRadius(cornerPx);
        viewport.setBackground(viewportBg);
        if (Build.VERSION.SDK_INT >= 21) {
            viewport.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    int w = view.getWidth(), hh = view.getHeight();
                    if (w > 0 && hh > 0) outline.setRoundRect(0, 0, w, hh, cornerPx);
                }
            });
            viewport.setClipToOutline(true);
        }
        addView(viewport, new LayoutParams(-1, -1));

        loadingBox = new LinearLayout(c);
        loadingBox.setOrientation(LinearLayout.VERTICAL);
        loadingBox.setGravity(Gravity.CENTER);
        loadingBox.setPadding(Math.round(24 * s), Math.round(24 * s), Math.round(24 * s), Math.round(24 * s));
        loadingTitle = makeLabel(c, 15, 0, true);
        loadingTitle.setGravity(Gravity.CENTER);
        loadingSub = makeLabel(c, 12, 0, false);
        loadingSub.setGravity(Gravity.CENTER);
        loadingSub.setPadding(0, Math.round(6 * s), 0, 0);
        loadingBox.addView(loadingTitle, new LinearLayout.LayoutParams(-1, -2));
        loadingBox.addView(loadingSub, new LinearLayout.LayoutParams(-1, -2));
        loadingBox.setOnClickListener(new OnClickListener() {
            public void onClick(View v) { reloadApp(false); }
        });

        tex = buildTexture(c);
        viewport.addView(tex, new LayoutParams(-1, -1));
        viewport.addView(loadingBox, new LayoutParams(-1, -1));

        // Píldora compacta arriba a la derecha: Atrás en la app, cambiar app, pantalla completa (y pasar a Video si aplica)
        pill = new LinearLayout(c);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pillBg.setCornerRadius(16 * s);
        pill.setBackground(pillBg);
        int padH = Math.round(4 * s), padV = Math.round(2 * s);
        pill.setPadding(padH, padV, padH, padV);

        int icColor = 0;   // el color real lo pone applyTheme()
        View backBtn = makePillIcon(c, PanelGlyph.BACK, icColor);
        backBtn.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                if (displayId > 0) PanelShellBridge.injectBack(getContext(), displayId);
            }
        });
        backBtn.setOnLongClickListener(new OnLongClickListener() {
            public boolean onLongClick(View v) { reloadApp(true); return true; }
        });
        pill.addView(backBtn, new LinearLayout.LayoutParams(Math.round(32 * s), Math.round(28 * s)));

        View appBtn = makePillIcon(c, PanelGlyph.APPS, icColor);
        appBtn.setOnClickListener(new OnClickListener() {
            public void onClick(View v) { if (host != null) host.onPickPanelApp(); }
        });
        appBtn.setOnLongClickListener(new OnLongClickListener() {
            public boolean onLongClick(View v) { if (host != null) host.onPanelMenu(); return true; }
        });
        pill.addView(appBtn, new LinearLayout.LayoutParams(Math.round(32 * s), Math.round(28 * s)));

        View fullBtn = makePillIcon(c, PanelGlyph.EXPAND, icColor);
        fullBtn.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                if (host != null && currentComp != null) host.onOpenFullscreen(currentComp);
            }
        });
        fullBtn.setOnLongClickListener(new OnLongClickListener() {
            public boolean onLongClick(View v) { if (host != null) host.onPanelMenu(); return true; }
        });
        pill.addView(fullBtn, new LinearLayout.LayoutParams(Math.round(32 * s), Math.round(28 * s)));

        if (showVideoFlip) {
            View vidBtn = makePillIcon(c, PanelGlyph.VIDEO, icColor);
            vidBtn.setOnClickListener(new OnClickListener() {
                public void onClick(View v) { if (host != null) host.onFlipToVideo(); }
            });
            pill.addView(vidBtn, new LinearLayout.LayoutParams(Math.round(32 * s), Math.round(28 * s)));
        }

        LayoutParams plp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        plp.topMargin = Math.round(10 * s);
        plp.rightMargin = Math.round(10 * s);
        addView(pill, plp);

        applyTheme();
        resolveTargetComponent();
        updateLoadingCopy(null);
    }

    /**
     * Pone (o vuelve a poner) los colores del tema actual. Se llama al crear la vista y cada vez que el inicio se
     * reconstruye y reutiliza este panel, para que el tema no quede fijo al momento de la creación.
     */
    public void applyTheme() {
        boolean light = Main.LIGHT;
        viewportBg.setColor(light ? 0xFFEDEFF2 : 0xFF111318);
        loadingTitle.setTextColor(light ? 0xFF1C1E23 : 0xFFEDEEF1);
        loadingSub.setTextColor(light ? 0xFF6B717D : 0xFF9AA1AE);
        pillBg.setColor(light ? 0xE6FFFFFF : 0xD916181D);
        pillBg.setStroke(Math.max(1, Math.round(s)), light ? 0x1A000000 : 0x24FFFFFF);
        int ic = light ? 0xFF1C1E23 : 0xFFEDEEF1;
        for (int i = 0; i < glyphs.size(); i++) glyphs.get(i).setColor(ic);
    }

    /** ¿Este panel sirve tal cual para una reconstrucción con esta escala y este botón de video? */
    public boolean matches(float scale, boolean flip) {
        return s == scale && showVideoFlip == flip;
    }

    private TextView makeLabel(Context c, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp * s);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private View makePillIcon(Context c, int kind, int color) {
        FrameLayout b = new FrameLayout(c);
        PanelGlyph g = new PanelGlyph(c, kind, color, 1.7f * s);
        LayoutParams glp = new LayoutParams(Math.round(16 * s), Math.round(16 * s), Gravity.CENTER);
        b.addView(g, glp);
        glyphs.add(g);
        return b;
    }

    private TextureView buildTexture(final Context c) {
        TextureView tv = new TextureView(c);
        tv.setOpaque(false);
        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
                onSurfaceReady(st, width, height);
            }
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
                if (deferResize) return;   // lo recoge resizeRun cuando termina el movimiento
                resizeDisplayIfNeeded(width, height);
            }
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                releaseSurfaceOnly();
                return true;
            }
            public void onSurfaceTextureUpdated(SurfaceTexture st) {
                frames++;
                if (frames == 1 && loadingBox.getVisibility() == VISIBLE) {
                    loadingBox.animate().alpha(0f).setDuration(160).withEndAction(new Runnable() {
                        public void run() { loadingBox.setVisibility(GONE); }
                    });
                }
            }
        });
        tv.setOnTouchListener(new OnTouchListener() {
            public boolean onTouch(View v, MotionEvent event) {
                int act = event.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN && getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (displayId <= 0 || vdWidth <= 0 || vdHeight <= 0) return true;
                float vw = Math.max(1f, v.getWidth());
                float vh = Math.max(1f, v.getHeight());
                boolean ok = PanelShellBridge.injectMotion(c, event, displayId, vdWidth / vw, vdHeight / vh);
                // un fallo suelto (el motor se reconectaba) se reintenta una vez antes de dar la app por muerta
                if (!ok) ok = PanelShellBridge.injectMotion(c, event, displayId, vdWidth / vw, vdHeight / vh);
                if (!ok && act == MotionEvent.ACTION_DOWN && !PanelShellBridge.reconnectingRecently()
                        && android.os.SystemClock.uptimeMillis() - lastLaunchAt > 3000) {
                    // Si la app alojada murió o salió con «Atrás», el primer toque la relanza automáticamente
                    launched = false;
                    maybeLaunchApp(false);
                }
                return true;
            }
        });
        return tv;
    }

    private ComponentName resolveTargetComponent() {
        PackageManager pm = getContext().getPackageManager();
        String saved = prefs.getString("panel_app", null);
        if (saved != null && saved.length() > 0) {
            ComponentName cn = ComponentName.unflattenFromString(saved);
            if (cn != null) {
                try {
                    pm.getActivityInfo(cn, 0);
                    currentComp = cn;
                    return cn;
                } catch (Throwable ignored) { }
            }
            Intent li = pm.getLaunchIntentForPackage(saved);
            if (li != null && li.getComponent() != null) {
                currentComp = li.getComponent();
                return currentComp;
            }
        }
        String defPkg = host != null ? host.defaultPanelPkg() : "com.google.android.apps.maps";
        if (defPkg != null) {
            Intent li = pm.getLaunchIntentForPackage(defPkg);
            if (li != null && li.getComponent() != null) {
                currentComp = li.getComponent();
                return currentComp;
            }
        }
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        java.util.List<ResolveInfo> all = pm.queryIntentActivities(main, 0);
        if (all != null) {
            for (int i = 0; i < all.size(); i++) {
                ResolveInfo r = all.get(i);
                if (r.activityInfo != null && !getContext().getPackageName().equals(r.activityInfo.packageName)) {
                    currentComp = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
                    return currentComp;
                }
            }
        }
        currentComp = null;
        return null;
    }

    private String currentAppTitle() {
        if (currentComp == null) return I18n.t("Sin app disponible");
        try {
            PackageManager pm = getContext().getPackageManager();
            CharSequence l = pm.getApplicationLabel(pm.getApplicationInfo(currentComp.getPackageName(), 0));
            if (!TextUtils.isEmpty(l)) return l.toString();
        } catch (Throwable ignored) { }
        return currentComp.getPackageName();
    }

    private void updateLoadingCopy(String extraSub) {
        if (currentComp == null) {
            loadingTitle.setText(I18n.t("Elige una app para la tarjeta"));
            loadingSub.setText(I18n.t("Toca el botón de apps arriba a la derecha"));
            return;
        }
        loadingTitle.setText(I18n.t("Abriendo {}…").replace("{}", currentAppTitle()));
        loadingSub.setText(extraSub != null ? extraSub : I18n.t("Toca para volver a lanzar si tarda"));
    }

    private int computePanelDpi() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int mode = prefs.getInt("panel_dpi_scale", 0); // 0 = Compacto (75%), 1 = Normal (100%), 2 = Grande (125%)
        float k = mode <= 0 ? 0.75f : mode == 1 ? 1.0f : 1.22f;
        return Math.max(120, Math.min(480, Math.round(dm.densityDpi * k)));
    }

    private void onSurfaceReady(SurfaceTexture st, int width, int height) {
        if (Build.VERSION.SDK_INT < 26 || width <= 0 || height <= 0) return;
        releaseSurfaceOnly();
        surface = new Surface(st);
        int newW = Math.max(160, width);
        int newH = Math.max(120, height);
        int newDpi = computePanelDpi();

        if (virtualDisplay != null && displayId > 0) {
            // El display sobrevive a las reconstrucciones del inicio: solo se le da la superficie nueva
            // y se redimensiona una vez, y únicamente si el tamaño o el dpi cambiaron de verdad
            try {
                if (Math.abs(newW - vdWidth) >= 4 || Math.abs(newH - vdHeight) >= 4 || newDpi != vdDpi) {
                    vdWidth = newW; vdHeight = newH; vdDpi = newDpi;
                    virtualDisplay.resize(vdWidth, vdHeight, vdDpi);
                }
                virtualDisplay.setSurface(surface);
                if (launched && frames == 0) loadingBox.setVisibility(GONE);   // la app ya estaba abierta en ese display
                maybeLaunchApp(false);
                return;
            } catch (Throwable e) {
                releaseVirtualDisplay();
            }
        }
        vdWidth = newW; vdHeight = newH; vdDpi = newDpi;

        DisplayManager dm = (DisplayManager) getContext().getSystemService(Context.DISPLAY_SERVICE);
        if (dm == null) return;

        for (int ni = 0; ni < DISPLAY_NAMES.length && virtualDisplay == null; ni++) {
            for (int fi = 0; fi < DISPLAY_FLAGS.length; fi++) {
                int fl = DISPLAY_FLAGS[fi];
                try {
                    VirtualDisplay vd = dm.createVirtualDisplay(DISPLAY_NAMES[ni], vdWidth, vdHeight, vdDpi, surface, fl);
                    if (vd != null && vd.getDisplay() != null) {
                        virtualDisplay = vd;
                        displayId = vd.getDisplay().getDisplayId();
                        usedFlags = fl;
                        break;
                    }
                } catch (Throwable ignored) { }
            }
        }

        if (virtualDisplay == null || displayId <= 0) {
            loadingBox.setVisibility(VISIBLE);
            loadingBox.setAlpha(1f);
            loadingTitle.setText(I18n.t("No se pudo crear la pantalla virtual"));
            loadingSub.setText(I18n.t("Revisa el estado del motor en Ajustes → Mapa y clima"));
            return;
        }

        maybeLaunchApp(false);
    }

    private void resizeDisplayIfNeeded(int width, int height) {
        if (Build.VERSION.SDK_INT < 26 || virtualDisplay == null || width <= 0 || height <= 0) return;
        int w = Math.max(160, width);
        int hh = Math.max(120, height);
        int dpi = computePanelDpi();
        if (Math.abs(w - vdWidth) < 4 && Math.abs(hh - vdHeight) < 4 && dpi == vdDpi) return;
        vdWidth = w;
        vdHeight = hh;
        vdDpi = dpi;
        try {
            virtualDisplay.resize(vdWidth, vdHeight, vdDpi);
        } catch (Throwable ignored) { }
    }

    private void maybeLaunchApp(final boolean clearTask) {
        if (!pageActive || displayId <= 0) return;
        resolveTargetComponent();
        if (currentComp == null && pendingIntent == null) return;
        if (launched && !clearTask && pendingIntent == null) return;
        launched = true;
        lastLaunchAt = android.os.SystemClock.uptimeMillis();
        final int targetId = displayId;
        h.removeCallbacks(launchRun);
        launchClear = clearTask;
        h.postDelayed(launchRun, 140);
    }

    private boolean launchClear;
    private final Runnable launchRun = new Runnable() {
        public void run() {
            if (displayId <= 0) return;
            if (pendingIntent != null) {
                Intent it = pendingIntent;
                pendingIntent = null;
                PanelShellBridge.launchIntentOnDisplay(getContext(), it, displayId);
                return;
            }
            if (currentComp != null) {
                boolean ok = PanelShellBridge.launchComponentOnDisplay(getContext(), currentComp, displayId, launchClear);
                if (!ok) {
                    launched = false;   // no abrió (motor caído): se reintenta al volver a tener superficie o al tocar
                    loadingBox.setVisibility(VISIBLE);
                    loadingBox.setAlpha(1f);
                    updateLoadingCopy(I18n.t("No se pudo abrir en la tarjeta (revisa permisos del panel)"));
                }
            }
        }
    };

    public void reloadApp(boolean clearTask) {
        frames = 0;
        launched = false;
        resolveTargetComponent();
        loadingBox.animate().cancel();
        loadingBox.setAlpha(1f);
        loadingBox.setVisibility(VISIBLE);
        updateLoadingCopy(null);
        resizeDisplayIfNeeded(tex.getWidth(), tex.getHeight());
        maybeLaunchApp(clearTask);
    }

    public boolean launchNavigationIntent(Intent navIntent) {
        if (navIntent == null) return false;
        if (displayId > 0) {
            return PanelShellBridge.launchIntentOnDisplay(getContext(), navIntent, displayId);
        }
        pendingIntent = navIntent;
        return true;
    }

    public ComponentName currentComponent() {
        return currentComp;
    }

    public String currentPackage() {
        return currentComp != null ? currentComp.getPackageName() : null;
    }

    /**
     * Premium Cards: desplaza el área visible cuando el reproductor izquierdo entra o sale. Durante el movimiento
     * (finished = false) no se toca el margen ni se redimensiona el display virtual; al terminar se aplica el margen
     * y, 120 ms después del último cambio, se hace un único resize.
     */
    public void setLeftInset(float px, boolean finished) {
        setInsets(px, rightInsetPx, finished);
    }

    /** Margen a cada lado (columnas laterales que tapan el mapa). Igual que antes: un solo resize 120 ms después del último cambio. */
    public void setInsets(float left, float right, boolean finished) {
        deferResize = true;
        h.removeCallbacks(resizeRun);
        h.postDelayed(resizeRun, 120);
        if (!finished) return;
        int wl = Math.max(0, Math.round(left)), wr = Math.max(0, Math.round(right));
        if (getWidth() > 0) {
            int room = Math.max(0, getWidth() - Math.round(140 * s));
            if (wl + wr > room) {
                float k = room / (float) (wl + wr);
                wl = Math.round(wl * k); wr = Math.round(wr * k);
            }
        }
        leftInsetPx = wl;
        rightInsetPx = wr;
        LayoutParams lp = (LayoutParams) viewport.getLayoutParams();
        if (lp != null && (lp.leftMargin != wl || lp.rightMargin != wr)) {
            lp.leftMargin = wl;
            lp.rightMargin = wr;
            viewport.setLayoutParams(lp);
        }
    }

    public void setPageActive(boolean active) {
        if (pageActive == active) return;
        pageActive = active;
        if (active) maybeLaunchApp(false);
    }

    public void onHostResume() {
        if (pageActive && displayId > 0 && !launched) maybeLaunchApp(false);
    }

    public void onHostPause() {
        h.removeCallbacks(launchRun);
    }

    public String diag() {
        return "Modo del motor: " + PanelShellBridge.statusSummary(getContext())
            + "\nDisplay virtual: " + (displayId > 0 ? ("#" + displayId + " (" + vdWidth + "×" + vdHeight + " @ " + vdDpi + " dpi, flags=0x" + Integer.toHexString(usedFlags) + ")") : "inactivo")
            + "\nApp en tarjeta: " + (currentComp != null ? currentComp.flattenToShortString() : "ninguna")
            + "\nCuadros recibidos: " + frames
            + (PanelShellBridge.lastError().length() > 0 ? "\nÚltimo aviso: " + PanelShellBridge.lastError() : "");
    }

    private void releaseSurfaceOnly() {
        if (virtualDisplay != null) {
            try { virtualDisplay.setSurface(null); } catch (Throwable ignored) { }
        }
        if (surface != null) {
            try { surface.release(); } catch (Throwable ignored) { }
            surface = null;
        }
    }

    private void releaseVirtualDisplay() {
        if (displayId > 0) PanelShellBridge.clearDisplayCache(displayId);
        if (virtualDisplay != null) {
            try { virtualDisplay.release(); } catch (Throwable ignored) { }
            virtualDisplay = null;
        }
        displayId = -1;
        launched = false;
    }

    /** Deja el margen izquierdo en cero (al reutilizar el panel en otra tarjeta: el tema nuevo vuelve a fijar el suyo). */
    public void resetLeftInset() {
        h.removeCallbacks(resizeRun);
        deferResize = false;
        leftInsetPx = 0;
        rightInsetPx = 0;
        LayoutParams lp = (LayoutParams) viewport.getLayoutParams();
        if (lp != null && (lp.leftMargin != 0 || lp.rightMargin != 0)) {
            lp.leftMargin = 0;
            lp.rightMargin = 0;
            viewport.setLayoutParams(lp);
        }
    }

    public void release() {
        h.removeCallbacks(launchRun);
        h.removeCallbacks(resizeRun);
        releaseSurfaceOnly();
        releaseVirtualDisplay();
    }

    /**
     * La actividad se destruye pero el proceso sigue: se suelta la superficie y los callbacks, y el display virtual con
     * la app alojada queda vivo para el panel de la actividad nueva. release() lo cierra de verdad.
     */
    public void detach() {
        h.removeCallbacks(launchRun);
        h.removeCallbacks(resizeRun);
        releaseSurfaceOnly();
    }

    /** Cierra un display que quedó vivo de una actividad anterior (el modo del mapa ya no es el integrado). */
    public static void releaseOrphan() {
        if (displayId > 0) PanelShellBridge.clearDisplayCache(displayId);
        if (virtualDisplay != null) {
            try { virtualDisplay.release(); } catch (Throwable ignored) { }
            virtualDisplay = null;
        }
        displayId = -1;
        launched = false;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        h.removeCallbacks(launchRun);
    }

    /** Iconos vectoriales limpios para la píldora de control (compatibles desde Android 4.1 sin fuentes externas). */
    private static final class PanelGlyph extends View {
        static final int BACK = 1, APPS = 2, EXPAND = 3, VIDEO = 4;
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        PanelGlyph(Context c, int kind, int color, float strokePx) {
            super(c);
            this.kind = kind;
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1.5f, strokePx));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        void setColor(int color) {
            p.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), hh = getHeight();
            if (w <= 0 || hh <= 0) return;
            path.reset();
            if (kind == BACK) {
                path.moveTo(w * 0.66f, hh * 0.20f);
                path.lineTo(w * 0.30f, hh * 0.50f);
                path.lineTo(w * 0.66f, hh * 0.80f);
                c.drawPath(path, p);
            } else if (kind == APPS) {
                p.setStyle(Paint.Style.FILL);
                float r = Math.min(w, hh) * 0.11f;
                for (int row = 0; row < 2; row++) {
                    for (int col = 0; col < 2; col++) {
                        float cx = w * (0.32f + col * 0.36f);
                        float cy = hh * (0.32f + row * 0.36f);
                        c.drawCircle(cx, cy, r, p);
                    }
                }
                p.setStyle(Paint.Style.STROKE);
            } else if (kind == EXPAND) {
                float m = w * 0.18f, l = w * 0.24f;
                path.moveTo(m, m + l); path.lineTo(m, m); path.lineTo(m + l, m);
                path.moveTo(w - m - l, m); path.lineTo(w - m, m); path.lineTo(w - m, m + l);
                path.moveTo(m, hh - m - l); path.lineTo(m, hh - m); path.lineTo(m + l, hh - m);
                path.moveTo(w - m - l, hh - m); path.lineTo(w - m, hh - m); path.lineTo(w - m, hh - m - l);
                c.drawPath(path, p);
            } else if (kind == VIDEO) {
                p.setStyle(Paint.Style.FILL);
                path.moveTo(w * 0.30f, hh * 0.22f);
                path.lineTo(w * 0.78f, hh * 0.50f);
                path.lineTo(w * 0.30f, hh * 0.78f);
                path.close();
                c.drawPath(path, p);
                p.setStyle(Paint.Style.STROKE);
            }
        }
    }
}
