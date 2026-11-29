# Pavo Game Booster

Versión de desarrollo: **0.3.0**.

Android nativo Java, API mínima 21, target API 35. Combina monitorización, gestión de aplicaciones, perfiles gráficos y diagnóstico/capa GLES experimental.

## Funciones iniciales
- Detección de fabricante, modelo, versión y ABI.
- CPU total desde /proc/stat.
- Frecuencia CPU0 si el kernel la expone.
- RAM desde /proc/meminfo con fallback a ActivityManager.
- Temperatura máxima legible desde /sys/class/thermal.
- Comprobación Root.
- Superposición flotante.
- Lectura experimental de SurfaceFlinger --latency.

## Compilación
Desde esta carpeta:
`gradle --no-daemon assembleDebug`

El workflow del repositorio compila este subproyecto en GitHub Actions.

## Limitaciones técnicas
La lectura de SurfaceFlinger depende del dispositivo, versión y permisos. El cálculo actual es experimental y requiere validación en hardware; no equivale a un contador universal certificado. --timestats se añadirá como backend independiente para sistemas que lo implementen.

GPU y frecuencia de GPU no se muestran si el kernel no publica nodos conocidos. No se infieren valores.

## Seguridad Root
Root se solicita solo para operaciones privilegiadas. La versión actual puede gestionar cierre de aplicaciones, overrides de resolución/densidad, intervenciones Game Mode y configuración de la capa GLES, con respaldos y restauración donde se indica en cada apartado. No modifica governors, frecuencias CPU/GPU, voltajes ni límites térmicos. Root no elimina las restricciones de seguridad del cargador GLES: en una ROM `user` normal no habilita por sí solo la inyección en juegos no depurables.


## Nuevos apartados
- Gestor de aplicaciones: enumera aplicaciones instaladas (incluidas las de sistema), abre su ficha de ajustes y solicita liberar procesos en versiones Android donde la API lo permite. Esto no equivale a "Forzar detención". Desde Android 14, una app de terceros no puede finalizar procesos de otras apps mediante `killBackgroundProcesses`.
- Cierre masivo `CERRAR TODO`: permite marcar aplicaciones descargadas y del sistema; primero intenta `am force-stop` con Root y, si no está disponible, puede usar el servicio de Accesibilidad descrito abajo. Pavo Game Booster queda excluida.
- Resolución y densidad: aplica overrides mediante `wm size` y `wm density` con Root; guarda los overrides anteriores y permite restaurarlos o volver a los valores físicos. Los límites de entrada evitan resoluciones y densidades extremas. Tras aplicar un cambio inicia una reversión automática a los 20 segundos si el usuario no lo confirma; es una protección de mejor esfuerzo mientras el proceso siga vivo. Si un comando de restauración falla, conserva el respaldo.
- Sin Root, el gestor permite consultar apps y abrir ajustes. En Android 13 o anterior intenta liberar procesos con la API pública (no garantiza force-stop). En Android 14+, no se permite finalizar apps ajenas sin privilegios elevados.
- Shizuku es una vía opcional de privilegios ADB en Android 6+; no es compatible con el Philips Android 5/API 22. En ese TV, para controles desde la propia app se requiere Root; los comandos ADB externos pueden ejecutarse desde otro dispositivo.
- No es un clon completo de GLTools. No se recompilan shaders, no se convierte ni recomprime ETC/DXT/PVRTC/ASTC, no se fuerza MSAA/CSAA y no se falsifican datos de GPU/CPU/RAM. Esas funciones requieren decodificadores/codificadores y pruebas específicas por formato y GPU.


## Cierre de aplicaciones sin Root (estilo Hibernator)
- Si Root no está disponible, el gestor ofrece un modo de Accesibilidad opcional. El usuario debe activarlo manualmente desde Ajustes.
- El servicio automatiza la ficha de información de cada paquete y busca el botón del sistema "Forzar detención" / "Force stop", después confirma el diálogo. Solo ejecuta la secuencia tras pulsar CERRAR TODO y confirmar en Pavo.
- La automatización depende de los textos y la estructura de Ajustes del fabricante/idioma. Si no encuentra un botón reconocido, omite esa app; no usa comandos ocultos ni intenta matar procesos por PID.
- El servicio puede leer el contenido accesible de la ventana activa, por eso se declara claramente y no debe activarse si el usuario no confía en esa automatización. El permiso puede revocarse en cualquier momento.
- A diferencia de la hibernación nativa de Android 12+, este proceso solo fuerza la detención desde Ajustes. No revoca permisos, no borra caché/ART ni impide que el sistema o una notificación vuelvan a iniciar componentes.

