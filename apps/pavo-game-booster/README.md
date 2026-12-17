# Pavo Game Booster

Versión de desarrollo: **0.5.4**.

Android nativo Java, API mínima 21, target API 35. Combina monitorización, gestión de aplicaciones, perfiles gráficos, diagnóstico/capa GLES experimental y vigilancia térmica.

La interfaz permite elegir español, inglés, portugués de Brasil o francés desde el icono de globo de la pantalla principal. La preferencia se conserva entre sesiones y se aplica también a las pantallas internas y al monitor flotante.

## Funciones
- Detección de fabricante, modelo, versión y ABI.
- CPU total desde /proc/stat y frecuencia CPU0 si el kernel la expone.
- RAM desde /proc/meminfo con fallback a ActivityManager.
- Temperatura máxima legible desde /sys/class/thermal.
- Monitor térmico: estado oficial Android 10+ mediante PowerManager, listener en vivo, tendencia min/máx de sensores legibles, temperatura de batería separada, porcentaje/carga y estado de ahorro.
- Recomendaciones conservadoras según la severidad térmica oficial. No cambia frecuencias, voltajes, governors ni límites térmicos.
- Modo Root global y opcional, activado/desactivado únicamente desde un botón de la pantalla principal. Solo ese botón puede abrir la autorización de Magisk; las demás secciones nunca solicitan Root por su cuenta y muestran que hace falta activar el modo global.
- Superposición flotante arrastrable con posición recordada y lectura experimental de FPS mediante SurfaceFlinger. Sin Root prueba primero ADB TCP local de Pavo en Android 5–10 (solo `127.0.0.1`, normalmente puerto 5555, UID 2000); en Android 7–10 usa Shizuku como alternativa si el firmware no expone ADB local. En Android 11+ usa el ADB inalámbrico integrado de Pavo. Las rutas identifican la app en primer plano y consultan `--timestats`/`--latency`; no solicitan permiso MediaProjection ni capturan la pantalla. Con modo Root global activo puede usar la misma ruta SurfaceFlinger mediante Magisk.
- Gestor de aplicaciones con pestañas separadas para apps instaladas por el usuario y apps del sistema; la primera opción es `SELECCIONAR TODO` y el botón de acción `CERRAR TODO` procesa la selección de la pestaña actual. La recomendación automática conservadora solo incluye apps de usuario y excluye Pavo, launcher, teclado y servicios de accesibilidad activos. Componentes esenciales Android conocidos quedan protegidos.
- Panel de resolución/densidad: configuración guiada en el primer inicio, campos personalizados, perfiles 100/90/80/75/67/50% calculados desde la resolución base del dispositivo, aplicación conjunta o independiente y restauración del override guardado. Los perfiles conservan proporción y orientación.
- El panel de resolución utiliza `wm size`/`wm density`. Puede funcionar sin Root mediante ADB TCP local de Pavo en Android 5–10 (autenticación RSA propia, conexión solo a loopback y UID shell 2000); si no está disponible, Android 7–10 puede recurrir a Shizuku. Android 11+ usa el ADB inalámbrico integrado de Pavo. Antes del primer cambio guarda el override anterior y ofrece una confirmación de 20 segundos con reversión automática de mejor esfuerzo. Pulsa Confirmar para conservar el nuevo ajuste; una vez confirmado, Android mantiene el override aunque cierres Pavo o reinicies. Mantén activa la conexión ADB/Shizuku durante la ventana de confirmación.
- En Android 11/API 30 o superior, Pavo integra su propio cliente ADB inalámbrico (Kadb 1.3.0) y no necesita instalar la aplicación Shizuku. La conexión aparece como primera opción en la pantalla principal. En la primera apertura, Pavo guía al usuario para activar Opciones de desarrollador y Depuración inalámbrica; el emparejamiento se realiza una sola vez mediante la notificación RemoteInput de Pavo para introducir el código de seis dígitos. Después, `CONECTAR AUTOMÁTICAMENTE` reutiliza la identidad guardada desde la pantalla principal y vuelve a descubrir el puerto mDNS cuando cambia, sin volver al menú de configuración. Si Android revoca el emparejamiento, la notificación vuelve a ofrecer el flujo guiado para introducir un nuevo código. Se eliminaron los campos y controles de emparejamiento/puerto manual. El descubrimiento adapta el algoritmo `AdbMdns` de Shizuku: valida que la dirección anunciada por mDNS pertenezca al propio dispositivo y comprueba que el puerto esté realmente ocupado en `127.0.0.1`; tanto el pairing como la sesión ADB se conectan exclusivamente a ese loopback. La negociación ADB actualiza a TLS sobre el mismo socket (STARTTLS). La conexión se verifica exigiendo UID shell 2000 y todos los comandos pasan por una lista permitida cerrada. Pavo incorpora únicamente la lógica necesaria de descubrimiento; no incluye ni necesita el manager/servidor de Shizuku.
- En Android 5–10/API 21–29 Pavo guía la activación de Opciones de desarrollador y Depuración USB y prueba automáticamente ADB TCP local en `127.0.0.1` (puertos 5555–5558). Activar Depuración USB no garantiza que el fabricante exponga ese listener. La identidad RSA se conserva en el almacenamiento privado de Pavo; si el usuario acepta la clave como permanente, Pavo puede reconectar tras perder la sesión sin volver a pedir permiso. La reconexión comprueba primero la sesión existente y descarta sockets obsoletos antes de reutilizar la misma identidad. Pavo no ejecuta `adb tcpip`, no reinicia `adbd` y no puede activar la depuración por sí misma. Si ADB local no está disponible, Android 7–10/API 24–29 conserva Shizuku como alternativa sin Root y requiere su aplicación/servidor externo iniciado mediante ADB desde un ordenador. Shizuku no está disponible para esta integración en Android 5/6/API 21–23; si ADB local falla allí, se requiere Root o Accesibilidad. La biblioteca Shizuku API/Provider sigue empaquetada para API 24+.
- La configuración de la superposición actualiza su vista previa al cambiar cualquier métrica y adapta tamaño de texto, relleno y ancho máximo a la resolución lógica actual. La ventana flotante vuelve a limitar su posición cuando cambia la resolución.
- Perfiles Game Mode por juego si el sistema los admite.
- Diagnóstico GLES2 y capa GLES experimental para Android 10+.

