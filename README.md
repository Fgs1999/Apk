# Microdroid Linux Lab

Entorno Linux ARM64 experimental que se ejecuta dentro de **Android Virtualization
Framework (AVF) / Microdroid** en el propio teléfono. Incluye una aplicación
Android host, un payload nativo ARM64 para Microdroid y la infraestructura de
compilación y publicación de APK mediante GitHub Actions.

> **Estado: fase 1 (experimental).** Esta versión entrega un **payload de
> diagnóstico ARM64** que arranca dentro de Microdroid, informa del entorno del
> invitado, llama a `AVmPayload_notifyPayloadReady()` y espera una señal de
> terminación. **Todavía no es una VM Debian ni un Linux completo**: no incluye
> shell, ni BusyBox, ni userland musl, ni kernel personalizado. Esas capacidades
> llegan en las fases 2–6.

---

## 1. Estado de esta versión

| Elemento | Estado |
| --- | --- |
| Aplicación host `com.microlinux.avflab` (Kotlin + Jetpack Compose) | Implementada. Compila en local y en GitHub Actions. |
| Payload Microdroid ARM64 (`microlab_payload.so`) | Implementado. Compila con NDK r27c, solo `arm64-v8a`. Exporta `AVmPayload_main`. |
| `Microdroid-Payload.apk` | Generado y verificado (firma v2/v3, `.so` sin comprimir, alineado a 16 KiB). |
| `Microdroid-Linux-Lab.apk` (host) | Generado y firmado. Embebe el APK de payload y los scripts ADB como assets. |
| Comprobaciones ELF y de símbolos en CI | Automatizadas en `scripts/verify-artifacts.sh`. |
| `SHA256SUMS.txt`, `BUILD-INFO.txt`, artifacts y releases | Generados por `.github/workflows/build.yml`. |
| Ejecución física en HONOR X5c (NLA-LX3) | Fase 1 validada. Fase 2 en sonda previa (permisos, vsock, /dev/tty*, --storage). |
| Shell, BusyBox, musl, canal Android↔VM, storage persistente, Debian | **No implementado** (fases 2–6). |

---

## 2. Arquitectura

El proyecto separa tres componentes que no comparten dependencias:

```
+-----------------------------------------------------------------------+
|  A. App host Android  (host-app/, paquete com.microlinux.avflab)      |
|     Kotlin + Jetpack Compose, tema oscuro técnico.                    |
|     - Dashboard: AVF, hypervisor, arquitectura, Microdroid, RAM, /data|
|     - VM Manager: preparar archivos, CID, comandos ADB, logs          |
|     - Linux Environment: estado del payload y de herramientas         |
|     - Diagnostics: hipervisor, APEX, permisos, consola, errores       |
|     No pide root ni permisos peligrosos. No lanza la VM directamente. |
+------------------------------+----------------------------------------+
                               |  ADB (UID 2000, sin root)
                               |  /apex/com.android.virt/bin/vm
                               v
+-----------------------------------------------------------------------+
|  AVF en el dispositivo (Android 15, GenieZone, /dev/gzvm)             |
|    vm create-idsig  ->  payload.idsig                                 |
|    vm run-app       ->  instance.img (10 MiB, se crea si no existe)   |
|                         --config-path assets/vm_config.json            |
+------------------------------+----------------------------------------+
                               |  APK de payload + IDSIG + config
                               v
+-----------------------------------------------------------------------+
|  B. Payload Microdroid (payload/)                                     |
|     C++17 + C, NDK r27c, solo arm64-v8a.                              |
|     Exporta: extern "C" int AVmPayload_main(void)                     |
|     Enlaza contra: stub de libvm_payload (NO se empaqueta) + liblog.  |
|     En tiempo de ejecución usa: libvm_payload.so de la imagen         |
|     Microdroid (vm_payload.h / vm_main.h de AOSP android-15.0.0_r1).  |
+------------------------------+----------------------------------------+
                               |  (fase 2 en adelante)
                               v
+-----------------------------------------------------------------------+
|  C. Userland Linux (pendiente, fases 2–3)                             |
|     BusyBox ARM64, musl, utilidades POSIX, shell, procesos, archivos. |
|     Se enchufa al payload mediante la interfaz modular `PayloadModule`|
|     (payload/src/modules.h). En la fase 1 el módulo `busybox` solo    |
|     detecta si existe un binario utilizable.                          |
+-----------------------------------------------------------------------+
```