## Perfiles gráficos por juego (alternativa compatible a parte de GLTools)
- Añade perfiles por paquete mediante intervenciones oficiales de Android Game Mode: escala del búfer de renderizado (70–100%) y FPS objetivo para modo rendimiento/ahorro cuando el dispositivo lo soporte.
- Los cambios se guardan con `device_config game_overlay` y se activa el modo de juego con `cmd game mode`. Requiere Root en esta versión. Las intervenciones solo están disponibles en determinados dispositivos Android 12 y en Android 13+; los límites de FPS y la aplicación real dependen del fabricante, refresco, juego y de que el propio juego no haya optado por no usarlas.
- Es necesario reiniciar el juego para que el cambio de escala de renderizado surta efecto. Se guarda la configuración anterior para restaurarla.
- Este perfil Game Mode no modifica shaders ni intercepta llamadas. La capa GLES experimental está en un apartado separado y solo intercepta las llamadas de textura documentadas allí. No se ofrecen opciones falsas de recompresión/descompresión, optimización de shaders, emulación de GPU/CPU/RAM, cambio de profundidad de color ni MSAA/CSAA forzado.
- La detección de formatos de textura OpenGL depende de extensiones que exponga el controlador de cada GPU. No se fuerza ETC/ETC2/ASTC sobre un juego ya compilado.

## Diagnóstico real del controlador OpenGL ES
- Nueva pantalla de diagnóstico que crea un contexto EGL/GLES2 temporal y consulta vendor, renderer, versión EGL/GLES/GLSL, extensiones EGL, límites de textura/unidades/renderbuffer/viewport y lista de formatos comprimidos con nombres conocidos (ETC1, ETC2/EAC, S3TC/DXT, PVRTC y ATC), además de extensiones relevantes (ASTC, RGTC, BPTC, anisotropía, NPOT, float y depth). Clasifica de forma orientativa familias Mali, Adreno, PowerVR, Intel y SwiftShader, sin inferir extensiones que el controlador no anuncia.
- No modifica ajustes ni intercepta juegos. Los formatos/extensiones anunciados por el controlador no garantizan que un juego los utilice ni que una conversión sea segura.
- El diagnóstico consulta GLES2 porque es la base común relevante para el Philips Android 5.1/Mali-450 y Android moderno. No inspecciona Vulkan.
- Android 10+ dispone de capas GLES oficiales para interceptación. Para cargar una capa externa, Android exige que el juego sea depurable, o que declare `com.android.graphics.injectLayers.enable=true` y apunte a API 30+, o que el sistema sea una compilación `userdebug` con Root. Root en una ROM `user` normal no basta por sí solo. Android 5.1 no tiene LayerLoader: el soporte de interceptación para ese TV requiere una capa nativa alternativa específica del firmware/controlador EGL y no se activa con este diagnóstico.

## Capa GLES nativa de diagnóstico por juego (Android 10+)
- Se incorpora una biblioteca NDK/CMake llamada `libGLES_pavo.so`, compilada para `armeabi-v7a` y `arm64-v8a`.
- Implementa las dos entradas exigidas por Android GLES LayerLoader: `AndroidGLESLayer_Initialize` y `AndroidGLESLayer_GetProcAddress`. Intercepta `glTexImage2D`, `glTexSubImage2D` y `glCompressedTexImage2D`, conserva los punteros de la siguiente capa/controlador y registra llamadas.
- Registra en Logcat, bajo la etiqueta `PavoGLES`, la identidad GL real del juego (`GL_VENDOR`, `GL_RENDERER`, `GL_VERSION`, GLSL), el límite máximo de textura y los formatos comprimidos que el contexto del juego anuncia. También registra metadatos limitados de las primeras llamadas de `glTexImage2D`, `glTexSubImage2D`, `glCompressedTexImage2D` y `glCompressedTexSubImage2D`. Las llamadas de textura comprimida se reenvían sin cambios: no se decodifican ni recomprimen. No vuelca el contenido de las texturas.
- La pantalla CAPA GLES NATIVA permite seleccionar aplicaciones instaladas, configurar la capa para un paquete mediante los ajustes globales documentados y restaurar los cuatro ajustes globales y el valor de escala anteriores. Incluye una acción para consultar las últimas 80 líneas de Logcat con la etiqueta `PavoGLES`; el mensaje `Pavo GLES texture layer initialized` confirma la entrada en la capa, mientras que la ausencia de líneas no identifica por sí sola la causa. Pavo se empaqueta para ARMv7 y ARM64 y declara `android:multiArch=true`, de modo que el paquete de capas pueda contener ambas arquitecturas; el cargador debe seleccionar la adecuada al proceso objetivo.
- Requiere Android 10/API 29+, Root concedido y GLES 2.0+. Antes de cambiar ajustes, Pavo comprueba si el juego es depurable, declara `com.android.graphics.injectLayers.enable=true` (apps target API 30+) o si el sistema es `userdebug`/`eng`; si no se cumple ninguna condición, cancela porque Root por sí solo no garantiza la carga. Tras activar, cierra el juego completamente y vuelve a abrirlo.
- Incluye una reducción experimental opcional de texturas sin comprimir RGB/RGBA con `GL_UNSIGNED_BYTE` en GLES 2.0. Escalas 75% y 50%; 100% deja los datos intactos. Aplica muestreo por vecino más cercano a `glTexImage2D` y `glTexSubImage2D`, respetando `GL_UNPACK_ALIGNMENT` y ajustando las coordenadas de actualizaciones parciales. La función se desactiva automáticamente para GLES 3.x y cuando se anuncia `pixel_buffer_object`; no transforma texturas comprimidas ni otros formatos/tipos. Puede alterar calidad, coordenadas y compatibilidad; requiere pruebas por juego. La ruta por defecto es 100%.
- Android 5.1/API 22 del Philips no tiene el GLES LayerLoader oficial. El instalador se bloquea en esas versiones; para ese televisor se necesita un mecanismo EGL específico del firmware, todavía no implementado.
- La capa se instala para un paquete por vez porque los ajustes usados por el cargador son globales del sistema. Al desactivarla se restauran los valores guardados antes de la primera activación.
- La activación ahora respalda los cuatro ajustes globales y la propiedad de escala antes de escribir. Verifica los valores escritos y, si falla un paso, intenta revertirlos; la restauración vuelve a comprobar cada valor antes de borrar el respaldo. Si no puede confirmar la reversión, conserva los datos para reintentar.
- Se impide cambiar directamente a otro paquete mientras haya una configuración pendiente. Primero hay que desactivar y restaurar el juego anterior. Se persiste el paquete pendiente para poder recuperar una instalación interrumpida por cierre inesperado de Pavo.
- El mensaje de activación distingue entre ajustes del cargador configurados y capa efectivamente cargada: solo la inicialización dentro del proceso del juego, visible como `PavoGLES` en Logcat, demuestra que Android la cargó.
- La capa y el reescalado pueden afectar rendimiento y calidad; son experimentales, no prometen aumentar FPS y todavía no están validados en dispositivos reales.

