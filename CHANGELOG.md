# Changelog

Cambios destacados de UpdateContacts, del más reciente al más antiguo.
El formato se basa en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/).

## [1.2] - 2026-12-22

`versionCode` 3.

### Añadido
- Fotos de WhatsApp sin root en Android 11+: captura el avatar del chat con el servicio de accesibilidad.
- Detección de la silueta por defecto de WhatsApp, en tema claro y oscuro, para descartar contactos sin foto.
- Mosaico **Sin root** en Ajustes, con acceso directo a la guía de accesibilidad.
- Licencia MIT.

### Cambiado
- Sin root, los chats se abren por número de teléfono y se comprueba la cabecera para no capturar el chat anterior.
- Sin root, un contacto no se marca como procesado si falla la captura, y se puede reintentar.

### Eliminado
- Logs temporales de depuración y código de pruebas sin uso.

## [1.1] - 2026-12-22

`versionCode` 2.

### Añadido
- Detección de fotos duplicadas: historial de fotos aplicadas y comparación perceptual (dHash).
- Filtro **Foto distinta** e indicadores **Misma foto** y **= Actual**.
- Escaneo automático de la caché de WhatsApp al abrir la app o recargar los contactos (con root).

### Cambiado
- Un único botón **WhatsApp** sustituye a *WA caché* y *WA HD*.
- Las fotos que ya coinciden con la actual no se seleccionan solas.
- Barra de selección y filtros más compacta, y requisitos en una sola fila.

## [1.0] - 2026-12-22

Lanzamiento inicial (`versionCode` 1).

### Añadido
- Escaneo de la caché de WhatsApp y WhatsApp Business con root, en modo solo lectura.
- Descarga HD de WhatsApp abriendo cada conversación, con activación automática de la accesibilidad mediante root.
- Fotos de Telegram sin root mediante TDLib, con credenciales propias y 2FA.
- Elección entre la foto actual, la de WhatsApp y la de Telegram en cada contacto.
- Copia local de las fotos, con detección de cambios al volver a escanear.

[1.2]: https://github.com/gatobolso/UpdateContacts/releases/tag/v1.2
[1.1]: https://github.com/gatobolso/UpdateContacts/releases/tag/v1.1
[1.0]: https://github.com/gatobolso/UpdateContacts/releases/tag/v1.0
