package com.stradaos.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

/**
 * Carrusel de la tarjeta del centro (2.35, idea de Andrés sobre el PR #64): el mapa y el video en la misma tarjeta.
 * Es sin fin: deslizar a cualquier lado pasa a la otra página. Unos puntitos abajo indican cuál se ve; se desvanecen
 * a los pocos segundos y vuelven al tocar la tarjeta.
 *
 * Solo una página está activa: la que no se ve queda invisible (el mapa deja de dibujar y de pedir teselas) y Main
 * pausa el video y suelta su reproductor ({@link Listener#onPage}). Mientras se arrastra se ven las dos.
 *
 * El mapa en «Explorar» pide que el carrusel no se lleve sus arrastres (requestDisallowInterceptTouchEvent): ahí
 * deslizar mueve el mapa, no cambia de página.
 */
public class CenterPager extends FrameLayout {

    interface Listener { void onPage(int page); }

    /**
     * Sport Cockpit (2.40): en la página 0, un deslizamiento puede quedarse adentro de la página (pasar de Cabina a
     * Mapa agrandando el mapa) en vez de cambiar de página. dir: +1 = deslizar a la izquierda (siguiente), -1 = a la
     * derecha. Con una sola página el carrusel también responde, solo para esto.
     */
    interface Gate { boolean handles(int dir); void go(int dir); }

    private static final long DOTS_MS = 3500, FADE_MS = 450;

