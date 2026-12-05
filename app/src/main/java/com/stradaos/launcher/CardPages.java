package com.stradaos.launcher;

import android.content.SharedPreferences;

import org.json.JSONArray;

/**
 * Páginas de la tarjeta del reproductor (fase 1 del plan de páginas).
 *
 * La página 1 es siempre el reproductor. Las páginas 2 a 4 son apps que el usuario asigna, una por una, y se
 * guardan como una sola lista en las preferencias ({@link #KEY}), la misma para todos los temas. Una página
 * vacía no desaparece si tiene una asignada detrás: en su lugar se muestra un recuadro con un «+» que abre el
 * selector de apps. Sin ninguna app asignada no hay carrusel y la tarjeta se queda como siempre.
 */
final class CardPages {

    static final String KEY = "player_pages";
    /** Páginas de app: 2, 3 y 4. */
    static final int SLOTS = 3;
    /** Páginas en total, contando el reproductor. */
    static final int MAX = SLOTS + 1;

    private CardPages() { }

    /** Las apps guardadas, siempre {@link #SLOTS} entradas; la cadena vacía es una página sin asignar. */
    static String[] apps(SharedPreferences p) {
        String[] out = new String[SLOTS];
        for (int i = 0; i < SLOTS; i++) out[i] = "";
        String raw = p.getString(KEY, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < SLOTS && i < a.length(); i++) {
                String v = a.optString(i, "");
                out[i] = v == null ? "" : v;
            }
        } catch (Throwable ignored) { }
        return out;
    }

    static void save(SharedPreferences p, String[] apps) {
        JSONArray a = new JSONArray();
        for (int i = 0; i < SLOTS; i++) {
            a.put(apps != null && i < apps.length && apps[i] != null ? apps[i] : "");
        }
        p.edit().putString(KEY, a.toString()).apply();
    }

    /** Asigna (o borra, con "") la app de una página. slot 0 es la página 2. */
    static void set(SharedPreferences p, int slot, String flat) {
        if (slot < 0 || slot >= SLOTS) return;
        String[] a = apps(p);
        a[slot] = flat == null ? "" : flat;
        save(p, a);
    }

    /** Cuántas páginas tiene la tarjeta: 1 sin apps, hasta 4. Una página vacía del medio cuenta si hay otra detrás. */
    static int count(SharedPreferences p) {
        String[] a = apps(p);
        int last = -1;
        for (int i = 0; i < SLOTS; i++) if (a[i].length() > 0) last = i;
        return last + 2;
    }

    static boolean any(SharedPreferences p) { return count(p) > 1; }

    /** El paquete de una entrada guardada ("paquete/actividad" o "paquete"). */
    static String pkg(String flat) {
        if (flat == null) return "";
        int i = flat.indexOf('/');
        return i > 0 ? flat.substring(0, i) : flat;
    }
}
