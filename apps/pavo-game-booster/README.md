# Pavo Game Booster

Versión de desarrollo: **0.4.0**.

Android nativo Java, API mínima 21, target API 35. Combina monitorización, gestión de aplicaciones, perfiles gráficos, diagnóstico/capa GLES experimental y vigilancia térmica.

## Funciones
- Detección de fabricante, modelo, versión y ABI.
- CPU total desde /proc/stat y frecuencia CPU0 si el kernel la expone.
- RAM desde /proc/meminfo con fallback a ActivityManager.
- Temperatura máxima legible desde /sys/class/thermal.
- Monitor térmico: estado oficial Android 10+ mediante PowerManager, listener en vivo, tendencia min/máx de sensores legibles, temperatura de batería separada, porcentaje/carga y estado de ahorro.
- Recomendaciones conservadoras según la severidad térmica oficial. No cambia frecuencias, voltajes, governors ni límites térmicos.
- Modo Root global y opcional, activado/desactivado únicamente desde un botón de la pantalla principal. Solo ese botón puede abrir la autorización de Magisk; las demás secciones nunca solicitan Root por su cuenta y muestran que hace falta activar el modo global.
- Superposición flotante arrastrable con posición recordada y lectura experimental de FPS mediante SurfaceFlinger. Sin Root usa Shizuku iniciado como ADB shell (UID 2000), tanto para identificar la app en primer plano como para consultar `--timestats`/`--latency`; no solicita permiso MediaProjection ni captura la pantalla. Con modo Root global activo puede usar la misma ruta SurfaceFlinger mediante Magisk.
- Gestor de aplicaciones con pestañas separadas para apps instaladas por el usuario y apps del sistema; recomendación automática conservadora para apps de usuario, excluyendo Pavo, launcher, teclado y servicios de accesibilidad activos. Componentes esenciales Android conocidos quedan protegidos.
- Panel de resolución/densidad: configuración guiada en el primer inicio, campos personalizados, perfiles 100/90/80/75/67/50% calculados desde la resolución base del dispositivo, aplicación conjunta o independiente y restauración del override guardado. Los perfiles conservan proporción y orientación.
- El panel de resolución utiliza `wm size`/`wm density`. Puede funcionar sin root mediante Shizuku iniciado con ADB/Depuración inalámbrica (UID shell 2000), con permiso concedido a Pavo; también admite el modo Root global opcional. En dispositivos sin root, Shizuku debe reiniciarse después de cada arranque de Android; Android 11+ permite iniciarlo desde Depuración inalámbrica sin PC y Android 6–10 requiere iniciar ADB desde un ordenador. Antes del primer cambio guarda el override anterior y ofrece una confirmación de 20 segundos con reversión automática de mejor esfuerzo. Pulsa Confirmar para conservar el nuevo ajuste; una vez confirmado, Android mantiene el override aunque cierres Pavo o reinicies. Mantén la pantalla abierta y Shizuku activo durante la ventana de confirmación.
- El botón CONECTAR SHIZUKU de la pantalla principal solicita una sola vez el permiso de Shizuku y mantiene un servicio de comandos compartido para FPS y resolución. Esta integración de Shizuku 13.1.5 requiere Android 7.0/API 24 o superior; Pavo sigue instalándose desde API 21, pero en Android 5/6 el proveedor Shizuku permanece desactivado y esa ruta no está disponible. Debe iniciarse Shizuku en modo ADB/UID 2000; Pavo rechaza la conexión si Shizuku está ejecutándose como Root para que la ruta anunciada como "sin Root" no dependa de privilegios Root.
- El APK ya incluye las bibliotecas Shizuku API y Provider. No incluye el servidor/administrador privilegiado: en modo sin Root Android exige que el usuario inicie el servicio mediante ADB/Depuración inalámbrica después de cada reinicio. Integrar la interfaz y el asistente de configuración en Pavo puede simplificar el flujo, pero no elimina esa activación privilegiada.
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

## Seguridad Root
Root se solicita exclusivamente cuando el usuario activa el botón MODO ROOT DE PAVO en la pantalla principal. Ningún botón de las pantallas internas solicita Root; si el modo global está apagado, las operaciones privilegiadas se rechazan sin abrir Magisk. Desactivar el modo cierra la sesión `su`. Resolución/DPI y medición FPS pueden funcionar sin Root con Shizuku en modo ADB; esta identidad shell no equivale a Root y no habilita todas las operaciones privilegiadas. Pavo no modifica governors, frecuencias CPU/GPU, voltajes ni límites térmicos. Root no elimina las restricciones de seguridad del cargador GLES.

## Gestor de aplicaciones y cierre
- Separa las aplicaciones instaladas por el usuario de las aplicaciones del sistema. La selección recomendada solo incluye apps de usuario y excluye Pavo, launcher, teclado y servicios de accesibilidad activos. Los componentes Android esenciales conocidos no se pueden seleccionar en la pestaña Sistema.
- Con Root o Shizuku ADB intenta `am force-stop` y después `pm clear --user current --cache-only` para cada paquete. La segunda orden elimina solo la caché de la aplicación, no sus datos privados; el resultado se cuenta por separado porque algunos fabricantes/versiones pueden denegarla. Durante la operación se muestra una pantalla de carga y, al terminar, Pavo vuelve a primer plano. El cierre de apps instaladas puede interrumpir descargas, reproducción, notificaciones o tareas en curso.
- Si no hay Root ni Shizuku, la alternativa de Accesibilidad recorre Ajustes aplicación por aplicación; no puede ocultar esas pantallas ni borrar caché. Al terminar intenta volver a Pavo.
- Desde Android 14, una app de terceros no puede finalizar procesos de otras apps mediante killBackgroundProcesses; sin Root/ADB/Shizuku no se garantiza un cierre real.
- Al apagar el overlay, Pavo detiene el muestreador, desactiva SurfaceFlinger timestats y destruye su proceso UserService de Shizuku. Esto libera el proceso auxiliar propio de Pavo; no detiene el servidor principal de Shizuku, que puede estar siendo usado por otras aplicaciones y debe permanecer bajo control del usuario.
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
- Thermal mitigation Android: https://source.android.com/docs/core/power/thermal-mitigation
- PowerManager API: https://developer.android.com/reference/android/os/PowerManager
- PerformanceHintManager API: https://developer.android.com/reference/android/os/PerformanceHintManager
- Android Game Mode: https://developer.android.com/games/optimize/adpf/gamemode/gamemode-interventions
- Android GLES Layers: https://developer.android.com/ndk/guides/rootless-debug-gles
- Android GLES LayerLoader source documentation: https://android.googlesource.com/platform/frameworks/native/+/refs/heads/master/opengl/libs/EGL/GLES_layers.md
- Hibernator: https://play.google.com/store/apps/details?id=com.tafayor.hibernator
- Android native app hibernation: https://source.android.com/docs/core/perf/hiber