## Monitor térmico y rendimiento sostenido
- Android 10/API 29+ comunica los niveles NONE, LIGHT, MODERATE, SEVERE, CRITICAL, EMERGENCY y SHUTDOWN a través de PowerManager. Pavo consulta el estado actual y registra un listener mientras la pantalla está activa.
- En Android 5–9, el estado térmico oficial no está disponible mediante esa API. Pavo muestra las lecturas de sensores que el kernel permita leer, sin inventar un estado de throttling.
- El valor máximo de /sys/class/thermal/thermal_zone*/temp no identifica necesariamente CPU o GPU. Se etiqueta como sensor máximo legible, no como temperatura exacta del SoC. La temperatura de batería procede del intent de batería y se mantiene separada.
- La tendencia min/máx se calcula mientras la pantalla Thermal Guard está abierta; no es un historial persistente ni una medición de FPS.
- Las recomendaciones son informativas. En estado moderado/severo aconsejan reducir carga gráfica y FPS; en estado crítico o superior recomiendan detener el juego y enfriar el dispositivo. No se desactivan ni se intentan anular protecciones del fabricante.
- Android PerformanceHintManager (API 31+) permite a una aplicación informar duraciones de trabajo de sus propios grupos de hilos de larga vida. Pavo no puede registrar de forma legítima los TID privados de un juego de terceros ni reportar sus frames reales; por eso no presenta esta API como un turbo externo ni crea sesiones ficticias.
- Un estado térmico bajo no garantiza ausencia de throttling: la implementación depende del Thermal HAL y del fabricante.

## Compilación
Desde esta carpeta: gradle --no-daemon assembleDebug.
El workflow del repositorio compila este subproyecto en GitHub Actions con JDK 17, NDK 27.2.12479018 y CMake 3.22.1.
El APK distribuible se publica como `pavogamebooster.apk`. Pavo Game Booster reutiliza el almacén permanente de PavoHorizon (`PavoHorizon-release.keystore`), sin generar una clave nueva. El único secreto necesario en Actions para este repositorio es `PAVO_SIGNING_KEYSTORE_BASE64`, con el contenido Base64 del archivo `PAVO_ANDROID_DEBUG_KEYSTORE_BASE64.txt`. El workflow ya conoce el alias (`androiddebugkey`) y las contraseñas existentes (`android`), valida el almacén y falla antes de compilar si el secreto falta o no corresponde. Los secretos son propios de cada repositorio: el secreto existente en PavoHorizon no se transfiere automáticamente a `ale5is/nave`. Conserva el keystore original de forma privada: todas las futuras actualizaciones de esta misma aplicación deben usar exactamente esa clave.

