# Configuración e integraciones

## Colector (`mythos-monitor.py`)

Variables de entorno disponibles (se pueden poner en un drop-in de systemd o exportar antes de ejecutar):

| Variable | Por defecto | Descripción |
|---|---:|---|
| `CONTROLITHOS_LOG_DIR` | `/var/log/mythos-monitor` | Directorio de los JSONL |
| `CONTROLITHOS_IDLE_INTERVAL` | `60` | Segundos entre muestras fuera de la ventana pico |
| `CONTROLITHOS_PEAK_INTERVAL` | `10` | Segundos entre muestras dentro de la ventana pico |
| `CONTROLITHOS_PEAK_START` | `02:50` | Inicio de la ventana pico (`HH:MM`, hora local) |
| `CONTROLITHOS_PEAK_END` | `03:50` | Fin de la ventana pico (`HH:MM`, hora local) |
| `CONTROLITHOS_RETENTION_DAYS` | `35` | Días que se conservan los JSONL |
| `CONTROLITHOS_DISK_DEVICE` | autodetección | Dispositivo de bloque para E/S (por ejemplo `nvme0n1`). Si se omite se deduce del montaje `/` y, si falla, se elige el primer disco físico |
| `CONTROLITHOS_DISK_MOUNTS` | `/` | Puntos de montaje separados por comas para vigilar espacio (`/,/var,/home`). El campo raíz sigue disponible para gráficas |
| `CONTROLITHOS_SERVICE_PROCESS` | `backend.app.main:app` | Fragmento del comando del proceso/contenedor del servicio de interés. Cadena vacía para desactivar la integración |
| `CONTROLITHOS_SERVICE_ENDPOINTS` | lista interna | Rutas de API separadas por comas que se contarán como `predict` (opcional) |

El colector aísla cada métrica: si falla la lectura de disco, red, sensores o energía, la muestra se guarda igualmente con el resto de datos. Además de CPU, RAM, swap, carga, disco, RAPL, sensores y batería (autodetectando `AC/ACAD/ADP1` y `BAT0/BAT1`), registra `net_rx_mbps`/`net_tx_mbps` y errores/drops de red, `uptime_s`, `boot_id`, `filesystems` (espacio por montaje), `systemd_failed_units` (vía `systemctl --failed`) y `top_cpu`/`top_mem`.

### Horas pico: guardar o no

La **ventana pico** hace que el colector pase de 60 s a 10 s de muestreo en un horario concreto para no perder detalles de tareas cortas (backups, exportaciones, cron de madrugada). El API calcula el resumen del pico con esa misma ventana.

- **Quieres guardar horas pico** (recomendado si tienes cron/backups): define en el colector `CONTROLITHOS_PEAK_START`/`CONTROLITHOS_PEAK_END` y en `/etc/mythos-api/config.json` `peak_start`, `peak_end` y `peak_enabled: true` con los mismos valores. El resumen se enviará al terminar la ventana.
- **No quieres horas pico**: pon `CONTROLITHOS_PEAK_START` igual a `CONTROLITHOS_PEAK_END` en el colector y `"peak_enabled": false` en el API. El colector muestreará siempre al intervalo de reposo y no se generará el resumen de pico.

La retención se controla con `CONTROLITHOS_RETENTION_DAYS`; el API solo informa el valor declarado en `retention_days` de su configuración. Mantén ambos coherentes.

### Integración con un servicio de interés

El colector incluye una integración opcional para observar un servicio que corre en un contenedor Docker dentro del mismo servidor:

1. Busca un proceso cuyo comando contenga `CONTROLITHOS_SERVICE_PROCESS` (por defecto `backend.app.main:app`, típico de un backend FastAPI/uvicorn).
2. Localiza su cgroup de Docker y registra:
   - memoria del cgroup (`mem_mb`, `mem_peak_mb`, `mem_limit_mb`), OOM kills del intervalo (`oom_kills`) y CPU del cgroup,
   - lectura/escritura del cgroup,
   - conteo de peticiones desde el log JSON de Docker, separando endpoints del servicio, healthchecks y escaneos.
3. Expone esos datos en el JSONL bajo `service` y `api` y la app los muestra como **Contenedor** y **API del servicio** (los JSONL antiguos con la clave anterior siguen siendo compatibles).

Para conectar tu propio servicio:

