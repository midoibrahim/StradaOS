package com.stradaos.launcher;

import android.content.SharedPreferences;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Columna lateral que se esconde, se deja en mini o se abre (2.42). Es la misma mecánica que nació en Premium Cards:
 * la franja de agarre, el reparto al soltar, la animación, el estado guardado y un solo cambio de tamaño del panel
 * al final. No dibuja nada: quien la usa (Host) mueve sus vistas y aplica el inset al mapa y al panel.
 * side = +1 columna a la izquierda del mapa (el inset crece al arrastrar hacia la derecha), -1 a la derecha.
 * Los insets van en unidades del lienzo; s convierte a píxeles.
 */
final class SideRail {
    static final int HIDDEN = 0, MINI = 1, OPEN = 2;
    static final float STRIP_W = 28, SLOP = 8;

    interface Host {
        /** Aplica el inset (unidades del lienzo) al mapa, al panel y a lo que se corre con él. fin = fin del movimiento. */
        void inset(float v, boolean fin);
        /** A mitad de arrastre: mueve la columna y deja ver mini o abierta (el inset ya lo aplica el host con inset(v, false)). */
        void drag(float v);
        /** Se eligió un estado: lo que no es el inset (versión mini, pestaña, de dónde parte la columna). */
        void changed(int st, boolean animate);
        /** Cuadro de la animación, f de 0 a 1. */
        void frame(float f);
        /** La animación terminó (o no hubo): deja la columna en su sitio final. */
        void settled(int st);
    }

    private final SharedPreferences prefs;
    private final String key, legacyOpenKey;
    private final float s;
    private final int side;
    private final Host host;
    private float openInset, miniInset, now;
    private int state = OPEN;
    private android.animation.ValueAnimator anim;

    SideRail(SharedPreferences p, String key, String legacyOpenKey, float scale, int side, Host h) {
        prefs = p; this.key = key; this.legacyOpenKey = legacyOpenKey; s = scale; this.side = side; host = h;
    }

    /** open: inset con la columna abierta; mini: inset de la versión mini (0 = sin mini). */
    void setInsets(float open, float mini) { openInset = open; miniInset = mini; }
    float openInset() { return openInset; }
    float miniInset() { return miniInset; }
    int state() { return state; }
    float now() { return now; }

    float insetFor(int st) { return st == OPEN ? openInset : st == MINI ? miniInset : 0f; }

    /** Estado guardado; si aún no hay (versiones anteriores) se lee el booleano viejo. Sin mini, mini cuenta como abierto. */
    int saved() {
        int st = prefs.contains(key)
            ? Math.max(HIDDEN, Math.min(OPEN, prefs.getInt(key, OPEN)))
            : (legacyOpenKey == null || prefs.getBoolean(legacyOpenKey, true) ? OPEN : HIDDEN);
        return st == MINI && miniInset <= 0 ? OPEN : st;
    }

    /** Pone el estado de entrada, sin animar ni guardar. No toca nada: quien arma la pantalla aplica now() cuando ya tiene las vistas. */
    void place(int st) {
        cancel();
        state = st == MINI && miniInset <= 0 ? OPEN : st;
        now = insetFor(state);
    }

    void cancel() {
        if (anim != null) { anim.cancel(); anim = null; }
    }

    /** El usuario lo pidió (deslizar, flechita, pestaña, franja): se recuerda para la próxima vez. */
    void user(int st) {
        prefs.edit().putInt(key, st).apply();
        set(st, true);
    }

    /** Cambia de estado con animación opcional. No guarda. */
    void set(int st, boolean animate) {
        if (st == MINI && miniInset <= 0) st = OPEN;
        state = st;
        final float to = insetFor(st), from = now;
        cancel();
        host.changed(st, animate);
        if (!animate) {
            now = to;
            host.settled(st);
            host.inset(to, true);
            return;
        }
        final int fst = st;
        final android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(animMs);
        a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        a.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(android.animation.ValueAnimator va) {
                float f = (Float) va.getAnimatedValue();
                now = from + (to - from) * f;
                host.frame(f);
                host.inset(now, false);
            }
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator an) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator an) {
                if (cancelled) return;
                now = to;
                host.settled(fst);
                host.inset(to, true);
                if (anim == a) anim = null;
            }
        });
        anim = a;
        a.start();
    }

    /** Duración de la animación (Main la ajusta con dur(), más larga en pantallas lentas). */
    long animMs = 280;

    /** Franja de agarre: arrastrar mueve la columna; soltar la deja en el estado más cercano; tocar alterna abierto y mini. */
    void bindStrip(final View strip) {
        strip.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, inset0;
            boolean dragging;
            VelocityTracker vt;
            public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                    downRawX = e.getRawX();
                    inset0 = now;
                    dragging = false;
                    if (vt != null) vt.recycle();
                    vt = VelocityTracker.obtain();
                    trackRaw(vt, e);
                    return true;
                }
                if (vt == null) return false;
                trackRaw(vt, e);
                if (a == MotionEvent.ACTION_MOVE) {
                    float dx = side * (e.getRawX() - downRawX);
                    if (!dragging && Math.abs(dx) > SLOP * s) {
                        dragging = true;
                        cancel();
                    }
                    if (dragging) {
                        now = Math.max(0f, Math.min(openInset, inset0 + dx / s));
                        host.drag(now);
                    }
                    return true;
                }
                if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    int target;
                    if (!dragging) {
                        // un toque sin arrastre alterna abierto y mini (sin mini: abierto y escondido); un cancel lo deja como estaba
                        if (a == MotionEvent.ACTION_CANCEL) target = state;
                        else if (state == OPEN) target = miniInset > 0 ? MINI : HIDDEN;
                        else target = OPEN;
                    } else {
                        vt.computeCurrentVelocity(1000);
                        // solo un lanzamiento claro (> 600 unidades/s) mueve el punto de suelta, y como mucho medio recorrido;
                        // si no, manda dónde quedó la franja (y un cancel nunca lanza)
                        float vx = a == MotionEvent.ACTION_CANCEL ? 0f : side * vt.getXVelocity() / s;
                        float proj = now;
                        if (Math.abs(vx) > 600f) proj += Math.max(-openInset / 2, Math.min(openInset / 2, vx * 0.12f));
                        target = HIDDEN;
                        float best = Math.abs(proj);
                        for (int st = MINI; st <= OPEN; st++) {
                            if (st == MINI && miniInset <= 0) continue;
                            float d = Math.abs(insetFor(st) - proj);
                            if (d < best) { best = d; target = st; }
                        }
                    }
                    vt.recycle();
                    vt = null;
                    dragging = false;
                    user(target);
                    return true;
                }
                return true;
            }
        });
    }

    /** La franja se mueve con el dedo: las coordenadas locales casi no cambian; la velocidad se mide en coordenadas de pantalla. */
    private static void trackRaw(VelocityTracker vt, MotionEvent e) {
        MotionEvent c = MotionEvent.obtain(e);
        c.setLocation(e.getRawX(), e.getRawY());
        vt.addMovement(c);
        c.recycle();
    }
}
