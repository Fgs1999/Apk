# Instalación y prueba en HONOR X5c (NLA-LX3)

Guía paso a paso para instalar los APK publicados y probar el payload de
Microdroid en el teléfono objetivo. Todo se hace con **ADB normal (UID 2000, sin
root)**. No se modifican particiones, SELinux ni el APEX del sistema.

Dispositivo de referencia:

- HONOR X5c, modelo **NLA-LX3**, Android 15, MagicOS 9, kernel 6.6.118, ARM64.
- SoC MediaTek MT6768, hypervisor **GenieZone** (`/dev/gzvm`,
  `ro.boot.hypervisor.vm.supported=1`, sin `/dev/kvm`, sin VFIO).
- APEX `com.android.virt` con Microdroid y característica
  `android.software.virtualization_framework`.

---

## 0. Descargar los archivos

Opción A: GitHub → **Actions** → run más reciente → artifact
`microdroid-linux-lab-0.1.0...` (contiene los APK, `SHA256SUMS.txt`,
`BUILD-INFO.txt`, `vm_config.json`, scripts `adb-*.sh` y esta guía).

Opción B: GitHub → **Releases** → etiqueta experimental `v*` → Assets.

Coloca en una carpeta local, por ejemplo `Microdroid-Linux-Lab/dist/`:

```
Microdroid-Linux-Lab.apk     <- APP HOST (para instalar en Android)
Microdroid-Payload.apk       <- PAYLOAD para Microdroid (NO se instala)
vm_config.json
SHA256SUMS.txt
BUILD-INFO.txt
```

Y los scripts ADB en `Microdroid-Linux-Lab/scripts/`.

Comprobar los hashes (opcional, recomendado):

```bash
cd Microdroid-Linux-Lab/dist
sha256sum -c SHA256SUMS.txt
```

> **No confundir**: `Microdroid-Linux-Lab.apk` se instala con `adb install`.
> `Microdroid-Payload.apk` se pasa a `vm run-app`; no se instala.

---

## 1. Preparar el teléfono

1. Ajustes → Información del teléfono → pulsar 7 veces en "Número de compilación"
   para activar Opciones de desarrollador.
2. Opciones de desarrollador → activar **Depuración USB**.
3. Conectar por USB al PC y aceptar "Permitir depuración USB".
4. Comprobar desde el PC:

```bash
adb devices
# debe mostrar: <serial>    device
```

---

## 2. Diagnóstico previo (solo lectura)

```bash
bash scripts/adb-preflight.sh
```

Guarda `dist/preflight.txt` y muestra: propiedades del dispositivo, `/dev/gzvm`,
`/dev/kvm`, APEX `com.android.virt`, `vm info`, `vm list` y la ayuda real de
`vm run-app` / `vm create-idsig`. Revisa que aparezca:

- `ro.boot.hypervisor.vm.supported` = `1`
- `/dev/gzvm` presente
- `vm info`: "Only non-protected VMs are supported", `/dev/kvm does not exist`
- `vm help` con los subcomandos `run-app`, `create-idsig`, `list`, `info`

Si tu firmware muestra una ayuda distinta, guárdala: `scripts/adb-run.sh` se
adapta a los flags que aparezcan en ella.

---

## 3. Instalar la app host

```bash
bash scripts/adb-install.sh
```

Equivale a:

```bash
adb install -r dist/Microdroid-Linux-Lab.apk
adb shell mkdir -p /sdcard/Android/data/com.microlinux.avflab/files/{payload,logs,scripts}
adb push dist/Microdroid-Payload.apk /sdcard/Android/data/com.microlinux.avflab/files/payload/
adb push scripts/adb-*.sh /sdcard/Android/data/com.microlinux.avflab/files/scripts/
```

Abre **Microdroid Linux Lab** en el teléfono:

- **Dashboard**: estado de AVF, hypervisor, `/dev/gzvm`, arquitectura, Microdroid,
  APEX, RAM y almacenamiento `/data`.
- **VM**: pulsa **"Preparar archivos"** para extraer `Microdroid-Payload.apk`,
  `vm_config.json` y los scripts a la carpeta de la app
  (`/sdcard/Android/data/com.microlinux.avflab/files/`).

La app no puede ejecutar `/apex/com.android.virt/bin/vm` (UID de app + SELinux),
por eso muestra los comandos ADB listos para copiar.

---

## 4. Preparar el directorio de la VM y generar el IDSIG