## Seguridad Root
Root se solicita exclusivamente cuando el usuario activa el botón MODO ROOT DE PAVO en la pantalla principal. Ningún botón de las pantallas internas solicita Root; si el modo global está apagado, las operaciones privilegiadas se rechazan sin abrir Magisk. Desactivar el modo cierra la sesión `su`. Resolución/DPI, FPS y cierre de aplicaciones pueden funcionar sin Root mediante ADB local en Android 5–10, ADB inalámbrico integrado en Android 11+ o Shizuku como alternativa en Android 7–10; la identidad shell no equivale a Root y no habilita todas las operaciones privilegiadas. Android 5/6 sin ADB local requiere Root o Accesibilidad. Pavo no modifica governors, frecuencias CPU/GPU, voltajes ni límites térmicos. Root no elimina las restricciones de seguridad del cargador GLES.

## Gestor de aplicaciones y cierre
- Separa las aplicaciones instaladas por el usuario de las aplicaciones del sistema. La selección recomendada solo incluye apps de usuario y excluye Pavo, launcher, teclado y servicios de accesibilidad activos. Los componentes Android esenciales conocidos no se pueden seleccionar en la pestaña Sistema.
- Con Root, ADB local (Android 5–10), ADB integrado (Android 11+) o Shizuku (alternativa Android 7–10) intenta `am force-stop` para cada paquete. La limpieza selectiva usa `pm clear --user current --cache-only` únicamente en Android 13/API 33+, donde existe esa opción. Android 11/12 y versiones anteriores no la ofrecen: Pavo informa la limitación y no usa `pm clear` sin `--cache-only`, porque borraría también los datos privados. Durante la operación se muestra una pantalla de progreso con porcentaje; al terminar vuelve a mostrarse el gestor. El cierre de apps instaladas puede interrumpir descargas, reproducción, notificaciones o tareas en curso.
- La acción independiente `LIMPIAR CACHÉ GLOBAL` solicita `pm trim-caches 999G` mediante Root o una sesión ADB shell autorizada. Android intenta recuperar espacio reduciendo cachés de aplicaciones en conjunto; el sistema decide cuánto elimina y puede no vaciarlas todas. No usa `pm clear` y no solicita borrar datos privados, cuentas ni partidas. El resultado informa si el comando fue rechazado o aceptado, no una cantidad exacta de bytes liberados.
- Si ADB local no está activo, el gestor abre las Opciones de desarrollador para comprobar Depuración USB/inalámbrica. Si el servicio local no existe o rechaza los comandos, Android 7–10 ofrece Shizuku; Android 5/6 sin ADB local usa Root o Accesibilidad. La alternativa de Accesibilidad recorre Ajustes aplicación por aplicación; no puede ocultar esas pantallas ni borrar caché. Al terminar intenta volver a Pavo.
- Desde Android 14, una app de terceros no puede finalizar procesos de otras apps mediante killBackgroundProcesses; sin Root/ADB/Shizuku no se garantiza un cierre real.
- Al apagar el overlay, Pavo detiene el muestreador y desactiva SurfaceFlinger timestats. En la ruta Shizuku elimina su UserService propio sin detener el servidor compartido. Las rutas ADB local e integrada no crean un proceso auxiliar de shell: la conexión TCP/TLS vive dentro del proceso de Pavo y se cierra al salir de la aplicación o terminar la limpieza.
- La hibernación nativa Android 12+ también puede revocar permisos y borrar caché/artefactos; no equivale a este cierre.

## Perfiles gráficos por juego
- Usa intervenciones oficiales de Android Game Mode: escala del búfer de renderizado y FPS objetivo cuando el fabricante, la versión, el juego y el refresco lo permiten.
- Requiere Root en esta versión para escribir device_config game_overlay y ejecutar cmd game mode. Se respalda el valor anterior.
- No modifica shaders ni intercepta llamadas. No ofrece recompresión, emulación de GPU/CPU/RAM, MSAA/CSAA ni Vulkan.

