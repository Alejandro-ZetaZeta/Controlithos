# App Android

Paquete: `com.controlithos.app` · Kotlin + Jetpack Compose · minSdk 28 · targetSdk 36 · compileSdk 37.

## Estructura

- `MainActivity.kt`: arranque, splash (animación de icono → título letra por letra → spinner solo si queda carga pendiente), tema global, navegación entre perfiles/ajustes y comprobación de actualizaciones.
- `ProfileScreens.kt`: lista de servidores y formulario de alta.
- `DashboardScreen.kt`: dashboard en vivo, red/uptime/systemd, sensores, procesos top, alertas (2 últimos eventos con acceso al historial), pico con ventana configurable, aviso de monitor sin datos y gráficas (CPU, temperatura, RAM, disco, RAPL, red, swap y errores API) con huecos sin conectar.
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
