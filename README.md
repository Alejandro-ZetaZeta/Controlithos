# Controlithos

Monitor y alertas autoalojadas para un servidor Linux (pensado para Dell Latitude 3440 / Debian 13) con app Android propia.

## Componentes

- `server/mythos-api/`: API en Go (sin dependencias externas) con auth por token, SSE en vivo, historial agregado, picos del backup, motor de alertas y stream de alertas.
- `tools/mythos-monitor.py`: colector ligero que escribe JSONL cada 60 s en reposo y cada 10 s en la ventana pico 02:50–03:50. Retención 35 días. Incluye CPU, RAM, disco, I/O, RAPL, batería/AC, temperaturas, ventilador y contadores de la API de Beto.
- `tools/mythos-api.service`, `tools/mythos-monitor.service`, `tools/mythos-backlight-off.service`: unidades systemd.
- `tools/mythos-report.py`: resumen de reposo vs pico desde los JSONL.
- `android/`: app Kotlin + Jetpack Compose (paquete `com.controlithos.app`):
  - perfiles múltiples por servidor con avatar GIF local;
  - dashboard en vivo por SSE, sensores, historial y pico de las 03:00;
  - alertas nativas mediante `AlertService` en primer plano conectado a `/api/v1/alerts/stream` (sin ntfy ni UnifiedPush);
  - token cifrado con AES-256-GCM y clave aleatoria de AndroidKeyStore.

## Servidor

El API escucha solo en `127.0.0.1:8787` y se publica en el tailnet con:

```bash
sudo tailscale serve --bg --https=8443 http://127.0.0.1:8787
```

El token está en `/etc/mythos-api/config.json` (root, 0600). No se versiona.

Umbrales de alerta configurables en ese archivo: temperatura, CPU, RAM, disco usado/libre y respuestas 5xx de Beto. El resumen del pico de las 03:00 se emite a las 03:50.

## Android

Compilar APK debug:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
cd android
.\gradlew.bat assembleDebug
```

Requiere Android SDK (compileSdk 37) y `local.properties` local, que está ignorado por git.

La app usa exclusivamente HTTPS dentro de Tailscale (`https://<servidor>.<tailnet>.ts.net:8443`). Para alertas en segundo plano hay que permitir notificaciones y desactivar la optimización de batería para Controlithos.

## Notas

- v0.2 usa paquete nuevo `com.controlithos.app`; no actualiza la vieja app `com.mythosmaxims.monitor`: hay que desinstalar la antigua y reconectar el servidor.
- Los datos de la app en el teléfono no usan SQLite: perfiles/ajustes en SharedPreferences, tokens cifrados con AndroidKeyStore y GIFs en archivos privados. El historial se consulta al servidor.