```bash
bash scripts/adb-prepare.sh
```

Hace lo siguiente (directorio propio, nunca `/data/local/tmp/microdroid/`):

```bash
adb shell mkdir -p /data/local/tmp/microlinux-lab/logs
adb push dist/Microdroid-Payload.apk /data/local/tmp/microlinux-lab/Microdroid-Payload.apk

# IDSIG: sintaxis Android 15 -> vm create-idsig <apk> <idsig>
adb shell /apex/com.android.virt/bin/vm create-idsig \
  /data/local/tmp/microlinux-lab/Microdroid-Payload.apk \
  /data/local/tmp/microlinux-lab/payload.idsig

adb shell ls -l /data/local/tmp/microlinux-lab
```

Debe aparecer `payload.idsig` (unos pocos KiB).

Si el APK no está en `dist/`, `adb-prepare.sh` usa la copia que la app extrajo
en su carpeta (`/sdcard/Android/data/com.microlinux.avflab/files/payload/`).

---

## 5. Ejecutar la VM

```bash
bash scripts/adb-run.sh
```

El script:

1. re-copia el payload y regenera el IDSIG;
2. lee `vm run-app --help` en el dispositivo;
3. construye y ejecuta (en primer plano):

```bash
adb shell /apex/com.android.virt/bin/vm run-app \
  --name MicrodroidLinuxLab \
  --mem 256 \
  --debug full \
  --log /data/local/tmp/microlinux-lab/logs/vm.log \
  --console /data/local/tmp/microlinux-lab/logs/console.log \
  --config-path assets/vm_config.json \
  /data/local/tmp/microlinux-lab/Microdroid-Payload.apk \
  /data/local/tmp/microlinux-lab/payload.idsig \
  /data/local/tmp/microlinux-lab/instance.img
```

4. si `vm run-app --help` incluye `--instance-id-file`, añade
   `--instance-id-file /data/local/tmp/microlinux-lab/instance_id` antes de las
   rutas;
5. si existe `--payload-binary-name` y no `--config-path`, usa
   `--payload-binary-name microlab_payload.so`;
6. al terminar, copia `vm.log`, `console.log` y la salida a `dist/logs/` y a la
   carpeta de logs de la app.

`instance.img` no se crea a mano: `vm run-app` lo crea (10 MiB, partición
`ANDROID_VM_INSTANCE`) la primera vez.

Variables opcionales:

```bash
LAB_MEM_MB=256 bash scripts/adb-run.sh      # memoria en MiB (128..2048)
LAB_STORAGE_MB=16 bash scripts/adb-run.sh   # activa --storage cifrado de 16 MiB (experimental)
```

### Qué debes ver

En la terminal y en `dist/logs/run-output.log`:

```
payload started
...
payload is ready
Created debuggable VM from ... with CID 2052, state is STARTED.
```

En `dist/logs/vm.log` (logcat del invitado, etiqueta `MICROLAB`):

```
MICROLAB: ========================================
MICROLAB: Microdroid Linux Lab - Microdroid payload 0.1.0-stage1
MICROLAB: architecture: aarch64 (compiled as ARM64)
MICROLAB: guest kernel: Linux 6.6.x aarch64
MICROLAB: payload pid=... uid=... gid=...
MICROLAB: guest memory: total=... KiB available=... KiB free=... KiB
MICROLAB: apk contents path: /mnt/apk
MICROLAB:   entry: lib/
MICROLAB: encrypted storage: not configured (...)
MICROLAB: [module diagnostics] version=1.0.0 status=activo
MICROLAB: [module busybox] version=stage1-probe status=No disponible: BusyBox ARM64 + musl se integra en la fase 2
MICROLAB: payload initialization complete
MICROLAB: payload is ready (AVmPayload_notifyPayloadReady called); waiting for SIGTERM/SIGINT
MICROLAB: heartbeat: payload alive, uptime=30 s, ...
```

El número de CID depende del dispositivo (en la VM de diagnóstico anterior fue
2048; puede variar).

---

## 6. Consultar estado y logs

Desde otra terminal:

```bash
adb shell /apex/com.android.virt/bin/vm list
bash scripts/adb-logs.sh
adb shell cat /data/local/tmp/microlinux-lab/logs/vm.log
adb shell cat /data/local/tmp/microlinux-lab/logs/console.log
```

En la app: **VM** → "Actualizar logs" y **Diagnóstico** → `vm.log`,
`console.log`, registro de errores. La app muestra:

