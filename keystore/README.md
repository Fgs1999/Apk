# Clave de firma experimental

`microlab-test.jks` es una **clave de prueba pública** para firmar los dos APK
generados por este proyecto:

| Campo | Valor |
| --- | --- |
| Archivo | `keystore/microlab-test.jks` |
| Alias | `microlab` |
| Contraseña del almacén | `microlab` |
| Contraseña de la clave | `microlab` |
| Algoritmo | RSA 2048, SHA256withRSA |
| Validez | 10000 días |

La clave se incluye en el repositorio a propósito para que las compilaciones de
GitHub Actions sean reproducibles y los APK nuevos puedan actualizar a los
anteriores en el teléfono (`adb install -r`).

**No es una clave segura y no sirve para producción ni para Google Play.**
Cualquiera puede firmar APK con ella. Si en el futuro se publica una versión
estable, hay que generar una clave nueva y guardarla fuera del repositorio.

Firma usada:

- `Microdroid-Payload.apk`: esquemas v2 y v3 (v4 desactivado; el IDSIG de AVF
  se genera en el dispositivo con `vm create-idsig`).
- `Microdroid-Linux-Lab.apk`: esquemas por defecto de Android Gradle Plugin.
