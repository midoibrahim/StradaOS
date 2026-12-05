# Páginas de la tarjeta del reproductor (fase 1)

La tarjeta alta del reproductor pasa a tener páginas: la 1 es el reproductor de siempre y las 2, 3 y 4 son apps
que se abren la primera vez que se ven y siguen vivas detrás al pasar de página.

Se enciende sola: **sin ninguna app asignada la tarjeta se queda exactamente como está hoy**, sin puntos y sin
carrusel. La lista es una sola para todos los temas (`player_pages` en las preferencias) y entra en la copia de
seguridad como cualquier otro ajuste.

## Dónde está

| Tema | Páginas |
| --- | --- |
| Clásico (sin tema elegido) | Sí, en la tarjeta alta |
| Premium Cards | Sí |
| Cobalto | Sí en vertical. En horizontal la tarjeta es un paralelogramo y una página rectangular se saldría de la forma, así que ahí se queda el reproductor de siempre |
| Aurora, Faro, Carbono, Sport Cockpit | No: dibujan la tarjeta corta o ancha, donde una app no cabe |

En el clásico, si la pantalla deja la tarjeta corta (franja ancha), tampoco hay páginas: el carrusel solo aparece
con la tarjeta alta.

## Asignar una app a una página

Ajustes → Inicio → **Páginas de la tarjeta**. Sale la lista: la página 1 es el reproductor (fija) y las páginas 2 a
4 se eligen una por una con el selector de apps de siempre. En el selector, la primera opción es «✕ Quitar app».

Una página vacía que tiene otra asignada detrás no desaparece: en la tarjeta se ve un recuadro con un «+» que abre
el mismo selector. Tocar una página con app y mantener presionado abre su menú (cambiar, recargar, quitar).

## Moverse entre páginas

- **Desde el borde**: arrastrar desde los 28 dp pegados al borde izquierdo o derecho de la tarjeta.
- **Desde los puntitos**: tocarlos salta a esa página. Los puntitos están encima de los botones y se desvanecen a
  los pocos segundos; vuelven a aparecer al tocar la tarjeta.
- **En el resto de la tarjeta** el gesto es de la app: así una app con sus propios deslizamientos sigue igual, y en
  la página 1 el deslizamiento horizontal sigue cambiando de canción.

## Teclas

Con una página de app a la vista, las teclas del volante y del D-pad van a esa app. **Atrás** vuelve a la página
del reproductor; en la página 1, Atrás hace lo de siempre.

## Qué mirar

- Al abrir la app por primera vez (primer arranque o tras un reinicio del inicio) solo debe haber un proceso: el
  del reproductor. Comprueba con `adb shell ps -A | grep <paquete>`.
- Pasa a una página: la app arranca. Vuelve al reproductor y comprueba con `adb shell dumpsys media_session` que
  sigue en `state=PLAYING` si es una app de música.
- Cambia de tema y vuelve: las apps se reinician en su siguiente visita (no hay pool de displays en esta fase).
- Mira `adb logcat -s CardPages`: si al volver a una página su display ya no estaba, la app se relanza y queda
  anotado ahí.