- Si tu proceso se llama distinto, exporta `CONTROLITHOS_SERVICE_PROCESS=<fragmento-del-comando>` en el colector.
- Si tu API usa otras rutas, exporta `CONTROLITHOS_SERVICE_ENDPOINTS=/ruta1,/ruta2` o edita `API_ENDPOINTS` en `tools/mythos-monitor.py` si necesitas otra lógica de clasificación.
- Si no tienes un servicio contenerizado de interés, pon `CONTROLITHOS_SERVICE_PROCESS=` (vacío): el monitor sigue funcionando y esos contadores quedan en cero.
- El colector solo lee logs y cgroups; no modifica ni reinicia tu servicio.

## API (`/etc/mythos-api/config.json`)

```json
{
  "listen": "127.0.0.1:8787",
  "token": "...",
  "log_dir": "/var/log/mythos-monitor",
  "state_dir": "/var/lib/mythos-api",
  "server_name": "Mi servidor",
  "server_id": "mi-servidor",
  "retention_days": 35,
  "peak_enabled": true,
  "peak_start": "02:50",
  "peak_end": "03:50",
  "disk_mounts": ["/"],
  "alerts": {
    "enabled": true,
    "temp_high_c": 85,
    "cpu_high_pct": 90,
    "mem_high_pct": 88,
    "swap_high_pct": 80,
    "load_high_per_cpu": 2.0,
    "iowait_high_pct": 25,
    "disk_used_pct": 90,
    "disk_free_min_gb": 5,
    "disk_util_high_pct": 95,
    "fan_min_rpm": 0,
    "battery_low_pct": 20,
    "api_4xx_max": 10,
    "cooldown_minutes": 30,
    "notify_resolve": true,
    "peak_summary": true,
    "sustained_samples": 1,
    "stale_minutes": 5,
    "quiet_start": "23:00",
    "quiet_end": "08:00",
    "quiet_allow_critical": true
  }
}
```

`disk_mounts` solo afecta a los discos que muestra el `/api/v1/live`; los montajes del colector se configuran con `CONTROLITHOS_DISK_MOUNTS`. El campo `0` desactiva un umbral numérico (`fan_min_rpm`, `api_4xx_max`, `stale_minutes`, etc.).

### Alertas

Las alertas se evalúan **en el servidor** por cada muestra nueva. Sobreviven aunque la app esté cerrada: se guardan en `/var/lib/mythos-api/alerts.jsonl` (con rotación a 1 MB conservando los últimos 100 eventos) y se emiten en vivo por `/api/v1/alerts/stream` (SSE).

| Alerta | Condición por defecto | Campo |
|---|---|---|
| Temperatura | cualquier sensor ≥ 85 °C | `temp_high_c` |
| CPU | uso ≥ 90 % | `cpu_high_pct` |
| Memoria | uso ≥ 88 % | `mem_high_pct` |
| Swap | uso ≥ 80 % | `swap_high_pct` |
| Carga | load1 ≥ 2 × CPU | `load_high_per_cpu` |
| iowait | ≥ 25 % | `iowait_high_pct` |
| Disco usado / libre | ≥ 90 % / ≤ 5 GB en cada montaje | `disk_used_pct`, `disk_free_min_gb` |
| Disco saturado | utilización ≥ 95 % | `disk_util_high_pct` |
| Ventilador | rpm < umbral (0 = desactivado) | `fan_min_rpm` |
| Batería / AC | ≤ 20 % o AC desconectado | `battery_low_pct` |
| OOM contenedor | cualquier OOM kill en el intervalo | fijo |
| API del servicio | cualquier 5xx o ≥ 10 4xx en el intervalo | `api_4xx_max` |
| Monitor sin datos | sin muestras durante 5 min | `stale_minutes` |
| Servicios systemd | cualquier unidad en estado failed | fijo |
| Reinicio | cambia `boot_id` | evento informativo |

Opciones: `enabled`, `cooldown_minutes` (evita repetir notificaciones y también marca el intervalo de recordatorio mientras la alerta sigue activa), `sustained_samples` (cuántas muestras consecutivas debe cumplirse una condición antes de activarla; 1 = inmediata), `notify_resolve` (aviso al normalizarse), `peak_summary` (resumen al terminar la ventana pico) y `stale_minutes` (watchdog de datos; 0 lo desactiva).

