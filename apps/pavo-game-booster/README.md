# Pavo Game Booster

Android nativo Java, API mínima 21, target API 35. La primera etapa es un monitor de solo lectura.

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
Esta versión solo comprueba el acceso Root. No modifica governors, frecuencias, voltajes, límites térmicos ni procesos. Los cambios Root se incorporarán después de una matriz de compatibilidad, validación de rangos, respaldo del valor original y restauración automática.


## Nuevos apartados
- Gestor de aplicaciones: enumera aplicaciones instaladas (incluidas las de sistema), abre su ficha de ajustes y solicita liberar procesos en versiones Android donde la API lo permite. Esto no equivale a "Forzar detención". Desde Android 14, una app de terceros no puede finalizar procesos de otras apps mediante `killBackgroundProcesses`.
- Resolución y densidad: aplica overrides mediante `wm size` y `wm density` con Root; guarda los overrides anteriores y permite restaurarlos o volver a los valores físicos. Los límites de entrada evitan resoluciones y densidades extremas.
- Sin Root, el gestor sigue permitiendo consultar y abrir ajustes. Para acciones privilegiadas sin Root se planifica una integración opcional con Shizuku/ADB; no se promete compatibilidad en API 21/22.
- No es un clon de GLTools. No se interceptan llamadas OpenGL ES, no se inyectan shaders ni se reemplazan texturas, y no se falsifican datos de GPU/CPU/RAM. Esas funciones requieren una capa de compatibilidad nativa y pruebas específicas por juego/GPU.
