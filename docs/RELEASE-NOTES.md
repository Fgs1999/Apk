# Notas de la release experimental v0.1.0-stage1

**Microdroid Linux Lab — fase 1: payload de diagnóstico ARM64 dentro de Microdroid.**

## Qué incluye

- **App host** `Microdroid-Linux-Lab.apk` (paquete `com.microlinux.avflab`):
  - Dashboard con estado de AVF, hypervisor, `/dev/gzvm`, arquitectura,
    Microdroid, APEX `com.android.virt`, RAM y almacenamiento `/data`.
  - VM Manager: preparación de archivos, estado de la VM, CID a partir de los
    logs, comandos ADB listos para copiar y scripts automáticos.
  - Linux Environment: estado del payload y de las herramientas (fase 1).
  - Diagnostics: hipervisor, APEX, permisos, consola de la app, `vm.log`,
    `console.log` y registro de errores.
  - Tema oscuro técnico (Kotlin + Jetpack Compose). Sin root y sin permisos
    peligrosos.
- **Payload** `Microdroid-Payload.apk`:
  - `lib/arm64-v8a/microlab_payload.so` (solo ARM64, ELF64 AArch64, alineado a
    16 KiB) que exporta `AVmPayload_main`.
  - Enlaza contra el stub de `libvm_payload.so` (no empaquetado) y `liblog.so`.
  - `assets/vm_config.json`:
    `{"task":{"type":"microdroid_launcher","command":"microlab_payload.so"},"export_tombstones":true}`.
  - Diagnóstico del invitado (kernel, memoria, rutas de APK/storage, módulos) y
    espera controlada con señales de terminación.
- **Scripts ADB**: `adb-preflight.sh`, `adb-install.sh`, `adb-prepare.sh`,
  `adb-run.sh`, `adb-stop.sh`, `adb-logs.sh`.
- **Documentación**: `README.md`, `docs/INSTALL.md`, `BUILD-INFO.txt`,
  `SHA256SUMS.txt`.

## Sintaxis AVF usada (Android 15, `android-15.0.0_r1`)

```
vm create-idsig <apk> <idsig>
vm run-app [OPCIONES] <apk> <idsig> <instance.img> --config-path assets/vm_config.json
```

`--payload-binary-name microlab_payload.so` se usa como alternativa si la CLI no
ofrece `--config-path`. `--instance-id-file` solo se añade si aparece en
`vm run-app --help` del dispositivo.

## Limitaciones de esta release

- No es una VM Debian completa. No hay shell, BusyBox, musl ni kernel propio.
- La app no puede iniciar la VM directamente (permisos restringidos de AVF):
  ejecución asistida por ADB, sin root.
- Solo VMs no protegidas (GenieZone de este firmware).
- Ejecución física en HONOR X5c pendiente de validación manual.
- Clave de firma de prueba pública (`keystore/microlab-test.jks`), no apta para
  producción.

## Comprobación rápida tras instalar

```bash
sha256sum -c SHA256SUMS.txt
bash scripts/adb-preflight.sh
bash scripts/adb-install.sh
bash scripts/adb-prepare.sh
LAB_MEM_MB=256 bash scripts/adb-run.sh
```
