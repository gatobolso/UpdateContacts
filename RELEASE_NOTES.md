# UpdateContacts v1.0

Aplicación Android para actualizar las fotos de perfil de tus contactos extrayéndolas desde **WhatsApp (Root)** y **Telegram (TDLib)**, con persistencia local y selección de fuente por contacto.

> **Uso personal únicamente.** Esta app accede en modo solo lectura a los datos privados de WhatsApp mediante root y no está pensada para publicarse en Google Play.

---

## Descargas (APKs)

| Archivo | Variante | Tamaño | SHA-256 |
| --- | --- | --- | --- |
| `UpdateContacts-v1.0.apk` | **Release** (firmado y optimizado con R8) | 87,1 MiB (`91 300 771` bytes) | `4f2cf6b769068c7aa1c2f6df56b32495de6e0353ab71d32ccd414421607a35ca` |
| `UpdateContacts-v1.0-debug.apk` | **Debug** (sin minificar, para pruebas) | 105,4 MiB (`110 511 455` bytes) | `9e37b9b7586fca3ca8c5d432cde7c5ff9656a154f74d301240654bf2cb008575` |

> **Nota sobre firmas:** los APK *release* y *debug* están firmados con claves distintas. Si tienes instalada la versión *debug* y quieres pasar a *release* (o viceversa), desinstala primero la anterior.

> **Nota sobre tamaño:** incluye las bibliotecas nativas de TDLib (`1.8.72`, alineadas a 16 KB) para las 4 ABIs de Android.

---

## Novedades de v1.0

### WhatsApp (Root)
- **Escaneo rápido de caché** en modo solo lectura con `libsu` (`FLAG_MOUNT_MASTER`), compatible con **WhatsApp** (`com.whatsapp`) y **WhatsApp Business** (`com.whatsapp.w4b`).
- **Resolución de `@lid` y emparejamiento** por número normalizado, sufijo y JID leyendo una copia temporal de `wa.db`.
- **Descarga HD automática** abriendo cada conversación por JID (`am start` con `CLEAR_TASK`), verificando la pantalla real antes de tocar cabecera/avatar y comparando instantáneas del caché antes y después (*snapshot diffing*).
- **Autoactivación de accesibilidad con root:** al lanzar **WA HD**, habilita automáticamente el servicio de accesibilidad (incluido `appops ACCESS_RESTRICTED_SETTINGS allow` en Android 13–16 / HyperOS) conservando el resto de servicios activos.
- **Cierre limpio al terminar:** al completar o detener el lote HD, retrocede para cerrar cualquier foto abierta, vuelve a `UpdateContacts` y finaliza el proceso en segundo plano de WhatsApp (`am kill`, sin desactivar las notificaciones push).

### Telegram (TDLib oficial, sin root)
- Integración con `io.github.tdlib-android` (`0.1.6`, TDLib `1.8.72`) usando tus propias credenciales **`api_id`** y **`api_hash`** de [my.telegram.org](https://my.telegram.org).
- Flujo completo de inicio de sesión desde la app (teléfono, código y verificación en dos pasos 2FA).
- Detección de cambios por `ProfilePhoto.id`: reutiliza copias locales si la foto no ha cambiado y solo vuelve a descargar cuando se actualiza.

### Selector multi-fuente y persistencia local
- **Vista de 3 opciones por contacto:** elige tocando entre **Actual**, **WhatsApp** o **Telegram**.
- **Almacenamiento persistente en la app** (`filesDir/saved_photos/` + `index.json` atómico con hash SHA-256, `remoteId` y fecha de modificación).
- Al re-escanear, detecta fotos nuevas o actualizadas, actualiza la copia local y vuelve a marcar/seleccionar esos contactos.
- Gestión de fotos guardadas (contador y botón **Borrar**) desde **Ajustes**.

### Interfaz y usabilidad
- **Cabecera compacta:** `TopAppBar` de una sola línea, **buscador plegable** (icono de lupa), barra de acciones (`WA caché`, `Telegram`, `WA HD`), filtros compactos y barra **Seleccionar todos**.
- **Ajustes y requisitos integrados** en *bottom sheet* con cabecera fija, `LazyColumn` y *overscroll* desactivado para un cierre suave al deslizar hacia abajo.
- Eliminada la tarjeta manual de **Accesibilidad** en Ajustes (se gestiona automáticamente vía root al usar **WA HD**, manteniendo el diálogo manual solo como respaldo si root fallara).
- Indicador de aviso (punto rojo) en el icono de **Ajustes** si falta el permiso de **Contactos** o el acceso **Root**.
- **Icono adaptativo** renovado (soporte para máscaras redondas, *squircle* y *legacy*).

---

## Requisitos

- **Android 8.0+** (`minSdk = 26`, `targetSdk = 37`).
- **Permisos:** `READ_CONTACTS`, `WRITE_CONTACTS` y `POST_NOTIFICATIONS` (Android 13+).
- **Root (solo WhatsApp):** Magisk, KernelSU, **KernelSU Next** o APatch.
- **Telegram (opcional, sin root):** `api_id` y `api_hash` propios en [my.telegram.org](https://my.telegram.org).

---

## Instalación rápida

1. Descarga **`UpdateContacts-v1.0.apk`** (recomendado) e instálalo en tu móvil.
2. Abre la app y concede los permisos de **Notificaciones** y **Contactos**.
3. Si vas a usar **WhatsApp**, concede acceso **Root** a *UpdateContacts* en tu gestor (en KernelSU Next / APatch actívalo en la pestaña *Superusuario* y pulsa **Root** en **Ajustes** para refrescar).
4. Si vas a usar **Telegram**, abre **Ajustes → Telegram**, introduce tu `API ID` y `API Hash` e inicia sesión.
5. Pulsa **WA caché**, **Telegram** o **WA HD**, revisa/elige la foto en cada contacto y pulsa **Aplicar**.

---

## Advertencia

Automatizar la apertura consecutiva de perfiles en WhatsApp puede activar límites temporales de la cuenta. Usa **lotes pequeños** y **pausas aleatorias** en **Ajustes**.

---

## Commits incluidos en este release
- `cb647b9` — Remove accessibility tile from settings and root auto-enable helper
- `cf253ed` — Release v1.0: new launcher icon, compact UI, root accessibility auto-enable, and release signing config
- `18b86ee` — Add Telegram (TDLib) photo source, local photo persistence, and multi-source picker
- `7c1dfed` — Initial commit: Add UpdateContacts Android app (WhatsApp root phase)
