# Controlithos

Monitor autoalojado de servidores Linux con app Android propia. El servidor recolecta métricas de CPU, memoria, disco, E/S, temperatura, ventilador, batería y consumo, las guarda con retención configurable y las expone por HTTPS privado usando Tailscale; la app las muestra en vivo, conserva historial, dibuja gráficas expandidas, envía alertas nativas y se actualiza desde GitHub Releases.

## Funciones

- **Servidor de métricas en Go** sin dependencias externas: API con token, SSE en vivo, historial agregado con huecos marcados, picos de la ventana configurable, alertas con histéresis/recordatorios/horas de silencio, watchdog de colector caído, recarga de config con `SIGHUP` y resumen de pico. Incluye ingesta autenticada de eventos de seguridad externos (`POST /api/v1/alerts/security`, p. ej. AIDE) que se notifican por SSE/push.
- **Colector ligero en Python**: escribe JSONL cada 60 s en reposo y cada 10 s en la ventana pico (por defecto 02:50–03:50). Retención por defecto: 35 días. Autodetecta discos NVMe/virtio/LVM, vigila varios montajes, red, swap, carga, uptime/reinicios, unidades systemd fallidas y un contenedor/servicio opcional (incluidos OOM kills).
- **App Android** en Kotlin + Jetpack Compose:
  - perfiles múltiples por servidor en SQLite local, editables (nombre, URL, token y GIF) sin borrar el perfil;
  - tokens cifrados con AES-256-GCM y clave aleatoria de AndroidKeyStore;
  - avatar GIF local por servidor;
  - widgets de pantalla de inicio asignados a un servidor: **ancho completo** (GIF, CPU, RAM, disco, red y temperatura) y **cuadrado** 3×2 (GIF a la izquierda y CPU/RAM a la derecha), con animación del GIF por fotogramas y refresco periódico;
  - dashboard en vivo, sensores, procesos top, historial y gráficas expandibles (CPU, temperatura, RAM, disco, RAPL, red, swap y errores de API);
  - tres temas: **Abismo** (predeterminado), **Cristal** (cristal líquido flotante) y **Aero** (Frutiger Aero);
  - alertas nativas en segundo plano sin servicios de terceros, con aviso local si se pierde la conexión;
  - actualizaciones integradas desde GitHub Releases.

## Arquitectura

```
Servidor Linux
  mythos-monitor.py  ->  /var/log/mythos-monitor/metrics-YYYY-MM-DD.jsonl
  mythos-api (Go)    ->  lee JSONL + muestrea en vivo, evalúa alertas
                         127.0.0.1:8787  <-  tailscale serve (HTTPS, solo tailnet)
                                                ^
Android (Controlithos)  -- HTTPS + token ------+
  SSE en vivo / historial / picos / alertas / stream de alertas
```

## Inicio rápido

### 1. Clonar el repositorio en el servidor

Clona el repo directamente en el servidor donde correrá el monitoreo; ahí se configuran los servicios y la red (Tailscale):

```bash
git clone https://github.com/Alejandro-ZetaZeta/Controlithos.git
cd Controlithos
```

En el servidor hacen falta Python 3 (colector), Go 1.22+ (o compilar el binario en tu equipo y copiarlo) y, para la red privada, Tailscale. La guía paso a paso está en [docs/SERVIDOR.md](docs/SERVIDOR.md).

Resumen del servidor:

```bash
# Colector
sudo install -m 0755 tools/mythos-monitor.py /usr/local/sbin/mythos-monitor.py
sudo install -d -m 0755 /var/log/mythos-monitor
# API
cd server/mythos-api
CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /tmp/mythos-api .
sudo install -m 0755 /tmp/mythos-api /usr/local/sbin/mythos-api
```

Copia las unidades de `tools/` a `/etc/systemd/system/`, crea `/etc/mythos-api/config.json` a partir de `server/mythos-api/config.example.json` con un token largo y aleatorio, y activa los servicios. Después publica la API solo en tu tailnet:

```bash
sudo tailscale serve --bg --https=8443 http://127.0.0.1:8787
```

El puerto `8787` queda escuchando solo en `127.0.0.1`; Tailscale termina el HTTPS y solo los dispositivos de tu tailnet pueden entrar. No se necesita abrir puertos en el router ni exponer la API a Internet.

### 2. App Android

