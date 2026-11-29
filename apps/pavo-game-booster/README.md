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