Separación de dependencias:

- **Host**: Kotlin, Jetpack Compose, AndroidX, Android SDK 35. No tiene código
  nativo propio.
- **Payload**: solo NDK (bionic `libc`, `libm`, `libdl`, `liblog`, libc++
  estático y el stub de enlace `libvm_payload.so`). No usa Java, AndroidX ni
  APIs del host.
- **Userland** (fase 2+): binarios ARM64 independientes (BusyBox/musl) que se
  empaquetan como assets del APK de payload.

---

## 3. Objetivos por fases

1. **Fase 1 (actual)**: payload ARM64 funcional dentro de Microdroid.
2. **Fase 2**: shell y herramientas BusyBox.
3. **Fase 3**: userland Linux ampliado con musl.
4. **Fase 4**: comunicación bidireccional entre Android y la VM (vsock / binder
   RPC con `AVmPayload_runVsockRpcServer`).
5. **Fase 5**: almacenamiento persistente (`--storage`, `AVmPayload_getEncryptedStoragePath`)
   y administración de procesos.
6. **Fase 6**: estudiar compatibilidad con distribuciones ARM64 como Debian.

---

## 4. Dispositivo objetivo y requisitos

Dispositivo de prueba real:

| Dato | Valor |
| --- | --- |
| Dispositivo | HONOR X5c (modelo NLA-LX3) |
| Sistema | Android 15 / MagicOS 9 |
| Kernel | Android 6.6.118, ARM64 |
| SoC | MediaTek MT6768 |
| Hypervisor | GenieZone (`/dev/gzvm`, sin `/dev/kvm`) |
| Propiedades | `ro.boot.hypervisor.vm.supported=1` |
| AVF | APEX `com.android.virt` con Microdroid; `android.software.virtualization_framework` presente |
| `vm info` | Solo VMs no protegidas, VFIO no soportado, sin dispositivos asignables |
| Acceso | Sin root; ADB shell con UID 2000 |
| Recursos | ~4 GB de RAM, ~26 GB libres en `/data` |

Requisitos para el teléfono:

- AVF habilitado y APEX `com.android.virt` con Microdroid.
- Depuración USB activada y el PC autorizado (`adb get-state` = `device`).
- No se necesita root, ni desbloquear el gestor de arranque, ni modificar
  particiones, SELinux o el APEX.

Requisitos para compilar (local o CI):

- JDK 17 (Temurin).
- Android SDK: `platforms;android-35`, `build-tools;35.0.0`.
- NDK `27.2.12479018` (r27c).
- CMake `3.22.1` (el paquete del SDK incluye Ninja).
- Gradle 8.11.1 (wrapper incluido), Android Gradle Plugin 8.7.3, Kotlin 2.0.21,
  Compose BOM 2024.12.01, `compileSdk = 35`, `minSdk = 29`, `targetSdk = 35`.

---

## 5. Limitaciones conocidas

- **La app host no puede iniciar la VM por sí misma.** `MANAGE_VIRTUAL_MACHINE`
  es un permiso de sistema restringido y `/apex/com.android.virt/bin/vm` no es
  ejecutable desde el UID de una app normal. Por eso la ejecución es **asistida
  por ADB**: la app prepara archivos y muestra comandos verificables; el usuario
  los ejecuta con ADB.
- **Solo VMs no protegidas.** GenieZone en este firmware no ofrece VM protegidas
  y no hay `/dev/kvm`.
- **Sin VFIO, sin dispositivos asignables y sin GPU.** No se intenta asignar
  dispositivos.
- **Sin shell ni userland todavía.** El payload de la fase 1 no ejecuta comandos
  ni proporciona intérprete; solo diagnostica y permanece a la espera.
- **El IDSIG se genera en el dispositivo** con `vm create-idsig`. No se fabrica
  en el PC.
- **`instance.img` lo crea `vm run-app`** (10 MiB, partición
  `ANDROID_VM_INSTANCE`) si no existe. En Android 15 (`android-15.0.0_r1`) el
  argumento `--instance-id-file` no se usa salvo que la CLI del firmware lo
  pida; `scripts/adb-run.sh` lo detecta en `vm run-app --help`.
- **Memoria inicial limitada a 256 MiB** por defecto (ajustable de 128 a 2048
  MiB desde la app o con `LAB_MEM_MB`).
- **Almacenamiento cifrado opcional y experimental** (`--storage`); desactivado
  por defecto.
