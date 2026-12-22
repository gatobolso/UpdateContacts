# UpdateContacts v1.1

Aplicación Android para actualizar las fotos de perfil de tus contactos extrayéndolas desde **WhatsApp (Root)** y **Telegram (TDLib)**, con persistencia local, detección de fotos duplicadas y selección de fuente por contacto.

> **Uso personal únicamente.** Esta app accede en modo solo lectura a los datos privados de WhatsApp mediante root y no está pensada para publicarse en Google Play.

---

## Descargas (APKs)

| Archivo | Variante | Tamaño | SHA-256 |
| --- | --- | --- | --- |
| `UpdateContacts-v1.1.apk` | **Release** (firmado y optimizado con R8) | 87,1 MiB (`91 318 059` bytes) | `636e2cb52412fe9242a33f45833009d83bfb46003043f59ba5eaf85ada9cb8a2` |
| `UpdateContacts-v1.1-debug.apk` | **Debug** (sin minificar, para pruebas) | 105,4 MiB (`110 528 797` bytes) | `777229e18a275bf1baeec8a34b5a0807e675ffd143fea2988e6b19260d7424e0` |

> **Nota sobre firmas:** `UpdateContacts-v1.1.apk` está firmado con la misma clave *release* que `v1.0` (`versionCode = 2`), por lo que puedes actualizar encima sin desinstalar. Los APK *release* y *debug* sí usan claves distintas.

> **Nota sobre tamaño:** incluye las bibliotecas nativas de TDLib (`1.8.72`, alineadas a 16 KB) para las 4 ABIs de Android.

---

## Changelog (v1.0 → v1.1)

### Detección de fotos duplicadas (`d8d3da7`)
- **Historial exacto de fotos aplicadas** (`applied.json` atómico en `filesDir/saved_photos/`): registra el origen, `contentHash`, `remoteId`, dHash y fecha al aplicar fotos (tanto en lote manual como al autoaplicar en HD desde el servicio en primer plano).
- **Comparación perceptual (dHash de 64 bits):** nuevo `ImageSimilarityHelper` que calcula el *difference hash* de la foto actual del contacto y de las candidatas de WhatsApp/Telegram (`Dispatchers.Default`, tolerancia de distancia Hamming ≤ 8).
- **Indicadores en la UI:**
  - Nuevo filtro **`Foto distinta`** para mostrar solo contactos con una candidata diferente a la actual.
  - Etiqueta **`Misma foto`** cuando la candidata coincide con la foto actual (tiene prioridad sobre `Elige foto`).
  - Subtítulo **`= Actual`** dentro de los recuadros de **WhatsApp** y **Telegram** si esa foto ya está puesta en el contacto.
- **Selección más inteligente:** al recargar contactos o escanear, no autoselecciona (y deselecciona) fotos que ya coinciden con la actual del contacto.

### Carga automática de caché de WhatsApp y UI simplificada (`2625acb`)
- **Escaneo silencioso automático de caché:** al abrir la app o recargar contactos con permisos y root listos, se escanea el caché de WhatsApp en segundo plano sin interrumpir con mensajes ni cambiar el filtro actual (solo informa si hay fotos nuevas o actualizadas).
- **Botón único `WhatsApp`:** se unifican los antiguos botones *WA caché* y *WA HD* en un único botón tonal **`WhatsApp`** con icono vectorial (`ic_whatsapp.xml`), igualando el estilo del botón de **`Telegram`** (muestra indicador de carga mientras escanea el caché).
- **Barra de selección y filtros compacta:** combina el selector *Todos / Quitar* + contador con un **desplegable de filtro** a la derecha.
- **Etiquetas simplificadas:** las tarjetas de foto y la opción de lote en Ajustes ahora muestran simplemente **`WhatsApp`** (`Tamaño máximo de lote (WhatsApp)`).
- **Requisitos en una sola fila:** los mosaicos de **Contactos**, **Root** y **Telegram** en **Ajustes** se muestran en 3 columnas compactas con textos breves de estado.

### Versión
- `versionCode` incrementado de `1` a `2` y `versionName` actualizado a `"1.1"`.

---

## Requisitos

- **Android 8.0+** (`minSdk = 26`, `targetSdk = 37`).
- **Permisos:** `READ_CONTACTS`, `WRITE_CONTACTS` y `POST_NOTIFICATIONS` (Android 13+).
- **Root (solo WhatsApp):** Magisk, KernelSU, **KernelSU Next** o APatch.
- **Telegram (opcional, sin root):** `api_id` y `api_hash` propios en [my.telegram.org](https://my.telegram.org).

---

## Instalación rápida

1. Descarga **`UpdateContacts-v1.1.apk`** (recomendado) e instálalo (puedes actualizar sobre `v1.0` directamente).
2. Abre la app y concede los permisos de **Notificaciones** y **Contactos**.
3. Si vas a usar **WhatsApp**, concede acceso **Root** a *UpdateContacts* en tu gestor (en KernelSU Next / APatch actívalo en la pestaña *Superusuario* y pulsa **Root** en **Ajustes** para refrescar). Al tener Contactos + Root listos, el caché de WhatsApp se carga automáticamente.
4. Si vas a usar **Telegram**, abre **Ajustes → Telegram**, introduce tu `API ID` y `API Hash` e inicia sesión.
5. Usa **`WhatsApp`** (descarga HD) o **`Telegram`**, filtra por **`Foto distinta`** si quieres omitir fotos iguales, revisa cada contacto y pulsa **Aplicar**.

---

## Advertencia

Automatizar la apertura consecutiva de perfiles en WhatsApp puede activar límites temporales de la cuenta. Usa **lotes pequeños** y **pausas aleatorias** en **Ajustes**.

---

## Commits incluidos desde v1.0
- `d8d3da7` — Detect duplicate contact photos with applied records and perceptual dHash
- `2625acb` — Auto-scan WhatsApp cache on startup and streamline action, filter, and requirement UI

### Anterior: [v1.0](https://github.com/gatobolso/UpdateContacts/releases/tag/v1.0)
Lanzamiento inicial con escaneo de caché y descarga HD de WhatsApp (Root + autoactivación de accesibilidad + cierre limpio), integración de Telegram (TDLib), persistencia local con detección de cambios, selector multi-fuente, interfaz compacta e icono adaptativo renovado.
