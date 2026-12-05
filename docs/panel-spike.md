# Prueba de fase 1 · páginas de la tarjeta del reproductor

Temporal. Sirve para una sola cosa: comprobar si una app en una página oculta sigue viva con su display
virtual encendido. Cuando la fase 2 empiece, se borran `PanelSpike.java` y su línea en el manifiesto.

No toca nada del inicio: la pantalla nueva solo se abre a mano, y sin el permiso explícito (`--ez go true`)
se cierra sola. Un usuario de Nightly no ve ninguna diferencia.

## Cómo se abre

```
adb shell am start -n com.stradaos.launcher.debug/com.stradaos.launcher.PanelSpike \
    --ez go true --es pkgA com.android.settings --es pkgB com.spotify.music
```

- En la versión normal el paquete es `com.stradaos.launcher` y en la de prueba `com.stradaos.launcher.debug`.
- `pkgA` es la página que se queda a la vista. `pkgB` es la que se oculta: pon ahí la app de música o de video
  que quieras probar. Sin extras usa Ajustes y Reloj.
- Con la versión platform y el puente ADB, ábrela igual; el rótulo de arriba dice en qué modo está el motor.

## Qué hace, en orden

| Momento | Qué pasa |
| --- | --- |
| 0 s | Se crean los dos paneles, cada uno con su display virtual y su app. Los dos se ven. |
| 7 s | Informe «las dos visibles». Acto seguido B pasa a GONE: el TextureView se destruye y el display queda **sin superficie**. |
| 25 s | Informe «B oculta con GONE»: lleva 18 s oculta, tiempo de sobra para lanzar dumpsys. Acto seguido B vuelve a verse. |
| 35 s | Informe «B de vuelta»: 10 s con la superficie reenganchada. Acto seguido B se **aparca**: sigue VISIBLE pero corrida fuera de la pantalla. |
| 45 s | Informe «B aparcada», con los cuadros recibidos. |
| 50 s | Informe final y archivo. |

Cada informe trae, por panel: modo del motor, número de display, tamaño y banderas, app, y cuadros recibidos.

## Qué mirar en pantalla

1. Los dos paneles arrancan y se ve la app dentro de cada uno.
2. Al pasar a GONE, el panel B desaparece y el A sigue igual.
3. Al volver, B muestra **la misma pantalla donde estaba** la app, no la pantalla de inicio de la app. Eso es
   lo que prueba que no se relanzó.

## Qué mirar por fuera, en cada paso

Con el teléfono conectado, en otra terminal, en los momentos 7 s, 20 s (B oculta), 35 s y 45 s:

```
adb shell dumpsys display | grep -E "Display [0-9]+|mDisplayState|state="
adb shell dumpsys activity activities | grep -E "Display #|Hist #|ResumedActivity|state="
adb shell dumpsys media_session | grep -E "state=|package="
adb shell dumpsys audio | grep -E "Audio Focus stack|player"
```

Lo que decide la fase 1:

- **Display vivo con la superficie quitada**: en el paso de GONE el display de B tiene que seguir en la lista
  y en estado ON (`mDisplayState=ON` o `state=ON`), no desaparecer ni pasar a OFF.
- **App viva con la página oculta**: la actividad de B en su display tiene que seguir en `RESUMED` (o al menos
  `state=RESUMED`), y su proceso no puede reiniciarse (mismo pid antes y después).
- **Audio**: si `pkgB` es una app de música, `media_session` tiene que seguir en `state=PLAYING` con la página
  oculta, y el foco de audio sigue siendo suyo.
- **Aparcada**: con B fuera de la pantalla los cuadros del panel B tienen que **seguir subiendo**. Si suben, el
  aparcado sirve como respaldo del GONE.
- **Reenganche**: al volver de GONE, el display de B es **el mismo número** y la app no se relanzó.

## El informe

```
adb pull /sdcard/Android/data/com.stradaos.launcher.debug/files/spike/spike.txt
```

Si el teléfono restringe esa carpeta, con `adb root` primero.

En la versión platform la carpeta es `com.stradaos.launcher`.

También queda todo en logcat con la etiqueta `PanelSpike`:

```
adb logcat -s PanelSpike
```

## Qué hacer con el resultado

- Si el display se apaga o la app se detiene con GONE: el plan tiene que aparcar siempre (superficie viva fuera
  de la pantalla) en vez de destruir el TextureView. Es el riesgo 1 del plan, y esta prueba es la que lo decide.
- Si la app se relanza al volver: el reenganche no sirve y cada vuelta cuesta un arranque; habría que mantener
  el TextureView siempre vivo y mover el panel, nunca ocultarlo con GONE.
- Si el modo platform no arranca pero el puente ADB sí: la versión normal con el puente es el camino, y la
  platform queda como extra para quien la tenga instalada como app de sistema.