- **Sin `vm stop` en Android 15**: la VM se detiene con Ctrl+C en la terminal
  donde corre `vm run-app` o con `adb-stop.sh` (SIGTERM al proceso `vm run-app`).
- **Clave de firma de prueba pública** (`keystore/microlab-test.jks`). Sirve
  para sideload y para actualizar entre compilaciones; no es para producción.
- **Sonda de fase 2 pendiente de resultados físicos** en el HONOR X5c: ejecución desde el
  APK, AF_VSOCK desde UID 2000, /dev/tty* y persistencia con `--storage 16`.

---

## 6. Estructura del repositorio

```
Microdroid-Linux-Lab/
├── .github/workflows/build.yml      CI: compilación, verificaciones, artifacts, releases
├── .gitignore
├── LICENSE                          Apache-2.0
├── README.md
├── docs/
│   ├── INSTALL.md                   Instalación y prueba paso a paso en HONOR X5c
│   └── RELEASE-NOTES.md             Notas para releases experimentales (etiquetas v*)
├── keystore/
│   ├── microlab-test.jks            Clave de prueba pública (alias/contraseña: microlab)
│   └── README.md
├── payload/                         Componente B: payload Microdroid
│   ├── CMakeLists.txt
│   ├── include/
│   │   ├── vm_main.h                Copia literal de AOSP android-15.0.0_r1
│   │   └── vm_payload.h             Copia literal de AOSP android-15.0.0_r1
│   ├── src/
│   │   ├── payload_main.cpp         AVmPayload_main: ciclo de vida, señales, heartbeat
│   │   ├── probe.cpp/.h             Diagnóstico del invitado (kernel, memoria, APK, storage)
│   │   ├── modules.cpp/.h           Interfaz modular (diagnostics, busybox probe)
│   │   └── log.cpp/.h               Log a logcat (etiqueta MICROLAB), /dev/kmsg y stdio
│   ├── stub/vm_payload_stub.c       Stub de enlace de libvm_payload.so (NO se empaqueta)
│   └── apk/
│       ├── AndroidManifest.xml      Manifiesto del APK de payload (sin DEX)
│       └── assets/vm_config.json    Config VM: microdroid_launcher -> microlab_payload.so
├── host-app/                        Componente A: app Android host
│   ├── settings.gradle.kts, build.gradle.kts, gradle.properties
│   ├── gradlew, gradlew.bat, gradle/wrapper/
│   └── app/
│       ├── build.gradle.kts
│       └── src/main/
│           ├── AndroidManifest.xml  Sin permisos peligrosos
│           ├── java/com/microlinux/avflab/
│           │   ├── MainActivity.kt          Navegación: Dashboard, VM, Linux, Diagnóstico
│           │   ├── LabViewModel.kt          Estado de UI, consola local, preparación
│           │   ├── core/DeviceProbe.kt      Detección AVF, hypervisor, APEX, RAM, /data
│           │   ├── core/LabRepository.kt    Assets, logs, comandos ADB, hashes
│           │   └── ui/Theme.kt, ui/LabScreens.kt
│           └── res/                          Tema oscuro, icono vectorial
├── scripts/
│   ├── build-payload.sh             Compila payload ARM64 y crea Microdroid-Payload.apk
│   ├── build-host.sh                Compila la app host y crea Microdroid-Linux-Lab.apk
│   ├── verify-artifacts.sh          ELF, símbolos, APK, SHA256, BUILD-INFO
│   ├── adb-preflight.sh             Diagnóstico de solo lectura por ADB
│   ├── adb-install.sh               Instala la app host y copia archivos a su directorio
│   ├── adb-prepare.sh               Prepara /data/local/tmp/microlinux-lab y el IDSIG
│   ├── adb-run.sh                   Construye y ejecuta "vm run-app" en primer plano
│   ├── adb-stop.sh                  Detiene la VM (SIGTERM al proceso vm run-app)
│   └── adb-logs.sh                  Copia los logs a dist/logs y a la app
└── dist/                            Salida (ignorada por git; la publica CI)
    ├── Microdroid-Linux-Lab.apk     APK de la APP HOST (com.microlinux.avflab)
    ├── Microdroid-Payload.apk       APK del PAYLOAD para Microdroid
    ├── vm_config.json
    ├── SHA256SUMS.txt
    └── BUILD-INFO.txt
```

**No confundir los dos APK:**