## OpenGL ES y GLTools
- La pantalla de diagnóstico intenta crear un contexto EGL/GLES3 y vuelve a GLES2 si el controlador no lo permite; consulta vendor, renderer, versión, extensiones, límites y formatos comprimidos anunciados por el controlador. También resume disponibilidad de MapBuffer, half-float, sRGB, MSAA y filtrado anisotrópico como diagnóstico, sin activar emulaciones. Es el contexto de Pavo, no el del juego.
- La biblioteca libGLES_pavo.so se compila para ARMv7 y ARM64 y exporta AndroidGLESLayer_Initialize y AndroidGLESLayer_GetProcAddress.
- Intercepta glTexImage2D/glTexSubImage2D y registra capacidades del contexto del juego si el LayerLoader la carga. La reducción opcional ofrece escalas 75%, 50% y 25%, y solo trata RGB/RGBA sin comprimir en GLES 2.0; no cubre todos los caminos de carga (por ejemplo, copias desde framebuffer o almacenamiento de texturas por extensiones) y es experimental. Puede degradar calidad o causar incompatibilidades; se debe poder desactivar y restaurar. La escala se lee una vez por proceso para no consultar propiedades del sistema en cada carga de textura; reiniciar el juego es obligatorio para aplicar un cambio.
- ETC/DXT/PVRTC/ASTC se reenvían sin cambios; no se decodifican ni recomprimen. No hay reescritura de shaders, spoofing, MSAA/CSAA ni Vulkan.
- La pantalla conserva perfiles de escala separados por paquete, incluye una comprobación previa de API/Root/opt-in/ABI y permite cambiar el perfil activo restaurando primero los ajustes globales anteriores. El cargador de Android mantiene una sola aplicación objetivo activa a la vez; cerrar por completo el juego anterior y reiniciar el nuevo evita que un proceso antiguo siga usando la capa.
- El LayerLoader oficial requiere Android 10/API 29+. Para juegos de terceros en una ROM user, Root por sí solo no autoriza la carga: el juego debe ser depurable, incluir com.android.graphics.injectLayers.enable=true (target API 30+) o ejecutarse en userdebug/eng. Philips Android 5.1/API 22 no lo incluye; el instalador bloquea la activación allí. Para el televisor se necesitaría un mecanismo EGL específico del firmware/controlador.
- Root por sí solo no habilita capas en una ROM Android de producción user para juegos no depurables.

## Límites y validación
- SurfaceFlinger FPS y los nodos de GPU dependen de versión, kernel y permisos; las lecturas son experimentales y deben validarse en hardware.
- La CI verifica compilación, empaquetado ARMv7/ARM64 y símbolos nativos. No demuestra carga real de la capa ni comportamiento/performance en un juego.
- No se prometen aumentos de FPS. Una reducción de escala puede mejorar carga GPU en algunos juegos, pero también reducir calidad o causar incompatibilidades.

## Referencias
- Shizuku API: https://github.com/RikkaApps/Shizuku-API
- Shizuku UserService y ciclo de vida: https://github.com/RikkaApps/Shizuku-API#userservice
- Kadb ADB client (Apache-2.0): https://github.com/flyfishxu/Kadb/tree/1.3.0
- Shizuku ADB mDNS discovery (Apache-2.0): https://github.com/RikkaApps/Shizuku/blob/master/manager/src/main/java/moe/shizuku/manager/adb/AdbMdns.kt
- Thermal mitigation Android: https://source.android.com/docs/core/power/thermal-mitigation
- PowerManager API: https://developer.android.com/reference/android/os/PowerManager
- PerformanceHintManager API: https://developer.android.com/reference/android/os/PerformanceHintManager
- Android Game Mode: https://developer.android.com/games/optimize/adpf/gamemode/gamemode-interventions
- Android GLES Layers: https://developer.android.com/ndk/guides/rootless-debug-gles
- Android GLES LayerLoader source documentation: https://android.googlesource.com/platform/frameworks/native/+/refs/heads/master/opengl/libs/EGL/GLES_layers.md
- Hibernator: https://play.google.com/store/apps/details?id=com.tafayor.hibernator
- Android native app hibernation: https://source.android.com/docs/core/perf/hiber