- CID detectado en la salida de `vm run-app` (`with CID NNNN`).
- Payload iniciado / listo / detenido.
- Versión del payload, arquitectura y memoria del invitado.
- Número de latidos (`heartbeat`) registrados.

---

## 7. Detener la VM

```bash
# Opción 1: Ctrl+C en la terminal donde corre scripts/adb-run.sh.
# Opción 2: desde otra terminal:
bash scripts/adb-stop.sh
```

`adb-stop.sh` envía SIGTERM al proceso `vm run-app` propiedad del shell ADB
(Android 15 no tiene subcomando `vm stop`) y muestra `vm list` antes y después.
El payload registra `payload stopped cleanly (exit code 0)`.

---

## 8. Limpieza

```bash
# Detener la VM si sigue activa
bash scripts/adb-stop.sh

# Borrar solo el directorio propio del laboratorio en el dispositivo
adb shell rm -rf /data/local/tmp/microlinux-lab

# Desinstalar la app host (opcional)
adb uninstall com.microlinux.avflab
```

No se toca `/data/local/tmp/microdroid/` ni ningún archivo del sistema.

---

## 9. Si algo falla

- Adjunta `dist/preflight.txt`, `dist/logs/run-output.log`,
  `dist/logs/vm.log` y `dist/logs/console.log` al informe.
- Comprueba la ayuda real: `adb shell /apex/com.android.virt/bin/vm run-app --help`.
- Consulta la tabla de solución de problemas del [README](../README.md#13-solución-de-problemas).

---

## 10. Sonda de fase 2 sin PC (aShell / Shizuku, UID 2000)

La app host incluye la tarjeta "COMANDOS DIRECTOS · aShell / Shizuku (SIN PC)" en
la pestaña VM. Los archivos se copian desde la app con `cp` (no `adb push`):

```sh
DIR=/data/local/tmp/microlinux-lab
APP=/sdcard/Android/data/com.microlinux.avflab/files
mkdir -p $DIR/logs
cp $APP/payload/Microdroid-Payload.apk $DIR/Microdroid-Payload.apk
cp $APP/scripts/microlab-client $DIR/microlab-client
chmod 755 $DIR/microlab-client
[ -s $DIR/instance_id ] || rm -f $DIR/instance_id

/apex/com.android.virt/bin/vm create-idsig $DIR/Microdroid-Payload.apk $DIR/payload.idsig
[ -s $DIR/instance_id ] || rm -f $DIR/instance_id
nohup /apex/com.android.virt/bin/vm run-app --name MicrodroidLinuxLab --mem 256 --debug full   --log $DIR/logs/vm.log --console $DIR/logs/console.log   --storage $DIR/storage.img --storage-size 16777216   --config-path assets/vm_config.json --instance-id-file $DIR/instance_id   $DIR/Microdroid-Payload.apk $DIR/payload.idsig $DIR/instance.img > $DIR/logs/run.log 2>&1 < /dev/null &

# en el mismo aShell, después de unos segundos:
sleep 6
CID=$(grep -o 'with CID [0-9]*' $DIR/logs/run.log | tail -1 | awk '{print $3}')
echo "CID=$CID"
$DIR/microlab-client $CID 5000 -c probe

# copiar los logs a la app (sin adb pull)
cp $DIR/logs/run.log $DIR/logs/vm.log $DIR/logs/console.log $APP/logs/ 2>/dev/null
echo "$CID" > $APP/logs/cid.txt

# parar
pkill -TERM -f 'com.android.virt/bin/vm run-app'
```

Notas:
- `nohup ... &` deja el prompt libre para ejecutar la sonda en el mismo aShell.
- `microlab-client <CID> 5000 -c probe` usa modo no interactivo (sin PTY), envía
  `probe`, hace `shutdown(SHUT_WR)` y muestra la respuesta de la sonda.
- `instance_id` vacío (0 bytes) se borra antes de lanzar porque `run-app` lo lee
  con `read_exact` y rompería si no tiene 64 bytes.
- La sonda escribe en el invitado `probe-state.txt` y `probe-history.log` en el
  almacenamiento cifrado; relanzar la VM con el mismo `--storage` y volver a
  ejecutar `probe` debe mostrar `previous=yes` y un `boot_seq` mayor.
- Modo interactivo completo (raw TTY): `microlab-client <CID> 5000` desde
  `adb shell -t` o Termux+ADB.