- `Microdroid-Linux-Lab.apk` → se instala en Android (`adb install`). Es la app
  con la interfaz.
- `Microdroid-Payload.apk` → **no se instala**. Se pasa a `vm run-app` como
  payload; contiene `lib/arm64-v8a/microlab_payload.so` y
  `assets/vm_config.json`.

---

## 7. Compilación local

```bash
export ANDROID_HOME=/ruta/al/android-sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export JAVA_HOME=/ruta/al/jdk-17
export PATH="$JAVA_HOME/bin:$PATH"

# 1. Payload ARM64 -> dist/Microdroid-Payload.apk (+ dist/vm_config.json)
bash scripts/build-payload.sh

# 2. App host -> dist/Microdroid-Linux-Lab.apk
bash scripts/build-host.sh

# 3. Verificación completa -> dist/SHA256SUMS.txt, dist/BUILD-INFO.txt
bash scripts/verify-artifacts.sh
```

El SDK debe tener instalados `platforms;android-35`, `build-tools;35.0.0`,
`ndk;27.2.12479018` y `cmake;3.22.1`. Si el NDK está en otra ruta, define
`ANDROID_NDK_HOME`.

`build-payload.sh` hace, entre otras, estas comprobaciones y falla si alguna no
se cumple:

- ELF64, `AArch64`, objeto compartido (`DYN`).
- Símbolo `AVmPayload_main` exportado (`T`).
- Dependencias `DT_NEEDED` permitidas por `microdroid_launcher` (`libc.so`,
  `libm.so`, `libdl.so`, `liblog.so`, `libvm_payload.so`, …); sin
  `libc++_shared.so`.
- Segmentos `LOAD` alineados a 16 KiB (`-Wl,-z,max-page-size=16384`).
- El APK de payload contiene exactamente `lib/arm64-v8a/microlab_payload.so` y
  `assets/vm_config.json`, **sin** `libvm_payload.so` (el stub de enlace) ni
  otras bibliotecas; el `.so` empaquetado es idéntico byte a byte al compilado.

---

## 8. GitHub Actions: compilación y publicación

Workflow: `.github/workflows/build.yml`.

- **Disparadores**: `push` a `main`, `push` de etiquetas `v*` (release
  experimental) y `workflow_dispatch` (manual).
- **Runner**: `ubuntu-24.04` alojado por GitHub.
- **Herramientas fijadas**: JDK 17 Temurin, Android SDK `android-35`,
  build-tools `35.0.0`, NDK `27.2.12479018`, CMake `3.22.1` (con Ninja), Gradle
  `8.11.1` vía wrapper. Sin versiones `latest`.
- **Pasos**: checkout → JDK → SDK/NDK/CMake → caché de Gradle → comprobación de
  versiones fijadas y sintaxis de scripts → `build-payload.sh` →
  `build-host.sh` → `verify-artifacts.sh` → subida de artifacts → resumen →
  release si el ref es una etiqueta `v*`.
- **Artifacts** (nombre `microdroid-linux-lab-0.1.0...`, retención 30 días):
  `Microdroid-Linux-Lab.apk`, `Microdroid-Payload.apk`, `SHA256SUMS.txt`,
  `BUILD-INFO.txt`, `vm_config.json`, scripts `adb-*.sh` y `docs/INSTALL.md`.
- **Releases**: al empujar una etiqueta `v*` (por ejemplo `v0.1.0-stage1`) se
  crea una release **prerelease** con esos mismos archivos. El workflow falla si
  falta cualquier artefacto o si falla una verificación.

Crear una release experimental:

```bash
git tag -a v0.1.0-stage1 -m "Microdroid Linux Lab 0.1.0-stage1 (payload diagnóstico)"
git push origin v0.1.0-stage1
```

Descarga de APK:

- Desde GitHub → **Actions** → último run → **Artifacts** →
  `microdroid-linux-lab-0.1.0`.
- O desde GitHub → **Releases** → etiqueta `v*` → Assets.

---

## 9. Instalación y ejecución en el HONOR X5c

Guía ampliada y comandos copiables en [`docs/INSTALL.md`](docs/INSTALL.md).

Resumen:

```bash
# 0) Comprobar el dispositivo (ADB, sin root)
adb devices
bash scripts/adb-preflight.sh

# 1) Instalar la APP HOST (Microdroid-Linux-Lab.apk) y copiar archivos a su carpeta
bash scripts/adb-install.sh

# 2) Abrir la app "Microdroid Linux Lab" y pulsar "Preparar archivos" (VM Manager)
#    (opcional: adb-install.sh ya deja el payload en la carpeta de la app)

# 3) Preparar /data/local/tmp/microlinux-lab y generar el IDSIG con la CLI real
bash scripts/adb-prepare.sh

# 4) Ejecutar la VM en primer plano (deja la terminal abierta)
bash scripts/adb-run.sh
```

Comandos manuales equivalentes (Android 15, `android-15.0.0_r1`):

```bash
adb shell mkdir -p /data/local/tmp/microlinux-lab/logs
adb push dist/Microdroid-Payload.apk /data/local/tmp/microlinux-lab/Microdroid-Payload.apk

# Generación de IDSIG (obligatoria en el dispositivo)
adb shell /apex/com.android.virt/bin/vm create-idsig \
  /data/local/tmp/microlinux-lab/Microdroid-Payload.apk \
  /data/local/tmp/microlinux-lab/payload.idsig

# Ejecución (sintaxis real: vm run-app [OPCIONES] APK IDSIG INSTANCE)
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

Notas importantes:

- **Directorio propio**: `/data/local/tmp/microlinux-lab`. El proyecto **no usa
  ni sobrescribe** `/data/local/tmp/microdroid/` (donde vive la VM de
  diagnóstico anterior).
- **`instance.img`**: no hace falta crearlo a mano; `vm run-app` lo crea con
  tamaño de 10 MiB y tipo `ANDROID_VM_INSTANCE` si no existe.
- **Instance ID**: solo si `vm run-app --help` del teléfono incluye
  `--instance-id-file`; en ese caso añade
  `--instance-id-file /data/local/tmp/microlinux-lab/instance_id`. El script
  `scripts/adb-run.sh` lee la ayuda real y lo añade automáticamente.
- **Config**: `--config-path assets/vm_config.json` apunta al archivo dentro del
  APK de payload (`task.type = microdroid_launcher`,
  `task.command = microlab_payload.so`). El APK lleva el `.so` en
  `lib/arm64-v8a/microlab_payload.so`, que es la ruta que resuelve
  `microdroid_manager` (`<apk>/lib/<abi>/<command>`).
- **Almacenamiento cifrado opcional** (fase 5 experimental): añade
  `--storage /data/local/tmp/microlinux-lab/storage.img --storage-size 16777216`
  o ejecuta `LAB_STORAGE_MB=16 bash scripts/adb-run.sh`.

Salida esperada (resumen):

```
creating ... payload started
...
MICROLAB: Microdroid Linux Lab - Microdroid payload 0.1.0-stage1
MICROLAB: architecture: aarch64 (compiled as ARM64)
MICROLAB: guest kernel: Linux 6.6... aarch64
MICROLAB: guest memory: total=... KiB available=... KiB
MICROLAB: apk contents path: /mnt/apk
MICROLAB: payload is ready (AVmPayload_notifyPayloadReady called); waiting for SIGTERM/SIGINT
payload is ready
Created debuggable VM from ... with CID 2052, state is STARTING.
```

### Leer logs

```bash
bash scripts/adb-logs.sh
adb shell cat /data/local/tmp/microlinux-lab/logs/vm.log       # logcat del invitado (etiqueta MICROLAB)
adb shell cat /data/local/tmp/microlinux-lab/logs/console.log  # consola del kernel de la VM
```

La app muestra estos logs en **VM Manager** y **Diagnostics** tras pulsar
"Actualizar logs": los scripts los copian a
`/sdcard/Android/data/com.microlinux.avflab/files/logs/` (y a `dist/logs/` en
el PC).

### Detener la VM

```bash
# Opción 1: Ctrl+C en la terminal donde corre "vm run-app".
# Opción 2: desde otra terminal:
bash scripts/adb-stop.sh
#   equivale a: adb shell pkill -TERM -f 'com.android.virt/bin/vm run-app'