    private final float s;
    private final int slop, minFling;
    private int page;
    private Listener listener;
    private float downX, downY, dx;
    private boolean dragging, settling;
    private VelocityTracker vt;
    private Gate gate;
    /** Deslizamiento que se queda en la página (lo maneja {@link Gate}). */
    private boolean gated;
    private int gateDir, lastDir;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG), chevPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    private long dotsUntil;
    /** Barra de deslizar (2.43): el único control de páginas de la tarjeta. */
    private boolean barMode;
    private int barColor = 0xFFFF4A3A;
    private boolean barHeld;
    private static final float BAR_BAND = 44, BAR_CY = 14;
    /** Los puntitos se quedan fijos mientras la tarjeta tenga páginas. */
    private boolean dotsAlways;
    /** Fase 1: solo se cambia de página desde el borde de la tarjeta, o tocando los puntitos. 0 = todo el ancho. */
    private float edgeOnly;

    public CenterPager(Context c, float scale) {
        super(c);
        s = scale;
        ViewConfiguration vc = ViewConfiguration.get(c);
        slop = vc.getScaledTouchSlop();
        minFling = vc.getScaledMinimumFlingVelocity() * 4;
        setWillNotDraw(false);
        dotsUntil = SystemClock.uptimeMillis() + DOTS_MS;
    }

    void setListener(Listener l) { listener = l; }

    void setGate(Gate g) { gate = g; }

    /** Sport Cockpit: los puntitos cuentan las vistas (Cabina, Mapa, Video) y no las páginas; y van más arriba. */
    private int vCount, vIndex;
    private float dotsUp = -1;
    void setVirtualDots(int count, int index) { vCount = count; vIndex = index; showDots(); }
    void setDotsBottom(float px) { dotsUp = px; invalidate(); }

    /** Modo barra: se pasa de página solo desde la barra de abajo (la tarjeta del reproductor). */
    void setBarMode(boolean on, int color) { barMode = on; barColor = color; invalidate(); }

    private boolean inBarBand(float y) { return barMode && y >= getHeight() - BAR_BAND * s; }

    /** Puntitos fijos mientras haya páginas (antes se desvanecían a los 3,5 s). */
    void setDotsAlways(boolean on) { dotsAlways = on; invalidate(); }


    /** Fase 1: las páginas solo se cambian desde una franja en cada borde (la app se queda con el resto). */
    void setEdgeOnly(float px) { edgeOnly = px; invalidate(); }

    /** Hacia dónde fue el último cambio de página: +1 siguiente, -1 anterior (0 sin animación). */
    int lastDir() { return lastDir; }

    int page() { return page; }

    /** Agrega una página del tamaño de la tarjeta. */
    void addPage(View v) {
        addView(v, new LayoutParams(-1, -1));
        v.setVisibility(getChildCount() - 1 == page ? VISIBLE : INVISIBLE);
    }

    /** Muestra una página sin animación (al armar la tarjeta o desde las pruebas). */
    void setPage(int p) {
        int n = getChildCount();
        if (n == 0) return;
        page = ((p % n) + n) % n;
        lastDir = 0;
        for (int i = 0; i < n; i++) {
            View v = getChildAt(i);
            v.animate().cancel();
            v.setTranslationX(0);
            v.setVisibility(i == page ? VISIBLE : INVISIBLE);
        }
        showDots();
        if (listener != null) listener.onPage(page);
    }

    /** Pasa a la página siguiente (+1) o a la anterior (-1) con la animación de siempre. */
    void flip(int dir) {
        if (getChildCount() < 2 || settling) return;
        dx = dir > 0 ? -1 : 1;
        layoutDrag();
        settle(true);
    }

    private void showDots() {
        dotsUntil = SystemClock.uptimeMillis() + DOTS_MS;
        invalidate();
    }

    private int other() {
        int n = getChildCount();
        return dx < 0 ? (page + 1) % n : (page - 1 + n) % n;
    }

    /** Durante el arrastre: la página actual sigue al dedo y la otra entra por el lado contrario. */
    private void layoutDrag() {
        int n = getChildCount(), w = getWidth();
        if (n < 2 || w <= 0) return;
        int o = other();
        for (int i = 0; i < n; i++) {
            View v = getChildAt(i);
            if (i == page) { v.setVisibility(VISIBLE); v.setTranslationX(dx); }
            else if (i == o) { v.setVisibility(VISIBLE); v.setTranslationX(dx + (dx < 0 ? w : -w)); }
            else v.setVisibility(INVISIBLE);
        }
    }

    /** Suelta el dedo: se queda en la página o termina de pasar a la otra. */
    private void settle(boolean go) {
        final int n = getChildCount(), w = getWidth();
        if (n < 2 || w <= 0) { dragging = false; return; }
        final int o = other();
        final View cur = getChildAt(page), nxt = getChildAt(o);
        settling = true;
        long dur = 240;
        if (go) {
            cur.animate().translationX(dx < 0 ? -w : w).setDuration(dur);
            nxt.animate().translationX(0).setDuration(dur).withEndAction(new Runnable() { public void run() {
                settling = false;
                cur.setVisibility(INVISIBLE);
                cur.setTranslationX(0);
                page = o;
                lastDir = dx < 0 ? 1 : -1;
                showDots();
                if (listener != null) listener.onPage(page);
            }});
        } else {
            cur.animate().translationX(0).setDuration(dur);
            nxt.animate().translationX(dx < 0 ? w : -w).setDuration(dur).withEndAction(new Runnable() { public void run() {
                settling = false;
                nxt.setVisibility(INVISIBLE);
                nxt.setTranslationX(0);
            }});
        }
        dragging = false;
    }

    private boolean active() { return getChildCount() >= 2 || (gate != null && getChildCount() == 1); }

    /** ¿El dedo empezó en la franja de los bordes? */
    private boolean inEdge(float x) {
        return edgeOnly > 0 && getWidth() > 0 && (x <= edgeOnly || x >= getWidth() - edgeOnly);
    }

    private float dotsY() { return getHeight() - (dotsUp >= 0 ? dotsUp : 8 * s); }

    /** ¿El dedo empezó en la franja de los puntitos? (tocar ahí salta a esa página) */
    private boolean inDotsBand(float y) {
        return edgeOnly > 0 && Math.abs(y - dotsY()) <= 22 * s;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (!active()) return false;
        if (barMode && e.getActionMasked() == MotionEvent.ACTION_MOVE) return dragging;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); dragging = false; gated = false;
                track(e, true);
                showDots();
                if (barMode) {
                    barHeld = inBarBand(downY);
                    if (barHeld) { invalidate(); return true; }
                    // además de la barra de abajo, el borde de la tarjeta también pasa de página: el dedo que
                    // entra desde el borde es un deslizamiento, no un toque para abrir la app
                    if (inEdge(downX)) return true;
                    return false;
                }
                if (inEdge(downX) || inDotsBand(downY)) return true;   // el carrusel se queda el gesto
                return settling;
            case MotionEvent.ACTION_MOVE:
                track(e, false);
                if (startDrag(e)) return true;
                break;
            default:
                break;
        }
        return false;
    }

    private boolean startDrag(MotionEvent e) {
        float ddx = e.getX() - downX, ddy = e.getY() - downY;
        if (settling || Math.abs(ddx) < slop || Math.abs(ddx) < Math.abs(ddy) * 1.3f) return false;
        if (edgeOnly > 0 && !inEdge(downX)) return false;   // fuera del borde, el gesto es de la app
        int dir = ddx < 0 ? 1 : -1;
        if (gate != null && page == 0 && (getChildCount() < 2 || gate.handles(dir))) {
            gated = true;
            gateDir = dir;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        dragging = true;
        downX += ddx > 0 ? slop : -slop;    // que no salte la distancia de arranque
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        return true;
    }

    private void track(MotionEvent e, boolean reset) {
        if (vt == null || reset) { if (vt != null) vt.recycle(); vt = VelocityTracker.obtain(); }
        vt.addMovement(e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!active()) return false;
        if (barMode) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY(); dragging = false; gated = false;
                    barHeld = inBarBand(downY);
                    track(e, true);
                    showDots();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    track(e, false);
                    if (!dragging && Math.abs(e.getX() - downX) > slop && Math.abs(e.getX() - downX) > Math.abs(e.getY() - downY))
                        dragging = true;
                    if (dragging) {
                        dx = e.getX() - downX;
                        if (dx == 0) dx = -0.01f;
                        layoutDrag();
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        float v = 0;
                        if (vt != null) { vt.addMovement(e); vt.computeCurrentVelocity(1000); v = vt.getXVelocity(); }
                        boolean go = e.getActionMasked() == MotionEvent.ACTION_UP
                                && (Math.abs(dx) > getWidth() * 0.22f || (Math.abs(v) > minFling && Math.signum(v) == Math.signum(dx)));
                        settle(go);
                    }
                    barHeld = false;
                    if (vt != null) { vt.recycle(); vt = null; }
                    invalidate();
                    return true;
            }
            return true;
        }
        if (gated) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP) {
                gated = false;
                if (Math.abs(e.getX() - downX) > 36 * s) gate.go(gateDir);
            } else if (a == MotionEvent.ACTION_CANCEL) gated = false;
            return true;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); dragging = false; gated = false;
                track(e, true);
                showDots();
                return true;
            case MotionEvent.ACTION_MOVE:
                track(e, false);
                if (!dragging && !startDrag(e)) return true;
                if (gated) return true;
                dx = e.getX() - downX;
                if (dx == 0) dx = -0.01f;
                layoutDrag();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging && e.getActionMasked() == MotionEvent.ACTION_UP && inEdge(downX) && !inDotsBand(downY)) {
                    // tocar el asa del borde: una página hacia ese lado
                    flip(downX <= edgeOnly ? -1 : 1);
                }
                if (!dragging && e.getActionMasked() == MotionEvent.ACTION_UP && inDotsBand(downY)) {
                    // tocar los puntitos salta a esa página
                    int n = getChildCount();
                    float gap = 12 * s;
                    float x0 = getWidth() / 2f - (n - 1) * gap / 2f;
                    int target = Math.round((e.getX() - x0) / gap);
                    if (target >= 0 && target < n && target != page) setPage(target);
                }
                if (dragging) {
                    float v = 0;
                    if (vt != null) { vt.addMovement(e); vt.computeCurrentVelocity(1000); v = vt.getXVelocity(); }
                    boolean go = e.getActionMasked() == MotionEvent.ACTION_UP
                            && (Math.abs(dx) > getWidth() * 0.22f || (Math.abs(v) > minFling && Math.signum(v) == Math.signum(dx)));
                    settle(go);
                }
                if (vt != null) { vt.recycle(); vt = null; }
                return true;
            default:
                return true;
        }
    }

    @Override protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        int n = vCount > 0 ? vCount : getChildCount(), cur = vCount > 0 ? vIndex : page;
        if (n < 2) return;
        long now = SystemClock.uptimeMillis();
        boolean more = false;
        float a = dotsAlways ? 1f : now < dotsUntil ? 1f : Math.max(0f, 1f - (now - dotsUntil) / (float) FADE_MS);
        if (!dotsAlways && a < 1f) more = true;
        if (a > 0) {
            float r = 3.2f * s, gap = 12 * s, y = getHeight() - (dotsUp >= 0 ? dotsUp : 8 * s);
            float x0 = getWidth() / 2f - (n - 1) * gap / 2f;
            // mientras se arrastra, el punto actual se corre hacia el siguiente: se ve a dónde va
            float slide = 0;
            if (barMode && dragging && dx != 0) slide = Math.max(-1f, Math.min(1f, dx / (getWidth() * 0.5f)));
            shade.setColor(0x000000);
            shade.setAlpha(Math.round(90 * a));
            dot.setColor(0xFFFFFF);
            for (int i = 0; i < n; i++) {
                float x = x0 + i * gap;
                if (slide != 0 && i == cur) x -= slide * gap;
                c.drawCircle(x, y, r + 1.4f * s, shade);
                dot.setAlpha(Math.round((i == cur ? 255 : 110) * a));
                c.drawCircle(x, y, r, dot);
            }
        }
        if (barMode) {
            float cy = getHeight() - BAR_CY * s;
            float bw = getWidth() * (barHeld ? 0.54f : 0.46f);
            float bh = (barHeld ? 11 : 7) * s;
            handlePaint.setColor(barHeld ? barColor : 0xFF7A8088);
            handlePaint.setAlpha(barHeld ? 255 : 190);
            barRect.set(getWidth() / 2f - bw / 2f, cy - bh / 2f, getWidth() / 2f + bw / 2f, cy + bh / 2f);
            c.drawRoundRect(barRect, bh / 2f, bh / 2f, handlePaint);
        }
        removeCallbacks(redraw);
        if (more) postDelayed(redraw, 40);
    }

    private final Runnable redraw = new Runnable() { public void run() { invalidate(); } };

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(redraw);
    }
}