- Instala la última release desde [GitHub Releases](https://github.com/Alejandro-ZetaZeta/Controlithos/releases) o compila con `android/gradlew assembleDebug` / `assembleRelease`.
- En **Ajustes → Actualizaciones** la app consulta la última release y descarga e instala el APK (Android pedirá permitir instalar apps desconocidas la primera vez).
- En la app: **Añadir servidor** → URL `https://<tu-servidor>.<tu-tailnet>.ts.net:8443` y el token del servidor.
- Instala Tailscale en el teléfono con la misma cuenta para llegar al servidor desde fuera de casa.

Compilar la app:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
cd android
.\gradlew.bat assembleRelease
```

Requiere Android SDK (compileSdk 37). La build release se firma con `android/keystore.properties` o con las variables `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD`.

## Temas

- **Abismo**: petróleo profundo, serif en títulos y datos en monoespaciada (predeterminado).
- **Cristal**: fondo pastel con orbes suaves, tarjetas flotantes redondeadas de cristal translúcido y sombras; azul iOS.
- **Aero**: cielo brillante con nubes, burbujas y colina aqua; paneles con brillo superior y borde blanco.

El tema se cambia en **Ajustes → Tema de la app** y se guarda en SQLite.

### Vista previa

| Abismo (predeterminado) | Cristal | Aero |
|---|---|---|
| ![Abismo](docs/screenshots/tema-abismo.jpg) | ![Cristal](docs/screenshots/tema-cristal.jpg) | ![Aero](docs/screenshots/tema-aero.jpg) |

![Gráfica expandida](docs/screenshots/grafica-expandida.jpg)

Las capturas se tomaron con datos de demostración desde el emulador de Android.

## Publicar una release (tags)

El workflow [`.github/workflows/release.yml`](.github/workflows/release.yml) se dispara al subir cambios a `main` o un tag `v*`.

### Cambios pequeños / hotfix (tercer dígito): automático

Al hacer push a `main` con cambios dentro de `android/`:

1. Detecta que `versionName` coincide con el último tag `vX.Y.Z` y que hay cambios Android desde ese tag.
2. Sube el tercer dígito y `versionCode` en `android/app/build.gradle.kts`, hace commit como `github-actions[bot]` y crea el tag `vX.Y.(Z+1)`.
3. En el mismo run valida el tag contra `versionName`, firma el APK release con el keystore de GitHub, verifica la firma y publica el GitHub Release con el APK adjunto.

No edites `versionName`/`versionCode` a mano para un parche; el workflow lo hace solo. Los cambios solo del servidor, docs o README no disparan release.

### Dígito medio o mayor: manual

Para un cambio de versión `X.Y.0` / `X.0.0` hay que hacer el bump y el tag a mano (el workflow no autoincrementa si `versionName` no coincide con el último tag):

1. Edita `versionName` (por ejemplo `"0.7.0"`) y `versionCode` en `android/app/build.gradle.kts`.
2. Haz commit y push a `main`.
3. Crea y pushea el tag manualmente:

```bash
git tag v0.7.0
git push origin v0.7.0
```

El push del tag dispara la validación, firma y publicación del APK. Si editas `versionName` manualmente para un parche (tercer dígito), también se trata como manual: el workflow espera que pushees el tag explícito.

### Secretos

Secretos necesarios en GitHub (`Settings → Secrets and variables → Actions`):

| Secreto | Contenido |
|---|---|
| `KEYSTORE_BASE64` | Archivo `.jks` de release en base64 |
| `KEYSTORE_PASSWORD` | Contraseña del keystore |
| `KEY_ALIAS` | Alias de la clave de firma |
| `KEY_PASSWORD` | Contraseña de la clave |

El workflow usa `GITHUB_TOKEN` con `contents: write` para commitear el bump de parche y pushear el tag; el push hecho con ese token no vuelve a disparar otro workflow.

El repositorio debe ser público para que la app consulte `releases/latest` sin token. La primera instalación de una build release debe hacerse manualmente si venías de una build debug (firma distinta); las siguientes actualizaciones desde la app conservan los datos.

## Documentación

- [docs/SERVIDOR.md](docs/SERVIDOR.md): instalación del colector y API en el servidor, systemd, Tailscale, firewall y verificación.
- [docs/CONFIGURACION.md](docs/CONFIGURACION.md): intervalos, retención, ventana pico (activar/desactivar/ajustar), integración con servicios de interés, alertas, notificaciones nativas, almacenamiento local y temas.
- [docs/ANDROID.md](docs/ANDROID.md): estructura de la app, temas, actualizaciones, compilación y firma.

## Datos en el teléfono

- **SQLite** (`controlithos.db`): perfiles de servidores y ajustes (tema).
- **SharedPreferences de widgets** (`controlithos_widgets`): servidor asignado a cada widget y última muestra cacheada para pintar el widget al instante.
- **AndroidKeyStore**: clave AES-256 aleatoria para cifrar los tokens; no hay contraseñas fijas en el código.
- **Archivos privados**: GIFs de perfil.
- El historial y las alertas viven en el servidor.

## Licencia y atribución

Distribuido bajo **Apache License 2.0** (ver [LICENSE](LICENSE)). Puedes usar, modificar y redistribuir el código libremente, pero si haces un fork o publicas una versión modificada debes conservar la licencia y el archivo [NOTICE](NOTICE) con el crédito al autor original:

**Controlithos — Copyright 2026 Alejandro-ZetaZeta**  
https://github.com/Alejandro-ZetaZeta/Controlithos