# Comprobar estado
adb shell /apex/com.android.virt/bin/vm list
```

Android 15 no incluye el subcomando `vm stop`. Al terminar `vm run-app`, el
payload recibe la señal de parada, registra "payload stopped cleanly" y sale con
código 0.

---

## 10. Qué hace la app y qué necesita ADB

| Operación | App host (sin ADB) | Necesita ADB (UID 2000, sin root) |
| --- | --- | --- |
| Detectar AVF, hypervisor, `/dev/gzvm`, APEX, arquitectura, RAM, `/data` | Sí (solo lectura) | — |
| Ver si el binario `vm` existe y si es ejecutable | Sí (solo lectura) | — |
| Extraer payload, `vm_config.json` y scripts a su carpeta | Sí | — |
| Leer logs de la VM y mostrar CID / estados | Sí (lee los archivos que copia ADB) | — |
| Construir y copiar comandos `vm ...` | Sí (los muestra) | — |
| Instalar la app host | — | `adb install -r` |
| Copiar el payload a `/data/local/tmp/microlinux-lab` | — | `adb push` |
| Generar el IDSIG | — | `vm create-idsig` |
| Crear/ejectuar la VM | — | `vm run-app` |
| Listar VMs / detener la VM | — | `vm list` / `pkill` |
| Leer `/dev/gzvm`, SELinux real, `vm info` | — | `adb shell` |

La app **no** solicita `MANAGE_VIRTUAL_MACHINE`, `INTERNET`, almacenamiento ni
root, y **no** intenta ejecutar `vm` desde su propio proceso.

---

## 11. Detalles del payload

- Cabeceras oficiales copiadas de AOSP
  `platform/packages/modules/Virtualization` (etiqueta `android-15.0.0_r1`):
  `vm_payload/include/vm_main.h` y `vm_payload/include/vm_payload.h`.
- Entrada: `extern "C" int AVmPayload_main(void)` (visible con
  `__attribute__((visibility("default")))`; el resto de símbolos quedan ocultos).
- Enlazado: se compila un stub `libvm_payload.so` (`payload/stub/vm_payload_stub.c`,
  basado en `vm_payload/stub/stub.c` de AOSP) **solo para enlazar**, igual que
  `libvm_payload#current` en Soong. El stub **no se copia al APK**; dentro de
  Microdroid se usa el `libvm_payload.so` real de la imagen del invitado.
- APIs usadas en la fase 1: `AVmPayload_getApkContentsPath()`,
  `AVmPayload_getEncryptedStoragePath()` y `AVmPayload_notifyPayloadReady()`.
- Ciclo de vida: instala manejadores para `SIGTERM`, `SIGINT`, `SIGHUP` y
  `SIGQUIT`; registra el diagnóstico; inicializa módulos; llama a
  `AVmPayload_notifyPayloadReady()`; espera en reposo con `nanosleep(1 s)` (sin
  bucle activo) y un latido cada 30 s; al recibir la señal cierra los módulos y
  devuelve 0, lo que apaga la VM.
- Salida de log: logcat con etiqueta `MICROLAB` (principal), intento opcional a
  `/dev/kmsg` y `stdout`/`stderr` (que `microdroid_manager` redirige a
  `/dev/null`, por lo que el canal real es `--log`).
- Diagnóstico del invitado: `uname`, `/proc/version`, `/proc/self/cmdline`,
  PID/UID/GID, memoria desde `/proc/meminfo` y `sysinfo()`, contenido del APK
  montado, ruta de almacenamiento cifrado (si existe) y detección de BusyBox
  (módulo `busybox`, fase 2).
- Empaquetado del APK de payload: `aapt2 link` con manifiesto sin código DEX,
  `lib/arm64-v8a/microlab_payload.so` añadido sin compresión (`zip -0`),
  `zipalign -P 16 4`, firma v2/v3 con `apksigner`.

---

## 12. Seguridad y estabilidad

- No se modifican particiones, SELinux ni el APEX del sistema.
- No se pide root ni se deshabilitan protecciones.
- No se asignan dispositivos VFIO ni se asume acceso a GPU.
- No se montan directorios de Android; el payload solo lee su APK montado por
  Microdroid y el storage cifrado si se solicita.
- La app solo escribe en su propio directorio de datos externos.
- Memoria inicial de la VM: 256 MiB (controlada, 128–2048 MiB).
- El payload no consume CPU en reposo (1 tick por segundo con `nanosleep`).
- Parada segura: Ctrl+C en `vm run-app` o `scripts/adb-stop.sh` (SIGTERM).
- Los scripts ADB comprueban el estado del dispositivo, usan solo
  `/data/local/tmp/microlinux-lab` y no borran nada fuera de ese directorio.

---

## 13. Solución de problemas

