# Controlithos

Monitor y alertas autoalojadas para servidores Linux (Dell Latitude 3440 / Debian 13) con app Android propia en Kotlin + Jetpack Compose.

## Componentes

- `server/mythos-api/`: API en Go (sin dependencias externas) con auth por token, SSE en vivo, historial agregado, picos del backup, motor de alertas y stream de alertas.
- `tools/mythos-monitor.py`: colector ligero que escribe JSONL cada 60 s en reposo y cada 10 s en la ventana pico 02:50–03:50. Retención 35 días. Incluye CPU, RAM, disco, I/O, RAPL, batería/AC, temperaturas, ventilador y contadores de la API de Beto.
- `tools/mythos-api.service`, `tools/mythos-monitor.service`, `tools/mythos-backlight-off.service`: unidades systemd.
- `tools/mythos-report.py`: resumen de reposo vs pico desde los JSONL.
- `android/`: app Android (`com.controlithos.app`, versión 0.3.0):
  - perfiles múltiples por servidor en **SQLite** (`controlithos.db`, tablas `profiles` y `settings`) con migración desde el JSON anterior;
  - tokens cifrados con AES-256-GCM y clave aleatoria de AndroidKeyStore;
  - avatar GIF local por servidor;
  - dashboard en vivo por SSE, sensores, historial y pico de las 03:00;
  - alertas nativas en segundo plano (`AlertService` en primer plano + `/api/v1/alerts/stream`, sin ntfy/UnifiedPush);
  - **3 temas**: `Abismo` (predeterminado), `Cristal` (líquido, estilo Apple) y `Aero` (Frutiger Aero), guardados en SQLite;
  - actualizaciones integradas: comprueba GitHub Releases, descarga el APK y lanza el instalador de Android.

## Servidor

El API escucha solo en `127.0.0.1:8787` y se publica en el tailnet con:

```bash
sudo tailscale serve --bg --https=8443 http://127.0.0.1:8787
```

El token está en `/etc/mythos-api/config.json` (root, 0600). No se versiona.

Umbrales de alerta configurables: temperatura, CPU, RAM, disco usado/libre y respuestas 5xx de Beto. El resumen del pico de las 03:00 se emite a las 03:50.

## Android

Compilar:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
cd android
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
```

La build `release` se firma con `android/keystore.properties` (ignorado por git) o con variables de entorno `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

La app usa HTTPS dentro de Tailscale (`https://<servidor>.<tailnet>.ts.net:8443`). Para alertas en segundo plano hay que permitir notificaciones y desactivar la optimización de batería para Controlithos.

## Publicar una release

El workflow `.github/workflows/release.yml` se dispara al subir un tag `v*`, valida que coincida con `versionName` de `android/app/build.gradle.kts`, firma el APK con el keystore de release y crea el GitHub Release con el APK adjunto.

Configura una vez en GitHub (`Settings → Secrets and variables → Actions`):

- `KEYSTORE_BASE64`: keystore `android/keystore/controlithos-release.jks` en base64.
- `KEYSTORE_PASSWORD`: contraseña del keystore.
- `KEY_ALIAS`: alias de la clave (`controlithos`).
- `KEY_PASSWORD`: contraseña de la clave.

Publicar:

```bash
git tag v0.3.0
git push origin main --follow-tags
```

El repositorio debe ser público para que la app consulte `releases/latest` sin token. La app compara el tag con su `versionName`; al pulsar descargar e instalar abre el instalador de Android (la primera vez hay que permitir "instalar apps desconocidas" para Controlithos).

## Historial de datos en el teléfono

- SQLite: perfiles y ajustes (tema).
- AndroidKeyStore: clave AES-256-GCM para los tokens; nunca se guarda una contraseña fija.
- Archivos privados: GIFs de perfil.
- Servidor: historial JSONL de 35 días y alertas.

## Notas

- La build `release` usa una firma distinta a la debug de v0.2: para pasar de v0.2 debug a v0.3 release hay que desinstalar la app vieja e instalar el APK release una vez. A partir de ahí las actualizaciones desde la app conservan los datos.
- El paquete antiguo `com.mythosmaxims.monitor` no se actualiza con este proyecto.
