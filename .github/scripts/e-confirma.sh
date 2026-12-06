#!/bin/bash
# Confirmación de E: el botón Phone de la barra abre el panel del celular, y el About en inglés.
PKG=com.stradaos.launcher.debug
ACT=$PKG/com.stradaos.launcher.Main
OUT=capturas; mkdir -p $OUT
adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 10
adb shell wm size 2048x1200; adb shell wm density 320; sleep 5
adb uninstall $PKG >/dev/null 2>&1
adb install -g app-prueba.apk | tail -1
shot() { adb shell screencap -p /data/local/tmp/s.png && adb pull /data/local/tmp/s.png "$OUT/$1.png" >/dev/null; echo "captura $1"; }
go() { adb shell am start -n $ACT --es prueba "$1" >/dev/null; sleep "${2:-5}"; }
adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 18
go idioma:en 8; go tema:oscuro 5; go diseno:base 5; go pista-demo:Night_Drive 4
go paginas-apps:com.android.settings,com.android.documentsui,com.android.deskclock 8
shot 1-inicio
adb shell input tap 1615 1010; sleep 4; shot 2-boton-phone
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/ui-panel.xml" >/dev/null 2>&1
go celular-cerrar 3
for p in 8 9 10 11; do go "ajustes:$p" 5; shot "3-ajustes-$p"; done
adb shell am start -n $ACT --es prueba idioma:en >/dev/null; sleep 3
ls -l $OUT
