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
| `CONTROLITHOS_SERVICE_PROCESS` | `backend.app.main:app` | Fragmento del comando del proceso/contenedor del servicio de interés. Cadena vacía para desactivar la integración |
| `CONTROLITHOS_SERVICE_ENDPOINTS` | lista interna | Rutas de API separadas por comas que se contarán como `predict` (opcional) |

### Horas pico: guardar o no

La **ventana pico** hace que el colector pase de 60 s a 10 s de muestreo en un horario concreto para no perder detalles de tareas cortas (backups, exportaciones, cron de madrugada). El API calcula el resumen del pico con esa misma ventana.

- **Quieres guardar horas pico** (recomendado si tienes cron/backups): define en el colector `CONTROLITHOS_PEAK_START`/`CONTROLITHOS_PEAK_END` y en `/etc/mythos-api/config.json` `peak_start`, `peak_end` y `peak_enabled: true` con los mismos valores. El resumen se enviará al terminar la ventana.
- **No quieres horas pico**: pon `CONTROLITHOS_PEAK_START` igual a `CONTROLITHOS_PEAK_END` en el colector y `"peak_enabled": false` en el API. El colector muestreará siempre al intervalo de reposo y no se generará el resumen de pico.

La retención se controla con `CONTROLITHOS_RETENTION_DAYS`; el API solo informa el valor declarado en `retention_days` de su configuración. Mantén ambos coherentes.

### Integración con un servicio de interés

El colector incluye una integración opcional para observar un servicio que corre en un contenedor Docker dentro del mismo servidor:

1. Busca un proceso cuyo comando contenga `CONTROLITHOS_SERVICE_PROCESS` (por defecto `backend.app.main:app`, típico de un backend FastAPI/uvicorn).
2. Localiza su cgroup de Docker y registra:
   - memoria del cgroup (`mem_mb`, `mem_peak_mb`),
   - CPU del cgroup,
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
  "alerts": {
    "enabled": true,
    "temp_high_c": 85,
    "cpu_high_pct": 90,
    "mem_high_pct": 88,
    "disk_used_pct": 90,
    "disk_free_min_gb": 5,
    "cooldown_minutes": 30,
    "notify_resolve": true,
    "peak_summary": true
  }
}
```

### Alertas

Las alertas se evalúan **en el servidor** por cada muestra nueva. Sobreviven aunque la app esté cerrada: se guardan en `/var/lib/mythos-api/alerts.jsonl` y se emiten en vivo por `/api/v1/alerts/stream` (SSE).

| Alerta | Condición por defecto | Campo |
|---|---|---|
| Temperatura | cualquier sensor ≥ 85 °C | `temp_high_c` |
| CPU | uso ≥ 90 % | `cpu_high_pct` |
| Memoria | uso ≥ 88 % | `mem_high_pct` |
| Disco usado | uso ≥ 90 % | `disk_used_pct` |
| Disco libre | libres ≤ 5 GB | `disk_free_min_gb` |
| API del servicio | cualquier 5xx en el intervalo | fijo |

Opciones: `enabled`, `cooldown_minutes` (evita repetir notificaciones), `notify_resolve` (aviso al normalizarse) y `peak_summary` (resumen al terminar la ventana pico). Los cambios requieren `systemctl restart mythos-api`.

El resumen de pico incluye CPU promedio/máxima, escritura/lectura máxima, uso de disco, RAPL máximo, memoria máxima, temperatura máxima y contadores de la API del servicio.

### Endpoints principales

| Ruta | Uso |
|---|---|
| `GET /api/v1/health` | Salud sin token |
| `GET /api/v1/info` | Identidad/capacidades del servidor |
| `GET /api/v1/status` | Última muestra, alertas activas y eventos recientes |
| `GET /api/v1/live` | SSE con muestra cada 2 s mientras haya clientes |
| `GET /api/v1/history?range=1h\|6h\|24h\|7d\|30d` | Series agregadas |
| `GET /api/v1/peaks?date=YYYY-MM-DD` | Resumen de la ventana pico |
| `GET /api/v1/alerts?limit=50` | Alertas y eventos |
| `GET /api/v1/alerts/stream` | SSE de alertas en vivo para la app |

Todas excepto `/health` requieren `Authorization: Bearer <token>`.

## App Android

- **Almacenamiento**: SQLite `controlithos.db` con tablas `profiles` y `settings`; los tokens se cifran con AES-256-GCM usando una clave aleatoria de AndroidKeyStore; los GIFs se guardan en `filesDir/avatars`.
- **Alertas nativas**: `AlertService` mantiene una conexión SSE por perfil en un servicio en primer plano y muestra notificaciones propias de Android. No depende de ntfy ni Firebase. Requiere Tailscale activo, permiso de notificaciones y, recomendablemente, desactivar la optimización de batería para la app.
- **Actualizaciones**: consulta `https://api.github.com/repos/Alejandro-ZetaZeta/Controlithos/releases/latest`, descarga el APK del release y abre el instalador del sistema.
- **Temas**: Abismo, Cristal y Aero; se guardan en la tabla `settings` y se aplican al instante.
- **Historial**: no se almacena localmente; se consulta al servidor. Las gráficas se pueden expandir individualmente desde el dashboard.