| Síntoma | Causa probable | Solución |
| --- | --- | --- |
| `no ADB device in 'device' state` | Cable, depuración USB o autorización | Acepta el diálogo de depuración USB; `adb devices` debe mostrar `device`. |
| `vm run-app` dice que falta `--config-path` o `--payload-binary-name` | El comando no pasó config | Usa `--config-path assets/vm_config.json` o `--payload-binary-name microlab_payload.so`. |
| `run-app: error: unexpected argument` / `--instance-id-file` | El firmware usa otra variante de la CLI | Ejecuta `adb shell /apex/com.android.virt/bin/vm run-app --help` y usa `scripts/adb-run.sh` (adapta los flags). |
| Error al abrir el payload: no existe `/mnt/apk/lib/arm64-v8a/microlab_payload.so` | APK de payload incorrecto o `task.command` no coincide | Verifica `unzip -l dist/Microdroid-Payload.apk`: debe contener `lib/arm64-v8a/microlab_payload.so` y `assets/vm_config.json` con `"command": "microlab_payload.so"`. |
| `Failed to create namespace` / símbolo no encontrado en la VM | Se empaquetó el stub en lugar del enlace real o el APK está mal firmado | Recompila con `scripts/build-payload.sh` (verifica que no haya `libvm_payload.so` en el APK). |
| `vm create-idsig` falla | APK corrupto o sin firma v2/v3 | Usa el `Microdroid-Payload.apk` generado por el workflow y vuelve a copiarlo. |
| `vm info`: "Only non-protected VMs are supported" | GenieZone de este firmware | Es lo esperado. No uses `--protected`. |
| `/dev/gzvm` no aparece en la app | SELinux oculta el nodo a apps normales o el firmware no lo expone | Es informativo; comprueba con `adb shell ls -l /dev/gzvm` y `vm info`. |
| La VM arranca pero no hay líneas `MICROLAB` | Los logs se escriben en `--log`; no en la terminal | Revisa `/data/local/tmp/microlinux-lab/logs/vm.log` o `bash scripts/adb-logs.sh`. |
| `vm list` no muestra la VM | La VM ya terminó o el proceso se detuvo | Revisa `run-output.log`; vuelve a ejecutar `scripts/adb-run.sh`. |
| `Permission denied` al escribir en `/data/local/tmp/microlinux-lab` | Se está usando otro UID o un directorio ajeno | Ejecuta los scripts con ADB normal (UID 2000). No uses `/data/local/tmp/microdroid/`. |
| `Microdroid-Payload.apk not found` en `adb-prepare.sh` | No se compiló ni se descargó el artifact | Descarga los artifacts de GitHub Actions a `dist/` o abre la app y pulsa "Preparar archivos". |

---

## 14. Verificación sin teléfono

```bash
bash scripts/build-payload.sh
bash scripts/build-host.sh
bash scripts/verify-artifacts.sh
```

`verify-artifacts.sh` comprueba, entre otras cosas: ELF64 AArch64, símbolo
`AVmPayload_main`, `DT_NEEDED` sin `libc++_shared.so`, APK de payload válido y
firmado, ausencia del stub en el APK, APK host firmado con paquete
`com.microlinux.avflab`, payload embebido idéntico al de `dist/`, y genera
`SHA256SUMS.txt` y `BUILD-INFO.txt`.

---

## 15. Validación pendiente y hoja de ruta inmediata

Pendiente de comprobar en el HONOR X5c real (requiere el teléfono conectado por
ADB):

1. `bash scripts/adb-preflight.sh` en el dispositivo.
2. `adb install -r dist/Microdroid-Linux-Lab.apk` y apertura de la app.
3. `bash scripts/adb-prepare.sh`: generación de `payload.idsig` con
   `vm create-idsig`.
4. `bash scripts/adb-run.sh`: arranque con `vm run-app`, mensajes
   `payload started` / `payload is ready`, CID asignado y líneas `MICROLAB`.
5. `bash scripts/adb-stop.sh` y salida limpia ("payload stopped cleanly").
6. Copia de logs a la app y visualización en VM Manager / Diagnostics.

Siguiente paso (fase 2): añadir BusyBox ARM64 estático + shell a
`payload/src/modules.cpp` y a los assets del APK de payload.

---

## 16. Licencia

Apache License 2.0. Ver [`LICENSE`](LICENSE).

Las cabeceras `payload/include/vm_main.h` y `payload/include/vm_payload.h` son
copias literales de AOSP `platform/packages/modules/Virtualization`
(android-15.0.0_r1) bajo Apache-2.0, con su aviso de copyright original.
