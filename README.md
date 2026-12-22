# UpdateContacts

Aplicación Android (Kotlin + Jetpack Compose + Material 3) para **actualizar las fotos de perfil de tus contactos** extrayéndolas desde **WhatsApp** (en HD con **root**, o **sin root** en Android 11+ mediante accesibilidad) y **Telegram** (vía **TDLib** oficial).

> **Uso personal únicamente.** Esta app automatiza la apertura de chats de WhatsApp para obtener las fotos: con root lee en modo solo lectura sus datos privados; sin root captura el avatar de la pantalla del chat. No está pensada para publicarse en Google Play.

---

## Características actuales

### Con root o sin root

| | Con root | Sin root |
| --- | --- | --- |
| **Android** | 8.0+ | 11+ (API 30) |
| **Origen de la foto de WhatsApp** | Caché privada de WhatsApp | Captura del avatar en la barra superior del chat |
| **Resolución** | HD (`640×640` o más) | Baja (~`107×107` en pantallas 1080p) |
| **Escaneo automático de caché** | Sí | No |
| **Servicio de accesibilidad** | Solo para la descarga HD (la app intenta activarlo sola) | Necesario (se activa a mano) |
| **Telegram** | Sí | Sí |

- **Escaneo automático de caché (solo lectura con root):**
  - Se ejecuta en segundo plano al abrir la app o recargar los contactos.
  - Lee las fotos almacenadas localmente por **WhatsApp** (`com.whatsapp`) y **WhatsApp Business** (`com.whatsapp.w4b`) usando `libsu` con `FLAG_MOUNT_MASTER`.
  - Empareja imágenes con tu agenda por número normalizado, sufijo de dígitos y JID.
  - Intenta resolver identificadores `@lid` leyendo una **copia temporal** de `wa.db` (`+ -wal` / `-shm`) en modo solo lectura, sin modificar nunca la base de datos original.
  - Elige automáticamente la imagen de mayor resolución por contacto.
- **Descarga HD asistida (Root + `AccessibilityService`):**
  - Abre directamente cada chat por su JID con `am start` (`FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK`) para evitar quedarse en la lista de chats o repetir el chat anterior.
  - Detecta el estado real de la pantalla (`CONVERSATION`, `CONTACT_INFO`, `PHOTO_VIEWER`, `CHATS_LIST`, `DIALOG_OR_OTHER`) antes de pulsar cabecera o foto.
  - Compara instantáneas del caché antes y después de abrir cada perfil (*snapshot diffing*), evitando reutilizar un mismo archivo en dos contactos distintos durante la misma sesión.
  - Si WhatsApp ya tenía una foto HD cacheada para ese contacto, la rescata en lugar de omitirlo.
  - Al terminar el lote, re-escanea automáticamente la caché de WhatsApp.
  - Incluye servicio en primer plano con notificación persistente, botón **Detener** y control de **Pausa / Reanudar**.
- **Captura sin root (Android 11+, `AccessibilityService.takeScreenshot()`):**
  - Abre cada chat con `whatsapp://send?phone=...` y, si no se abre, lo reintenta con el perfil de WhatsApp del contacto.
  - Recorta el avatar de la barra superior de la conversación. Solo se guarda ese recorte, no la captura completa.
  - Detecta y descarta la silueta por defecto de WhatsApp, tanto en tema claro como oscuro.
  - Si una captura falla, el contacto no se marca como procesado y se puede reintentar.
- **Actualización segura de contactos:**
  - Selecciona el `raw_contact_id` **editable** (prioriza cuentas Google/locales frente a cuentas de solo lectura como WhatsApp o Telegram).
  - Redimensiona y comprime cada imagen (máx. 720 px, JPEG < 450 KB) para respetar los límites de `ContactsProvider` / Binder.
- **Detección de fotos duplicadas:**
  - Recuerda la última foto aplicada a cada contacto y compara las candidatas con la foto actual (dHash perceptual de 64 bits).
  - Las que ya coinciden se marcan como `Misma foto` / `= Actual` y no se seleccionan solas.
