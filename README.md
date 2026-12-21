# UpdateContacts

Aplicación Android (Kotlin + Jetpack Compose + Material 3) para **actualizar las fotos de perfil de tus contactos** extrayéndolas desde **WhatsApp** (mediante acceso **root**) y **Telegram** (vía **TDLib** oficial).

> **Uso personal únicamente.** Esta app accede en modo solo lectura a los datos privados de WhatsApp mediante root y puede automatizar la apertura de perfiles para cachear fotos en alta calidad. No está pensada para publicarse en Google Play.

---

## Características actuales (Fase 1 · WhatsApp Root)

- **Escaneo rápido de caché (solo lectura con root):**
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
- **Actualización segura de contactos:**
  - Selecciona el `raw_contact_id` **editable** (prioriza cuentas Google/locales frente a cuentas de solo lectura como WhatsApp o Telegram).
  - Redimensiona y comprime cada imagen (máx. 720 px, JPEG < 450 KB) para respetar los límites de `ContactsProvider` / Binder.
- **Interfaz Material 3:**
  - Indicadores de estado interactivos (**Contactos**, **Root**, **Accesibilidad**).
  - Vista previa **foto actual → foto nueva** con origen (`Caché WA` / `HD WA`) y resolución.
  - Filtros (`Todos`, `Sin foto`, `Con foto nueva`, `Actualizados`), buscador y barra fija de **Seleccionar todos / Deseleccionar todos**.
  - Ajustes en *bottom sheet* (solo contactos sin foto, auto-aplicar en HD, omitir ya procesados, pausas aleatorias, espera máxima HD y tamaño de lote).
  - Diálogo de **Diagnóstico y logs** para comprobar rutas reales de WhatsApp y revisar el registro por contacto.
- **Telegram (TDLib oficial, sin root):**
  - Integrado mediante `io.github.tdlib-android` (`core` + `ktx`, TDLib 1.8.72, alineado a 16 KB).
  - Inicio de sesión completo desde la app con tus propias credenciales (`api_id` y `api_hash` de `my.telegram.org`), teléfono, código y verificación en dos pasos (2FA).
  - Descarga en modo solo lectura las fotos de perfil en alta resolución de tus contactos de Telegram (`GetContacts` → `GetUser` → `DownloadFile`).
  - **Comparación multi-fuente:** si un contacto tiene foto tanto en WhatsApp como en Telegram, elige automáticamente la de mayor resolución y permite **alternar el origen** tocando el badge (`⇄`).

---

## Requisitos

