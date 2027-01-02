# App Android

Paquete: `com.controlithos.app` · Kotlin + Jetpack Compose · minSdk 28 · targetSdk 36 · compileSdk 37.

## Estructura

- `MainActivity.kt`: arranque, splash (animación pausada de icono → título letra por letra → spinner solo si queda carga pendiente), tema global, navegación entre perfiles/ajustes, apertura directa de un dashboard desde un widget y comprobación de actualizaciones.
- `ProfileScreens.kt`: lista de servidores y formulario de alta/edición (permite cambiar el GIF de un perfil existente sin borrarlo; los GIF nuevos temporales se limpian si se cancela).
- `DashboardScreen.kt`: dashboard en vivo, red/uptime/systemd, sensores, procesos top, alertas (2 últimos eventos con acceso al historial), pico con ventana configurable, aviso de monitor sin datos y gráficas (CPU, temperatura, RAM, disco, RAPL, red, swap y errores API) con huecos sin conectar.
- `WidgetProviders.kt`, `WidgetUpdater.kt`, `WidgetRenderer.kt`, `WidgetFrames.kt`, `WidgetStore.kt`, `WidgetConfigActivity.kt`: widgets nativos de pantalla de inicio, extracción de fotogramas del GIF para `ViewFlipper`, caché de la última muestra y pantalla de configuración del servidor asignado.
- `AlertsHistory.kt`: visor a pantalla completa del historial de avisos/eventos del servidor (`/api/v1/alerts?limit=200`) con filtros Todos/Seguridad/Alertas, timestamp, severidad y mensaje completo. El texto de cada aviso es seleccionable y cada aviso tiene un botón **Copiar** (también en la tarjeta de alertas del dashboard).
- `ExpandedChart.kt`: visor de gráfica expandida por métrica con rangos, ejes y estadísticas.
- `SettingsScreen.kt`: temas, actualizaciones, segundo plano y datos.
- `ProfileStore.kt`: SQLite (`controlithos.db`), cifrado de tokens con AndroidKeyStore, GIFs.
- `AlertService.kt` / `AlertNotifier.kt`: alertas nativas en segundo plano por SSE; icono pequeño monocromo `ic_stat_controlithos` (PNG mdpi–xxxhdpi) e icono grande de la app (`ic_launcher_foreground`).
- `UpdateManager.kt`: consulta y descarga de releases de GitHub, instalación vía FileProvider.
- `Theme.kt`: paletas y componentes de los tres temas (Abismo, Cristal, Aero).

## Compilar

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
cd android
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
```

La build `release` toma la firma de `android/keystore.properties` (ignorado por git):

```properties
storeFile=keystore/controlithos-release.jks
storePassword=...
keyAlias=controlithos
keyPassword=...
```

O de las variables `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (usadas en GitHub Actions).

## Actualizaciones

`UpdateManager` consulta `releases/latest` del repo público. En **Ajustes → Actualizaciones** se puede buscar, descargar con barra de progreso e invocar el instalador. Para instalar la primera vez desde el APK hay que permitir "instalar apps desconocidas" para Controlithos. Las releases firmadas con la misma clave se instalan encima conservando SQLite, tema, perfiles y tokens.

## Alertas en segundo plano

`AlertService` es un servicio en primer plano (`foregroundServiceType="specialUse"`) que mantiene una conexión SSE a `/api/v1/alerts/stream` por cada perfil. El servidor evalúa las alertas y las emite; la app convierte cada evento en una notificación nativa. Si un servidor deja de responder durante 2 minutos, muestra una notificación local de "Sin conexión" que se borra al reconectar. Se recomienda desactivar la optimización de batería de Controlithos en los ajustes de Android para que el servicio no se detenga.

## Widgets de pantalla de inicio

Hay dos widgets nativos:

- **Controlithos · Ancho** (5×2 celdas, redimensionable): ocupa todo el ancho y muestra el GIF del servidor asignado, su nombre, estado, CPU, RAM, disco, red (↓/↑) y temperatura.
- **Controlithos · Cuadrado** (3×2 celdas, 3 de ancho y 2 de alto): nombre y estado arriba; debajo, GIF del servidor asignado a la izquierda y CPU/RAM en dos filas apiladas a la derecha.

Cada instancia se asigna a un solo servidor mediante `WidgetConfigActivity` (el selector aparece al añadir el widget y también al mantener pulsado → Reconfigurar). El GIF se decodifica con `Movie`/`ImageDecoder` en fotogramas que rotan dentro de un `ViewFlipper` de `RemoteViews`. Los datos se piden a `/api/v1/status`: al añadir el widget, al pulsar el icono de refresco, cada 60 s desde el hilo de widgets de `AlertService` y, como respaldo, cada 30 min con `updatePeriodMillis`. La última muestra se guarda en `SharedPreferences` para pintar el widget al instante y conservar los últimos valores si el servidor no responde. Al tocar el widget se abre el dashboard de ese servidor.