## Cobertura gráfica y límites actuales
- La capa registra tanto la carga completa como las actualizaciones parciales de texturas comprimidas (`glCompressedTexImage2D` y `glCompressedTexSubImage2D`), pero las deja pasar intactas. Es deliberado: ETC1, ETC2/EAC, S3TC/DXT, PVRTC, ATC y ASTC tienen bloques y reglas diferentes; redimensionar bytes comprimidos sin decodificar/recomprimir con un encoder compatible corrompería texturas.
- Se corrigió el mapeo de subregiones al reducir texturas para contemplar offsets y regiones de un texel; se limita el tamaño de los buffers temporales y se evita alterar llamadas `glTexSubImage2D` con puntero nulo. Sigue siendo una transformación experimental y no una garantía de compatibilidad.
- La pantalla de diagnóstico informa capacidades del contexto GLES2 de Pavo, no del contexto interno de cada juego. No prueba que un juego use GLES en vez de Vulkan ni que use todos los formatos anunciados.
- Todavía no se implementan recompresión/descompresión ETC/DXT/PVRTC/ASTC, reescritura/optimización de GLSL, falsificación de vendor/renderer/CPU/RAM, forzado de MSAA/CSAA, cambio de precisión de renderizado ni interceptación Vulkan. No se muestran como controles porque no están implementados de forma segura.
- Los formatos compatibles deben consultarse con `GL_COMPRESSED_TEXTURE_FORMATS` y extensiones del controlador activo. La lista no permite convertir automáticamente una textura a otro formato.

## Compilación nativa
- Gradle usa NDK 27.2.12479018 y CMake 3.22.1 desde GitHub Actions.
- El workflow instala NDK/CMake, compila APK y verifica que ambas bibliotecas ARM estén empaquetadas.
- La CI comprueba el empaquetado ABI y la presencia de las dos exportaciones obligatorias en ambas bibliotecas; la validación de carga real y comportamiento por juego sigue pendiente.

## Referencias técnicas
- Hibernator describe su método de cierre como un servicio de Accesibilidad que lee la ventana de Ajustes y pulsa el control de Forzar detención: https://play.google.com/store/apps/details?id=com.tafayor.hibernator
- Android documenta el estado nativo de hibernación como una función del sistema Android 12+ que fuerza la detención, revoca permisos y elimina caché/artefactos; no es equivalente a un simple cierre: https://source.android.com/docs/core/perf/hiber
- Android Game Mode documenta las intervenciones de escala de búfer y FPS, sus versiones/dispositivos compatibles y los comandos de evaluación: https://developer.android.com/games/optimize/adpf/gamemode/gamemode-interventions
- Android GLES Layers, rutas de búsqueda, ABI y requisitos de habilitación: https://developer.android.com/ndk/guides/rootless-debug-gles\n- OpenGL ES 2.0: consulta de formatos comprimidos y restricciones de carga: https://registry.khronos.org/OpenGL/specs/es/2.0/es_full_spec_2.0.pdf
- Compilación NDK/CMake con Gradle: https://developer.android.com/studio/projects/gradle-external-native-builds
- GLTools era un proxy OpenGL ES que requería Root y podía interceptar texturas, shaders y parámetros del contexto gráfico: https://www.appbrain.com/app/gltools-%5Broot%5D-%F0%9F%8E%AE-games-and-graphics-optimizer/com.n0n3m4.gltools
