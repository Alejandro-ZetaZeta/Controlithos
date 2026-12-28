# Instalación en el servidor

Guía para desplegar Controlithos en un servidor Linux con systemd. Los nombres internos de los archivos (`mythos-*`) se mantienen por compatibilidad con instalaciones existentes.

## 1. Clonar y preparar

```bash
sudo git clone https://github.com/Alejandro-ZetaZeta/Controlithos.git /opt/controlithos
cd /opt/controlithos
```

Requisitos:

- Python 3.10+ para el colector (solo biblioteca estándar).
- Go 1.22+ si compilas el API en el servidor, o copia el binario ya compilado.
- Docker solo si vas a usar la integración opcional con un contenedor de servicio.
- Tailscale para publicar el API de forma privada por HTTPS.

## 2. Colector de métricas

```bash
sudo install -m 0755 tools/mythos-monitor.py /usr/local/sbin/mythos-monitor.py
sudo install -d -m 0755 /var/log/mythos-monitor
```

Instala la unidad y opcionalmente un archivo de entorno para ajustar intervalos, retención y ventana pico:

```bash
sudo install -m 0644 tools/mythos-monitor.service /etc/systemd/system/mythos-monitor.service
sudo systemctl edit mythos-monitor.service
```

En el editor añade, por ejemplo:

```ini
[Service]
Environment=CONTROLITHOS_IDLE_INTERVAL=60
Environment=CONTROLITHOS_PEAK_INTERVAL=10
Environment=CONTROLITHOS_PEAK_START=02:50
Environment=CONTROLITHOS_PEAK_END=03:50
Environment=CONTROLITHOS_RETENTION_DAYS=35
Environment=CONTROLITHOS_DISK_MOUNTS=/
Environment=CONTROLITHOS_SERVICE_PROCESS=backend.app.main:app
```

`CONTROLITHOS_DISK_DEVICE` es opcional: por defecto el colector detecta el disco raíz (`nvme0n1`, `sda`, `vda`, `dm-0`, etc.) a partir de `/proc/self/mountinfo`. Si tu servidor tiene varios sistemas de archivos, separa los montajes con comas en `CONTROLITHOS_DISK_MOUNTS=/,/var,/home`.