- **Android:** 8.0+ (`minSdk = 26`, `compileSdk = 37`, `targetSdk = 37`).
- **Root (solo para WhatsApp):** Magisk, KernelSU, **KernelSU Next** o APatch.
- **Telegram (opcional, sin root):** credenciales `api_id` y `api_hash` propias desde [my.telegram.org](https://my.telegram.org).
- **WhatsApp:** `com.whatsapp` y/o `com.whatsapp.w4b` instalados.
- **Permisos:**
  - `READ_CONTACTS` y `WRITE_CONTACTS`
  - `POST_NOTIFICATIONS` (Android 13+)
  - Servicio de accesibilidad **UpdateContacts - Asistente WhatsApp HD** (solo necesario para el modo *Descargar HD*).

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
2. **Concede acceso Root:**
   - **Magisk:** acepta el cuadro emergente cuando aparezca.
   - **KernelSU / KernelSU Next / APatch:** abre el gestor → pestaña **Superusuario** → activa **UpdateContacts** manualmente. Luego vuelve a la app y pulsa el badge **Root** (o el botón de recargar) hasta ver `Root OK`.
3. **Comprueba las rutas (recomendado la primera vez):**
   - Pulsa el icono de **terminal** en la barra superior → **Comprobar rutas WA**.
4. **Escanea la caché (rápido y seguro):**
   - Pulsa **Escanear caché** para recoger de inmediato las fotos que WhatsApp ya tiene en disco.
5. **Descarga fotos en HD (opcional):**
   - Activa **UpdateContacts - Asistente WhatsApp HD** en *Ajustes → Accesibilidad → Apps descargadas*.
   - *En Xiaomi / HyperOS (Android 14+):* si aparece bloqueado como **Configuración restringida**, entra en *Info de la app → Permitir configuración restringida*.
   - Selecciona los contactos deseados (o usa la barra **Seleccionar todos**), ajusta el tamaño de lote y las pausas en **Ajustes**, y pulsa **Descargar HD**.
   - Mantén el teléfono desbloqueado durante el proceso.
6. **Opcional · Telegram (sin root):**
   - Pulsa el badge **Config. Telegram** (o el botón **Telegram**).
   - Introduce tu `API ID` y `API Hash` de `my.telegram.org` → **API development tools**.
   - Inicia sesión con tu teléfono (`+prefijo...`), el código recibido y tu contraseña 2FA si la tienes activada.
   - Pulsa **Telegram** para descargar las fotos de perfil de tus contactos en Telegram.
7. **Aplica los cambios:**
   - Revisa la vista previa **antes → después** (si hay foto de WhatsApp y Telegram, toca el badge con `⇄` para alternar) y pulsa **Aplicar** en la barra inferior.

---

## Advertencias importantes

- **Riesgo de cuenta en WhatsApp:** automatizar la apertura de muchos perfiles seguidos infringe los Términos de Servicio de WhatsApp y puede provocar limitaciones temporales. Usa **lotes pequeños**, **pausas aleatorias** entre contactos y procesa solo los contactos que necesites.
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
│   ├── RootShellHelper.kt               # Wrapper de libsu y lanzamiento directo con am start
│   ├── WhatsAppRootScanner.kt           # Escaneo de caché, diffing HD y mapeo @lid
│   └── telegram/
│       ├── TelegramCredentialsStore.kt  # Persistencia local de api_id y api_hash
│       └── TelegramManager.kt           # Cliente TDLib (auth + descarga de fotos)
├── automation/
│   ├── AutomationBus.kt                 # Estado compartido, progreso y logs
│   ├── ProcessedContactsStore.kt        # Historial persistente de contactos procesados
│   ├── WhatsAppAccessibilityService.kt  # Detección de pantalla y pulsación de cabecera/avatar
│   └── SyncForegroundService.kt         # Bucle secuencial HD con notificación y botón Detener
└── ui/
    ├── MainViewModel.kt                 # Lógica de estado, selección y lotes
    ├── MainScreen.kt                    # Pantalla principal, barra Seleccionar todos, ajustes y logs
    └── theme/
        └── Theme.kt                     # Tema Material 3 (dynamic color y modo oscuro)
```

---

## Cómo funciona internamente

### Rutas inspeccionadas en WhatsApp (solo lectura)
Para `com.whatsapp` y `com.whatsapp.w4b` (bajo `/data/data/<pkg>/` y `/data/user/0/<pkg>/`):
- `files/Avatars`
- `files/Profile Pictures`
- `cache/Profile Pictures`
- `cache/avatars`
- `files/avatars`
- `/sdcard/Android/media/<pkg>/WhatsApp/Media/WhatsApp Profile Photos`
- `/sdcard/Android/media/<pkg>/WhatsApp Business/Media/WhatsApp Business Profile Photos`

### Flujo de captura HD por contacto
1. Toma un *snapshot* `(ruta, tamaño, fecha)` de las carpetas anteriores.
2. Lanza `am start -n <pkg>/.Conversation --es jid '<jid>' -f 0x10008000` (con respaldo vía MIME `vnd.android.cursor.item/vnd.com.whatsapp.profile` y `api.whatsapp.com`).
3. Espera explícitamente a `WhatsAppScreen.CONVERSATION` (si aparece `CHATS_LIST`, **no** pulsa la cabecera).
4. Toca la cabecera y espera a `WhatsAppScreen.CONTACT_INFO`.
5. Toca el avatar para que WhatsApp descargue la foto a pantalla completa.
6. Vigila la aparición o crecimiento de una imagen nueva en caché excluyendo rutas ya usadas en la misma sesión.
7. Copia el archivo a `cacheDir/wa_hd/`, opcionalmente lo aplica al contacto, cierra el visor y aplica la pausa aleatoria antes del siguiente contacto.
8. Al finalizar el lote, ejecuta un re-escaneo completo de la caché.

---

## Solución de problemas

- **El botón *Descargar HD* no inicia la sesión:** revisa la línea de aviso debajo de los botones o los badges superiores (**Contactos**, **Root**, **Accesibilidad**). Pulsando *Descargar HD* te guía al permiso que falte.
- **No detecta Root en KernelSU Next:** asegúrate de haber activado manualmente **UpdateContacts** en la pestaña *Superusuario* y pulsa el badge **Root** para refrescar la sesión (la app cierra cualquier shell cacheado sin root automáticamente).
- **Accesibilidad dice *"Conectando accesibilidad..."*:** desactiva y vuelve a activar el servicio en *Ajustes → Accesibilidad*, y en HyperOS comprueba que tenga *Configuración restringida* permitida.
- **Solo aparecen fotos `168×168` en el escaneo rápido:** son las miniaturas que WhatsApp guarda en `files/Avatars`. Usa el modo **Descargar HD** sobre esos contactos para forzar la carga en alta resolución.
- **Un contacto no abre el chat correcto:** abre el icono de **terminal** y comprueba la línea `Chat abierto [n/N]: esperado='...' | WA='...'` para verificar el nombre mostrado y el archivo capturado.

---

## Hoja de ruta

- [x] **Fase 1:** Base de contactos, escaneo rápido de caché de WhatsApp con root, automatización HD con accesibilidad y actualización por lotes.
- [x] **Fase 2:** Integración con **Telegram (TDLib)** como fuente adicional de fotos de perfil en alta resolución (sin root, con `api_id` y `api_hash` propios).
- [x] **Fase 3:** Selección y alternancia de origen (`WA caché` / `WA HD` / `Telegram`) por contacto y priorización automática por resolución.
