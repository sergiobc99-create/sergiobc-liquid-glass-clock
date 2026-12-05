# Glass Clock

Widget de reloj analógico de cristal con el tiempo, inspirado en el de HyperOS China.

## Instalar
1. Abre la carpeta `GlassClock` con Android Studio (Ladybug o más reciente).
2. Deja que sincronice Gradle (descarga AGP 8.7 y Gradle 8.11 la primera vez).
3. Conecta el móvil con depuración USB activada y pulsa Run, o genera el APK en Build > Build APK(s).
4. Abre la app Glass Clock, elige ciudad o usa tu ubicación, y añade el widget (4×2) desde la pantalla de inicio.

En HyperOS/MIUI activa también "Instalar vía USB" en las opciones de desarrollador
y permite el inicio automático de la app para que el tiempo se actualice en segundo plano.

## Funcionamiento
- Toque en la esfera: alterna entre esfera completa y reloj + tiempo, con animación de escala y fundido.
- Toque en la alarma: abre las alarmas del sistema.
- Toque en el tiempo: abre la app (ajustes y ubicación).
- El color del cristal se toma del fondo de pantalla.
- Tiempo de Open-Meteo (sin clave), cada 30 min.

Requiere Android 12 o superior (segundero en widgets).
