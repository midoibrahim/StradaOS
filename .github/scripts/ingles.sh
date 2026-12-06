#!/bin/bash
# Inglés (dic. 2026): capturas de las pantallas principales con el idioma en inglés y la lista de los textos que
# quedaron sin traducir. La lista sale del logcat StradaI18n, que solo escribe en StradaOS Prueba.
PKG=com.stradaos.launcher.debug
ACT=$PKG/com.stradaos.launcher.Main
OUT=capturas; mkdir -p $OUT
adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 10
adb shell input keyevent 82 || true
adb shell wm size 2048x1200; adb shell wm density 320; sleep 5
adb install -r -g app-prueba.apk | tail -1
adb shell pm grant $PKG android.permission.ACCESS_FINE_LOCATION >/dev/null 2>&1 || true
shot() { adb shell screencap -p /data/local/tmp/s.png && adb pull /data/local/tmp/s.png "$OUT/$1.png" >/dev/null; echo "captura $1"; }
go() { adb shell am start -n $ACT --es prueba "$1" >/dev/null; sleep "${2:-5}"; }
adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 15
go idioma:en 8; go unidad:auto 4; go tema:oscuro 6; go diseno:base 6
go pista-demo:Night_Drive 4
go paginas-apps:com.android.settings,com.android.documentsui 6
adb logcat -c
adb shell am start -n $ACT >/dev/null; sleep 10
shot en-1-inicio
go tarjeta-pagina:1 1; shot en-2a-tarjeta-pagina2-1s; sleep 5; shot en-2b-tarjeta-pagina2
go tarjeta-pagina:1 1; shot en-3a-tarjeta-pagina3-1s; sleep 5; shot en-3b-tarjeta-pagina3
# de borde a borde con el dedo (franja de borde de la tarjeta), por si el gancho no llega al paginador
adb shell input swipe 1860 700 1500 700 300; sleep 3; shot en-2c-tarjeta-arrastre
adb logcat -d -s StradaPager:W | sed "s/^.*StradaPager: //" > $OUT/pager.txt; cat $OUT/pager.txt
# La tarjeta solo lleva páginas si es alta (440 px de diseño): con el diseño lateral la tarjeta crece
go diseno:lateral 8; go tarjeta-pagina:1 1; shot en-8a-lateral-pagina2-asas; sleep 5; shot en-8b-lateral-pagina2
go tarjeta-pagina:1 1; shot en-9a-lateral-pagina3-asas; sleep 5; shot en-9b-lateral-pagina3
adb logcat -d -s StradaPager:W | sed "s/^.*StradaPager: //" >> $OUT/pager.txt; cat $OUT/pager.txt
go diseno:base 6
go tarjeta-pagina:0 4
go paginas-lista 6; shot en-4-paginas-lista
adb shell input keyevent 4; sleep 2
go paginas-selector:0 7; shot en-5-selector-app
adb shell input keyevent 4; sleep 2
go cajon 6; shot en-6-cajon
adb shell input keyevent 4; sleep 2
for C in 1 3 4 5 8 9 10; do go ajustes:$C 6; shot en-7-ajustes-$C; adb shell input keyevent 4; sleep 2; done
# Barra de páginas en las tres tarjetas (clásico, Premium Cards y Cobalto)
go tema-premium: 6; go diseno:lateral 6; go tarjeta-pagina:0 4; shot bar-1-clasico
go tarjeta-pagina:1 1; shot bar-2-clasico-app
go diseno:base 6; go tema-premium:cards 8; go tarjeta-pagina:0 4; shot bar-3-premium
go tarjeta-pagina:1 1; shot bar-4-premium-app
# en vertical, como la unidad del usuario: Cobalto y Premium Cards
adb shell wm size 964x1460; adb shell wm density 320; sleep 10
go tema-premium:cobalto 8; go tarjeta-pagina:0 4; shot bar-5-cobalto-vertical
go tarjeta-pagina:1 1; shot bar-6-cobalto-vertical-app
go tema-premium:cards 8; go tarjeta-pagina:0 4; shot bar-7-premium-vertical
go tema-premium: 6; go diseno:base 6
adb logcat -d -s StradaI18n:W | sed 's/^.*StradaI18n: //' | sort -u > $OUT/misses-en.txt
echo "textos sin traducir: $(wc -l < $OUT/misses-en.txt)"
cat $OUT/misses-en.txt
ls -l $OUT