- **Interfaz Material 3:**
  - Botones **WhatsApp** y **Telegram** en la pantalla principal; requisitos y estado (**Contactos**, **Root** / **Sin root**, **Telegram**) en **Ajustes**.
  - Tarjetas **Actual**, **WhatsApp** y **Telegram** por contacto para comparar y elegir la foto.
  - Filtros (`Todos`, `Sin foto`, `Con foto nueva`, `Foto distinta`, `Actualizados`), buscador y selector **Todos / Quitar**.
  - Ajustes en *bottom sheet* (solo contactos sin foto, aplicar automáticamente en modo HD, omitir ya procesados, pausa aleatoria, espera máxima y tamaño de lote).
  - Diálogo de **Diagnóstico y logs** para comprobar rutas reales de WhatsApp y revisar el registro.
- **Telegram (TDLib oficial, sin root):**
  - Integrado mediante `io.github.tdlib-android` (`core` + `ktx`, TDLib 1.8.72, alineado a 16 KB).
  - Inicio de sesión completo desde la app con tus propias credenciales (`api_id` y `api_hash` de `my.telegram.org`), teléfono, código y verificación en dos pasos (2FA).
  - Descarga en modo solo lectura las fotos de perfil en alta resolución de tus contactos de Telegram (`GetContacts` → `GetUser` → `DownloadFile`).
  - **Comparación multi-fuente:** si un contacto tiene foto tanto en WhatsApp como en Telegram, elige automáticamente la de mayor resolución y permite **cambiar de origen** tocando la tarjeta de **WhatsApp** o **Telegram**.

---

## Requisitos