**Horas de silencio**: `quiet_start` y `quiet_end` (por defecto `23:00`–`08:00`, admiten cruce de medianoche; vacías o iguales las desactivan). Durante la ventana no se envían notificaciones push/SSE de severidad `info` o `warning` (el resumen de pico incluido); los eventos se siguen guardando en el historial y las alertas `critical` siguen notificando si `quiet_allow_critical` es `true`. Si una alerta warning sigue activa al terminar la ventana, se notifica una vez al salir.

**Recarga sin reiniciar**: edita `/etc/mythos-api/config.json` y ejecuta `sudo systemctl reload mythos-api` (o `sudo kill -HUP <pid>`). Se recargan umbrales, horas de silencio, ventana pico, token, nombre y retención. Cambios en `listen`, `log_dir` o `state_dir` siguen requiriendo `systemctl restart mythos-api`; el colector Python mantiene sus variables de entorno hasta reiniciar `mythos-monitor`.

El resumen de pico incluye CPU promedio/máxima, escritura/lectura máxima, uso de disco, RAPL máximo, memoria máxima, red máxima, temperatura máxima y contadores de la API del servicio (predict, 4xx, 5xx, health y scans). Su texto usa la ventana `peak_start`/`peak_end` configurada.

`GET /api/v1/status` incluye un objeto `monitor` con `last_ts`, `age_seconds`, `stale` y `stale_minutes`. La app muestra un aviso si el colector deja de enviar muestras y, si se pierde la conexión con el servidor más de 2 min, `AlertService` la notifica localmente en el teléfono.

### Endpoints principales

| Ruta | Uso |
|---|---|
| `GET /api/v1/health` | Salud sin token |
| `GET /api/v1/info` | Identidad/capacidades del servidor |
| `GET /api/v1/status` | Última muestra, alertas activas, eventos recientes y salud del monitor |
| `GET /api/v1/live` | SSE con muestra cada 2 s mientras haya clientes (incluye red, uptime, disco y ventana pico configurada) |
| `GET /api/v1/history?range=1h\|6h\|24h\|7d\|30d` | Series agregadas con bloques contiguos; los bloques sin datos llevan `gap: true` (incluye swap, carga, red y errores 4xx/5xx) |
| `GET /api/v1/peaks?date=YYYY-MM-DD` | Resumen de la ventana pico |
| `GET /api/v1/alerts?limit=50` | Alertas y eventos |
| `GET /api/v1/alerts/stream` | SSE de alertas en vivo para la app |
| `POST /api/v1/alerts/security` | Ingesta de eventos de seguridad externos (p. ej. AIDE): `{"key":"aide","severity":"critical","title":"...","message":"..."}`; se guardan como `type: "security"`, se emiten por SSE y push, y no se silencian en horas de silencio |

Todas excepto `/health` requieren `Authorization: Bearer <token>`.

## App Android

- **Almacenamiento**: SQLite `controlithos.db` con tablas `profiles` y `settings`; los tokens se cifran con AES-256-GCM usando una clave aleatoria de AndroidKeyStore; los GIFs se guardan en `filesDir/avatars`.
- **Alertas nativas**: `AlertService` mantiene una conexión SSE por perfil en un servicio en primer plano y muestra notificaciones propias de Android. No depende de ntfy ni Firebase. Requiere Tailscale activo, permiso de notificaciones y, recomendablemente, desactivar la optimización de batería para la app.
- **Actualizaciones**: consulta `https://api.github.com/repos/Alejandro-ZetaZeta/Controlithos/releases/latest`, descarga el APK del release y abre el instalador del sistema.
- **Temas**: Abismo, Cristal y Aero; se guardan en la tabla `settings` y se aplican al instante.
- **Historial**: no se almacena localmente; se consulta al servidor. Las gráficas se pueden expandir individualmente desde el dashboard (CPU, temperatura, RAM, disco, RAPL, red, swap y errores de API) y dejan sin conectar los huecos sin muestras. También muestra procesos top CPU/memoria de la última muestra del colector y un resumen de unidades systemd fallidas en la tarjeta Systemd. La tarjeta Alertas muestra como máximo los 2 últimos eventos.
- **Avisos de conexión**: si un servidor no responde durante 2 minutos, la app muestra una notificación local persistente que se limpia al reconectar.