Activa el servicio:

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now mythos-monitor
journalctl -u mythos-monitor -n 20 --no-pager
```

El colector escribe en `/var/log/mythos-monitor/metrics-YYYY-MM-DD.jsonl`. A partir de la primera muestra debe aparecer el archivo con CPU, RAM, disco, E/S, temperaturas y ventilador.

## 3. API y alertas en Go

Compila el binario (puedes hacerlo en el servidor o en tu equipo con `GOOS=linux GOARCH=amd64`):

```bash
cd /opt/controlithos/server/mythos-api
CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /tmp/mythos-api .
sudo install -m 0755 /tmp/mythos-api /usr/local/sbin/mythos-api
```

Crea el directorio de estado y la configuración:

```bash
sudo install -d -m 0750 /etc/mythos-api /var/lib/mythos-api
sudo cp /opt/controlithos/server/mythos-api/config.example.json /etc/mythos-api/config.json
TOKEN=$(python3 -c 'import secrets; print(secrets.token_urlsafe(32))')
sudo sed -i "s/REEMPLAZAR_CON_TOKEN_LARGO/$TOKEN/" /etc/mythos-api/config.json
sudo chown root:root /etc/mythos-api/config.json
sudo chmod 600 /etc/mythos-api/config.json
```

Edita `server_name`, `server_id` y los umbrales/ventana pico si lo necesitas (ver [CONFIGURACION.md](CONFIGURACION.md)). Tras cambios en `config.json` puedes aplicar umbrales, horas de silencio, ventana pico y token con `sudo systemctl reload mythos-api` (la unidad incluye `ExecReload`); `listen`, `log_dir` y `state_dir` requieren reinicio. Instala y activa la unidad:

```bash
sudo install -m 0644 /opt/controlithos/tools/mythos-api.service /etc/systemd/system/mythos-api.service
sudo systemctl daemon-reload
sudo systemctl enable --now mythos-api
systemctl status mythos-api --no-pager
curl -s http://127.0.0.1:8787/api/v1/health
```

El API escucha únicamente en `127.0.0.1:8787`. El token se lee con:

```bash
sudo python3 -c 'import json; print(json.load(open("/etc/mythos-api/config.json"))["token"])'
```

## 4. Red privada con Tailscale

Instala Tailscale en el servidor, inicia sesión y comprueba que el nodo aparece en tu tailnet:

```bash
tailscale status
```

Publica el API solo dentro de tu tailnet (no uses Funnel para las métricas):

```bash
sudo tailscale serve --bg --https=8443 http://127.0.0.1:8787
tailscale serve status
```

Debe aparecer algo como:

```
https://<servidor>.<tailnet>.ts.net:8443 (tailnet only)
|-- / proxy http://127.0.0.1:8787
```

Verifica desde el servidor:

```bash
curl -s https://<servidor>.<tailnet>.ts.net:8443/api/v1/health
```

No hace falta abrir el puerto 8787 ni el 8443 en el firewall del router; Tailscale gestiona el túnel saliente y el certificado TLS. Si usas `ufw`, basta con permitir SSH y Tailscale según tu configuración habitual.

Opciones útiles:

- Para dejar de publicar el API: `sudo tailscale serve --https=8443 off`.
- Otro puerto HTTPS: `--https=9443` (recuerda usarlo también en la app).
- Si tu servidor tiene IP fija en la LAN y solo lo usarás desde casa, puedes omitir Tailscale y usar un reverse proxy HTTPS propio; la app exige `https://` y nunca usa HTTP en claro.

## 5. Conectar la app

1. Instala Tailscale en el Android y entra con la misma cuenta del tailnet.
2. En Controlithos pulsa **Añadir servidor**.
3. URL: `https://<servidor>.<tailnet>.ts.net:8443`.
4. Token: el valor de `/etc/mythos-api/config.json`.
5. Opcional: elige un GIF para el perfil y pulsa **Probar** antes de guardar.

La app abre `/api/v1/live` por SSE mientras está visible y registra el servicio de alertas para recibir eventos en segundo plano. Para que Android no lo suspenda, concede notificaciones y desactiva la optimización de batería para Controlithos.

## 6. Diagnóstico rápido

```bash
systemctl status mythos-monitor mythos-api --no-pager
journalctl -u mythos-api -n 30 --no-pager
ls -lh /var/log/mythos-monitor/
curl -s -H "Authorization: Bearer $TOKEN" https://<servidor>.<tailnet>.ts.net:8443/api/v1/info
```

Si `/api/v1/info` responde 401, revisa `Authorization: Bearer <token>`. Si no responde, revisa `systemctl status mythos-api` y `tailscale serve status`.

## 7. Ritmo de muestreo y ventana pico

Por defecto el colector guarda una muestra cada 60 s y cambia a cada 10 s en la ventana `02:50–03:50`, pensada para observar tareas programadas de madrugada (por ejemplo backups). Todo es configurable; consulta [CONFIGURACION.md](CONFIGURACION.md) para ajustar la ventana, desactivarla o moverla a la hora de tus tareas.

## 8. Desinstalar

```bash
sudo systemctl disable --now mythos-monitor mythos-api
sudo rm -f /etc/systemd/system/mythos-monitor.service /etc/systemd/system/mythos-api.service
sudo rm -rf /etc/mythos-api /var/lib/mythos-api
# Los logs y el binario se pueden conservar o borrar:
# sudo rm -rf /var/log/mythos-monitor /usr/local/sbin/mythos-monitor.py /usr/local/sbin/mythos-api
```