- **Android:** 8.0+ (`minSdk = 26`, `compileSdk = 37`, `targetSdk = 37`).
- **WhatsApp en HD (con root):** Magisk, KernelSU, **KernelSU Next** o APatch.
- **WhatsApp sin root:** Android 11+ y el servicio de accesibilidad activado.
- **Telegram (opcional, sin root):** credenciales `api_id` y `api_hash` propias desde [my.telegram.org](https://my.telegram.org).
- **WhatsApp:** `com.whatsapp` y/o `com.whatsapp.w4b` instalados.
- **Permisos:**
  - `READ_CONTACTS` y `WRITE_CONTACTS`
  - `POST_NOTIFICATIONS` (Android 13+)
  - Servicio de accesibilidad **UpdateContacts - Asistente WhatsApp HD** (necesario para la descarga HD con root y para la captura sin root; no hace falta para leer la caché ni para Telegram).

---

## Compilación

Abre el proyecto en Android Studio o compílalo desde la raíz con Gradle:

```bash
./gradlew :app:assembleDebug
```

En Windows (PowerShell):

```powershell
.\gradlew.bat :app:assembleDebug
```

> **Nota de SDK:** el proyecto usa **Compose BOM `2026.09.00`** para ser compatible con `android-37.0` (`compileSdk = 37`). Versiones más recientes como `2026.12.00` requieren `compileSdk = 37.1`.

### Dependencias principales
- **AGP:** `9.5.3` (con soporte built-in de Kotlin)
- **Kotlin Compose Plugin:** `2.5.0`
- **Jetpack Compose BOM:** `2026.09.00` (Material 3, Icons Extended)
- **libsu:** `6.0.0` (`core` e `io`, desde JitPack)
- **tdlib-android:** `0.1.6` (`core` y `ktx`, TDLib `1.8.72`, desde Maven Central)
- **Coroutines Android:** `1.11.0`

---

## Guía de uso

1. **Concede permisos:** abre la app y acepta **Notificaciones** y **Contactos**.
2. **Prepara WhatsApp** en **Ajustes** (icono de engranaje), según tu caso:
   - **Con root:**
     - **Magisk:** acepta el cuadro emergente cuando aparezca.
     - **KernelSU / KernelSU Next / APatch:** abre el gestor → pestaña **Superusuario** → activa **UpdateContacts** manualmente. Luego vuelve a la app y pulsa el botón **Recargar** hasta que el mosaico **Root** muestre `Activo`.
     - Recomendado la primera vez: pulsa el icono de **terminal** en la barra superior → **Comprobar rutas WA**.
   - **Sin root (Android 11+):**
     - Pulsa **Activar Acc.** en el mosaico **Sin root** y activa **UpdateContacts - Asistente WhatsApp HD** en *Ajustes → Accesibilidad → Apps descargadas*. El mosaico debe mostrar `Acc. activa`.
   - *En Xiaomi / HyperOS (Android 14+):* si el servicio aparece bloqueado como **Configuración restringida**, entra en *Info de la app → Permitir configuración restringida*.
3. **Obtén las fotos de WhatsApp:**
   - Con root, las fotos que WhatsApp ya tiene en caché se cargan solas al abrir la app.
   - Selecciona los contactos que quieras, o ninguno para que la app elija los pendientes según tus **Ajustes**, y pulsa **WhatsApp**.
   - Ajusta antes el tamaño de lote y las pausas en **Ajustes**.
   - Mantén el teléfono desbloqueado y no lo uses durante el proceso.
4. **Opcional · Telegram (sin root):**
   - Pulsa el botón **Telegram** (o el mosaico **Telegram** en **Ajustes**).
   - Introduce tu `API ID` y `API Hash` de `my.telegram.org` → **API development tools**.
   - Inicia sesión con tu teléfono (`+prefijo...`), el código recibido y tu contraseña 2FA si la tienes activada.
   - Pulsa **Telegram** para descargar las fotos de perfil de tus contactos en Telegram.
5. **Aplica los cambios:**
   - Compara las tarjetas de cada contacto (si hay foto de WhatsApp y de Telegram, toca la que prefieras) y pulsa **Aplicar** en la barra inferior.

---

## Advertencias importantes

- **Riesgo de cuenta en WhatsApp:** automatizar la apertura de muchos chats o perfiles seguidos, con o sin root, infringe los Términos de Servicio de WhatsApp y puede provocar limitaciones temporales. Usa **lotes pequeños**, **pausas aleatorias** entre contactos y procesa solo los contactos que necesites.
- **Privacidad de contactos:** si un contacto no tiene foto o la oculta por privacidad, la app no puede obtenerla y lo omitirá tras el tiempo de espera.
- **Cambios de UI en WhatsApp:** las futuras actualizaciones de WhatsApp pueden cambiar los IDs de vista internos; la app incluye heurísticas de respaldo y logs de diagnóstico para facilitarlo.

---

## Estructura del proyecto

```text
app/src/main/java/com/gatobolso/updatecontacts/
├── UpdateContactsApp.kt                 # Inicializa libsu (FLAG_MOUNT_MASTER)
├── MainActivity.kt                      # Edge-to-edge y permisos en runtime
├── model/
│   └── ContactModels.kt                 # Modelos de dominio, filtros y ajustes
├── data/
│   ├── PhoneNormalizer.kt               # Normalización de teléfonos y parseo de JIDs
│   ├── ContactsRepository.kt            # Lectura/escritura de contactos y compresión JPEG
│   ├── ImageSimilarityHelper.kt         # dHash perceptual para detectar fotos duplicadas
│   ├── SavedPhotosStore.kt              # Fotos guardadas e historial de fotos aplicadas
│   ├── RootShellHelper.kt               # Wrapper de libsu y lanzamiento directo con am start
│   ├── WhatsAppRootScanner.kt           # Escaneo de caché, diffing HD y mapeo @lid
│   └── telegram/
│       ├── TelegramCredentialsStore.kt  # Persistencia local de api_id y api_hash
│       └── TelegramManager.kt           # Cliente TDLib (auth + descarga de fotos)
├── automation/
│   ├── AutomationBus.kt                 # Estado compartido, progreso y logs
│   ├── ProcessedContactsStore.kt        # Historial persistente de contactos procesados
│   ├── WhatsAppAccessibilityService.kt  # Detección de pantalla, pulsaciones y captura del avatar sin root
│   └── SyncForegroundService.kt         # Bucle secuencial (con y sin root) con notificación y botón Detener
└── ui/
    ├── MainViewModel.kt                 # Lógica de estado, selección y lotes
    ├── MainScreen.kt                    # Pantalla principal, selección, filtros, ajustes y logs
    └── theme/
        └── Theme.kt                     # Tema Material 3 (dynamic color y modo oscuro)
```

---

## Cómo funciona internamente

### Rutas inspeccionadas en WhatsApp (con root, solo lectura)
Para `com.whatsapp` y `com.whatsapp.w4b` (bajo `/data/data/<pkg>/` y `/data/user/0/<pkg>/`):
- `files/Avatars`
- `files/Profile Pictures`
- `cache/Profile Pictures`
- `cache/avatars`
- `files/avatars`
- `/sdcard/Android/media/<pkg>/WhatsApp/Media/WhatsApp Profile Photos`
- `/sdcard/Android/media/<pkg>/WhatsApp Business/Media/WhatsApp Business Profile Photos`

### Flujo de captura HD por contacto (con root)
1. Toma un *snapshot* `(ruta, tamaño, fecha)` de las carpetas anteriores.
2. Lanza `am start -n <pkg>/.Conversation --es jid '<jid>' -f 0x10008000` (con respaldo vía MIME `vnd.android.cursor.item/vnd.com.whatsapp.profile` y `api.whatsapp.com`).
3. Espera explícitamente a `WhatsAppScreen.CONVERSATION` (si aparece `CHATS_LIST`, **no** pulsa la cabecera).
4. Toca la cabecera y espera a `WhatsAppScreen.CONTACT_INFO`.
5. Toca el avatar para que WhatsApp descargue la foto a pantalla completa.
6. Vigila la aparición o crecimiento de una imagen nueva en caché excluyendo rutas ya usadas en la misma sesión.
7. Copia el archivo a `cacheDir/wa_hd/`, opcionalmente lo aplica al contacto, cierra el visor y aplica la pausa aleatoria antes del siguiente contacto.
8. Al finalizar el lote, ejecuta un re-escaneo completo de la caché.

### Flujo de captura por contacto (sin root)
WhatsApp 2.26+ protege con `FLAG_SECURE` la *Info del contacto* y el visor de fotos, así que la app captura el avatar pequeño de la conversación:
1. Vuelve atrás desde la pantalla anterior de WhatsApp para no capturar el chat de otro contacto.
2. Abre el chat con `whatsapp://send?phone=...` (con respaldo vía MIME de perfil).
3. Espera a `WhatsAppScreen.CONVERSATION` y comprueba que la cabecera ya no es la del contacto anterior.
4. Captura la pantalla, recorta el avatar y descarta la silueta por defecto.
5. Guarda el recorte en `cacheDir/wa_screenshot/`, opcionalmente lo aplica al contacto y hace la pausa aleatoria antes del siguiente.

---

## Solución de problemas

- **El botón *WhatsApp* no inicia la sesión:** abre **Ajustes** y revisa los mosaicos **Contactos** y **Root** / **Sin root**. Sin root hace falta Android 11+ y el servicio de accesibilidad activado.
- **Las fotos de WhatsApp se ven con poca resolución sin root:** es el tamaño del avatar que muestra el chat. Para fotos en HD usa root, o Telegram si el contacto tiene foto allí.
- **"Captura fallida" en el registro sin root:** el contacto no se marca como procesado; vuelve a pulsar **WhatsApp** para reintentarlo.
- **No detecta Root en KernelSU Next:** asegúrate de haber activado manualmente **UpdateContacts** en la pestaña *Superusuario* y pulsa el botón **Recargar** para refrescar la sesión (la app cierra cualquier shell cacheado sin root automáticamente).
- **El servicio de accesibilidad no responde:** desactívalo y vuelve a activarlo en *Ajustes → Accesibilidad*, y en HyperOS comprueba que tenga *Configuración restringida* permitida.
- **Solo aparecen fotos `168×168` con root:** son las miniaturas que WhatsApp guarda en `files/Avatars`. Selecciona esos contactos y pulsa **WhatsApp** para forzar la carga en alta resolución.
- **Un contacto se omite:** abre el icono de **terminal** y busca su línea `Omitido: ...`, que indica el motivo (no está en WhatsApp, no abrió el chat, sin foto visible...).

---

## Hoja de ruta

- [x] **Fase 1:** Base de contactos, escaneo rápido de caché de WhatsApp con root, automatización HD con accesibilidad y actualización por lotes.
- [x] **Fase 2:** Integración con **Telegram (TDLib)** como fuente adicional de fotos de perfil en alta resolución (sin root, con `api_id` y `api_hash` propios).
- [x] **Fase 3:** Selección y alternancia de origen (`WA caché` / `WA HD` / `Telegram`) por contacto y priorización automática por resolución.
- [x] **Fase 4:** Detección de fotos duplicadas y escaneo automático de caché (v1.1).
- [x] **Fase 5:** Fotos de WhatsApp sin root en Android 11+ mediante accesibilidad (v1.2).

---

## Licencia

[MIT](LICENSE)
