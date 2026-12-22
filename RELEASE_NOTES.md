# UpdateContacts v1.2

Aplicación Android para actualizar las fotos de perfil de tus contactos extrayéndolas desde **WhatsApp (con Root HD o sin Root mediante Accesibilidad en Android 11+)** y **Telegram (TDLib)**, con persistencia local, detección de fotos duplicadas y selección de fuente por contacto.

> **Uso personal únicamente.** Esta app accede en modo solo lectura a los datos privados de WhatsApp mediante root (opcional) o captura de pantalla por accesibilidad en Android 11+, y no está pensada para publicarse en Google Play.

---

## Descargas (APKs)

| Archivo | Variante | Tamaño | SHA-256 |
| --- | --- | --- | --- |
| `UpdateContacts-v1.2.apk` | **Release** (firmado y optimizado con R8) | 87,1 MiB (`91 334 471` bytes) | `7743318e68014ec2cd4d60c6af51604559a248d4f52f21594cc971a91c290267` |
| `UpdateContacts-v1.2-debug.apk` | **Debug** (sin minificar, para pruebas) | 105,4 MiB (`110 546 974` bytes) | `f4f9dd2df6461ba203e13688ba7e143e0cc6e75b54e181287350c8155420bb2e` |

> **Nota sobre firmas:** `UpdateContacts-v1.2.apk` está firmado con la misma clave *release* que `v1.0` y `v1.1` (`versionCode = 3`), por lo que puedes actualizar encima sin desinstalar. Los APK *release* y *debug* sí usan claves distintas.

> **Nota sobre tamaño:** incluye las bibliotecas nativas de TDLib (`1.8.72`, alineadas a 16 KB) para las 4 ABIs de Android.

---

## Changelog (v1.1 → v1.2)

### Soporte sin Root para WhatsApp (Android 11+ / API 30+)
- **Captura por accesibilidad (`takeScreenshot()`):** añadido `android:canTakeScreenshot="true"` en `whatsapp_accessibility_config.xml` para capturar el avatar de perfil desde la barra superior de la conversación (`CONVERSATION`, `conversation_contact_photo`), evitando el bloqueo `FLAG_SECURE` que WhatsApp `2.26+` aplica en *Info del contacto* y en el visor a pantalla completa.
- **Detección automática de contactos sin foto (independiente del tema):** nueva validación geométrica y de color en `WhatsAppAccessibilityService` (`isDefaultPlaceholderAvatar`) que detecta y descarta la silueta por defecto de WhatsApp tanto en **tema oscuro** como en **tema claro** (anillo exterior uniforme, bajo primer plano y alta simetría izquierda-derecha). Probado con fotos reales y contactos sin foto en ambos temas.
- **Apertura de chats más fiable sin root:** prioriza `whatsapp://send?phone=...` con los dígitos del JID exacto, retrocede pantallas previas antes de cada contacto y valida el encabezado para no capturar un chat antiguo; además incluye *fallback* a `profileMimeType`.
- **Reintentos limpios:** en modo sin root no se marca un contacto como procesado cuando falla temporalmente la captura, facilitando reintentar sin reiniciar el historial.
- **Modo dual Root / Sin Root:** cuando hay root disponible se mantiene intacto el flujo HD desde caché (`640×640+`).

### Interfaz y ajustes
- **Requisitos adaptativos sin root:** el mosaico central de **Ajustes** muestra **`Sin root`** con estado **`Acc. activa`** o **`Activar Acc.`** (abre la guía de accesibilidad directamente).
- **Guía de accesibilidad y avisos actualizados:** explican claramente la captura sin root en Android 11+.
- **Sin bloqueo duro de root:** `MainViewModel` permite iniciar el flujo de WhatsApp sin root en Android 11+ en cuanto el servicio de accesibilidad está activo.

### Limpieza y versión
- Eliminados logs temporales de depuración (`files/last_run.log`, `Log.d` y telemetría detallada de capturas) y código muerto de pruebas previas.
- `versionCode` incrementado de `2` a `3` y `versionName` actualizado a `"1.2"`.

---

## Requisitos

- **Android 8.0+** (`minSdk = 26`, `targetSdk = 37`).
- **Permisos:** `READ_CONTACTS`, `WRITE_CONTACTS` y `POST_NOTIFICATIONS` (Android 13+).
- **WhatsApp con Root (recomendado para HD):** Magisk, KernelSU, **KernelSU Next** o APatch (fotos en alta resolución desde caché).
- **WhatsApp sin Root (Android 11+):** Servicio de accesibilidad activado (captura el avatar de la barra superior del chat, ~`107×107` en pantallas 1080p, descartando automáticamente siluetas por defecto).
- **Telegram (opcional, sin root):** `api_id` y `api_hash` propios en [my.telegram.org](https://my.telegram.org).

---

## Instalación rápida

1. Descarga **`UpdateContacts-v1.2.apk`** (recomendado) e instálalo (puedes actualizar sobre `v1.1` directamente).
2. Abre la app y concede los permisos de **Notificaciones** y **Contactos**.
3. **Con Root:** concede acceso Root a *UpdateContacts* en tu gestor; el caché de WhatsApp se carga automáticamente y las capturas se descargan en HD.
4. **Sin Root (Android 11+):** pulsa **`Activar Acc.`** en **Ajustes**, habilita el servicio de accesibilidad de *UpdateContacts* y ejecuta **`WhatsApp`** para capturar los avatares de los chats (las siluetas por defecto se omiten solas).
5. **Telegram:** abre **Ajustes → Telegram**, introduce tu `API ID` y `API Hash` e inicia sesión.

---

## Advertencia

Automatizar la apertura consecutiva de chats o perfiles en WhatsApp puede activar límites temporales de la cuenta. Usa **lotes pequeños** y **pausas aleatorias** en **Ajustes**.

---

## Anteriores
- [v1.1](https://github.com/gatobolso/UpdateContacts/releases/tag/v1.1) — Detección de fotos duplicadas (`applied.json` + dHash), escaneo automático de caché de WhatsApp y UI simplificada.
- [v1.0](https://github.com/gatobolso/UpdateContacts/releases/tag/v1.0) — Lanzamiento inicial con WhatsApp HD (Root) y Telegram (TDLib).
