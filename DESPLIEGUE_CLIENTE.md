# Despliegue para clientes — Zoho TPV Manager

Esta guía es para entregar la app a un TPV **sin Play Store**. El APK de
Zoho TPV Manager incluye el paquete de Zoho Assist: el cliente solo tiene que
instalar la app y pulsar **INSTALAR ZOHO ASSIST**. No necesita configurar ningún
servidor para la instalación inicial.

La app también incluye Zoho Assist Universal Add-On y solicita instalarlo tras
Zoho Assist. Android puede pedir confirmación para cada paquete. Después hay que
activar el servicio de Accesibilidad de “Zoho Assist Universal Addon” en Ajustes
para habilitar el control remoto.

## 0. Descarga del APK

El APK está publicado en GitHub Releases, así que no depende de que tu PC esté
encendida:

```
https://github.com/DIEARM/apk/releases/download/v1.1.1/zoho_tpv_manager_v1.1.1_signed.apk
```

Página del release:

```
https://github.com/DIEARM/apk/releases/tag/v1.1.1
```

También puedes entregarlo por USB, WhatsApp o correo. El cliente solo necesita
ese archivo.

## 1. Requisitos

- Android 7.0 o superior.
- El TPV debe permitir "instalar aplicaciones desconocidas" para Zoho TPV Manager.
- No hace falta conexión a Internet para instalar Zoho Assist: el paquete va
  incluido en el APK.
- Para instalación desatendida (sin confirmación en pantalla), el TPV debe estar
  dado de alta como **Device Owner**.

## 2. Servidor de actualizaciones (opcional)

El XAPK de Zoho Assist viaja dentro del APK. El servidor solo es necesario si
quieres actualizar Zoho Assist más adelante sin volver a entregar el APK.

Edita `android/app/src/main/assets/zoho_tpv_config.json` **antes de compilar**:

```json
{
  "zoho_assist": {
    "apk_download_url": "https://servidor.empresa.com/zoho/stable/zoho_assist.xapk",
    "xapk_download_url": "https://servidor.empresa.com/zoho/stable/zoho_assist.xapk"
  },
  "update_repository": {
    "base_url": "https://servidor.empresa.com/zoho",
    "channel": "stable"
  }
}
```

La dirección `http://10.0.2.2:8080` que trae el proyecto **solo funciona en MEmu**
y solo se usa para probar actualizaciones. Para la entrega al cliente no hace
falta: el paquete de Zoho Assist ya está dentro del APK.

También se puede cambiar sin recompilar colocando un `zoho_tpv_config.json` en:

```
/sdcard/Download/zoho_tpv_config.json
```

Ese archivo tiene prioridad sobre la configuración incluida en el APK.

### Probar el servidor

```bash
curl https://servidor.empresa.com/health
curl -I https://servidor.empresa.com/zoho/stable/zoho_assist.xapk
```

El servidor de ejemplo está en `update-server/server.py`:

```bash
cd update-server
cp .env.example .env
# Configura .env con una clave aleatoria y los metadatos correctos.
docker compose up -d
```

El servicio Python directo es solo para pruebas locales. En producción, publica
el servidor detrás de un proxy HTTPS y configura la misma URL HTTPS en la app.

```bash
cd update-server
python server.py
```

## 3. Compilar el APK

```batch
cd android
compilar_apk.bat
```

Resultado:

```
android/build/manual/zoho_tpv_manager_signed.apk
```

## 4. Instalar en el TPV

Descarga el APK desde el enlace del apartado 0 (o cópialo por USB) e instálalo:

```batch
adb install -r zoho_tpv_manager_v1.1.1_signed.apk
```

Después:

1. Abre **Zoho TPV Manager**.
2. Pulsa **INSTALAR ZOHO ASSIST**.
3. Si Android pide confirmación, acepta.
4. La notificación muestra el progreso real: preparación, extracción e instalación.
5. Al terminar, el botón cambia a **ABRIR ZOHO ASSIST**.

## 5. Instalación desatendida (opcional, Device Owner)

En un TPV que se pueda restablecer de fábrica:

```batch
adb shell dpm set-device-owner com.tpv.zoho.manager/.receiver.DeviceAdminReceiver
```

Con Device Owner, la instalación se lanza sin confirmación y el arranque del
dispositivo puede reinstalar Zoho Assist si falta.

## 6. Accesibilidad y administrador

Android **no permite** activar estos permisos por código desde una APK normal:

- Accesibilidad: hay que entrar en Ajustes → Accesibilidad y activar
  "Zoho TPV Manager".
- Administrador del dispositivo: hay que aceptar el diálogo del sistema.

La app lo indica en pantalla y deja los botones de acceso directo.

## 7. Verificación

- La app muestra "Instalado correctamente" y la versión de Zoho Assist.
- El botón "Diagnóstico rápido" resume red, Zoho, accesibilidad, admin y owner.
- `adb logcat -b crash -d` no debe mostrar `FATAL`.
- `adb shell pm list packages | grep zoho` debe devolver `com.zoho.assist.agent`.

## 8. Problemas frecuentes

| Síntoma | Causa / solución |
|---|---|
| "No se pudo obtener Zoho Assist" | URL mal configurada o servidor apagado. Revisa `zoho_tpv_config.json` y `/health`. |
| Se queda en "Descargando 0%" | Servidor lento o bloqueado. La app reintenta 3 veces y borra el `.part`. |
| Android no muestra el instalador | Activa "instalar apps desconocidas" para Zoho TPV Manager. |
| La app no arranca al reiniciar | Solo arranca sola si es Device Owner; si no, ábrela manualmente. |
| Gira al compartir pantalla | Zoho Assist/MEmu gestionan la orientación. El gestor ya no fuerza horizontal. |
