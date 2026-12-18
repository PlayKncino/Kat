# Kat

Cliente no oficial de Telegram para Android, basado en [DrKLO/Telegram](https://github.com/DrKLO/Telegram) (GPL v2 o posterior).

- Id de la aplicación: `app.kat.messenger` (`app.kat.messenger.beta` en las versiones de prueba)
- Nombre, color y textos propios: `TMessagesProj/src/main/java/org/telegram/messenger/KatBranding.java`
- Iconos y logos: salen de `Tools/kat-logo.svg`; tras cambiarlo, `java Tools/KatBrand.java` los regenera todos

## Configuración privada (`local.properties`, fuera de git)

| Clave | Qué es |
| --- | --- |
| `KAT_API_ID`, `KAT_API_HASH` | Credenciales de https://my.telegram.org. Sin ellas no se puede iniciar sesión |
| `KAT_BRIDGE_KEY` | Clave compartida con @HeyKatAI (la misma que `KM_BRIDGE_KEY` en `lib/secrets.js` del bot). Firma los avisos de inicio de sesión para que nadie pueda pedir el regalo de bienvenida desde fuera de la app |
| `KAT_MAPS_KEY` | Opcional: clave de Google Maps para el mapa al compartir ubicación |
| `KAT_STORE_FILE`, `KAT_KEY_ALIAS`, `KAT_STORE_PASSWORD` | Firma de la versión release |

**Guarda una copia de `TMessagesProj/config/kat-release.keystore` y de su contraseña.** Si se pierden, no se
podrán publicar actualizaciones que se instalen sobre la versión anterior.

## Compilar

Necesita Android Studio, SDK 36, NDK 27.2.12479018 y CMake 3.22.1.

    gradlew :TMessagesProj_App:assembleAfatDebug      (pruebas)
    gradlew :TMessagesProj_App:assembleAfatRelease    (APK firmado, todas las arquitecturas)
    gradlew :TMessagesProj_App:assembleAfatRelease -PkatAbis=arm64-v8a -Pandroid.injected.build.abi=arm64-v8a -Pandroid.injected.testOnly=false    (solo móviles actuales, más rápido)
    gradlew :TMessagesProj_App:bundleBundleAfatRelease  (AAB para Google Play)

## Versión

La de Telegram más un número de Kat: `13.4.6.0`. Está en `gradle.properties`: `KAT_VERSION` (de 0 a 99) se queda en 0 hasta que la
app sea pública; desde entonces sube uno con cada actualización publicada y vuelve a 0 al cambiar `APP_VERSION_NAME` y `APP_VERSION_CODE`. El código interno que exige
Google Play (`7421` + `00` + un dígito) sale solo y siempre va en aumento.

## Notificaciones push

- Proyecto de Firebase: `kat-messenger-b6dc` ("Kat Messenger"), con las apps `app.kat.messenger` y `app.kat.messenger.beta`
- La configuración de la app está en `TMessagesProj_App/google-services.json`
- Telegram envía los avisos con la cuenta de servicio `kat-push`, subida en https://my.telegram.org/apps/fcm_service_account
- Copia local de esa clave: `private/kat-fcm-service-account.json` (fuera de git; no compartir). Para anularla, borrar la
  clave en Google Cloud > IAM > Cuentas de servicio, crear otra y volver a subirla

## Funciones propias de Kat

- ID y DC en el perfil: `ui/Cells/KatIdCell.java`, fila `katIdRow` en `ProfileActivity`; se quita en Ajustes de Kat
- Quitar «Suelta para ir al siguiente chat sin leer» (canales y temas): `KatConfig.isPullToNextChat` en `ChatActivity`, se elige en Ajustes de Kat
- "Detalles de mensaje" en el menú de un mensaje: `ui/Components/KatMessageDetailsSheet.java`, `OPTION_KAT_DETAILS` en `ChatActivity`
- Título "Kat Messenger" sobre los chats: es una imagen, `drawable/telegram_logo_2.xml`, generada por `Tools/KatBrand.java`
- "Acciones recientes" en los ⋮ del chat (administradores de supergrupos y canales): `kat_recent_actions` en `ChatActivity`
- Permisos, expulsados, administradores y acciones recientes junto al lápiz de la ficha: `kat_permissions`… en `ProfileActivity`; se esconden al deslizar para dejar ver el título
- Mensajes guardados y @HeyKatAI siempre arriba: `messenger/KatDefaultChats.java`, llamado desde `MessagesController.sortDialogs`. Es un fijado simulado y local: no se puede desfijar, y nada se envía al servidor
- Ajustes de @HeyKatAI (miniapp): en Ajustes, debajo de los de Kat Messenger, y al editar un grupo que administras (`ui/Components/KatGroupBotCell`, que si el bot falta o no es administrador sugiere agregarlo o nombrarlo); los abre `KatDefaultChats`
- Ajustes de Kat Messenger: `ui/KatSettingsActivity.java`; los valores se guardan con `messenger/KatConfig.java`
- Miniapp de @HeyKatAI junto a los ⋮ de la lista de chats: `katBotItem` en `DialogsActivity`
- Botón del bot junto al de adjuntar, escribe `@HeyKatAI ` al inicio del mensaje: `katBotButton` en `ChatActivityEnterView`; mientras se escribe es una burbuja sobre el de enviar (`BUTTON_KAT_BOT`); se quita en Ajustes de Kat
- Consultas inline que se perdían sin aviso o dejaban el panel abierto u oculto (fallos de Telegram): `MentionsAdapter` y `MentionsContainerView`, buscar `kat`/`Kat`
- Fila "Ajustes de Kat Messenger" en los ajustes de la miniapp de @HeyKatAI: `kat_request_app_info` y `kat_open_settings` en `BotWebViewContainer` (solo para ese bot); la fila está en `static/app.js` del bot, y en otros clientes no aparece
- Aviso al copiar un id o un dato de mensaje: `createKatCopyBulletin` en `BulletinFactory` (el de Telegram no sale en Android 12L o posterior)
- Pantalla de carga con el código morse animado (Android 12 o posterior): `drawable/tg_splash_320.xml`, generado por `Tools/KatBrand.java`
- Punto de estado en las fotos (lista de chats y grupos): `ui/Components/KatStatusDot.java`, dibujado en `DialogCell` y en `drawKatStatusDot` de `ChatActivity`; el verde de "en línea" sigue siendo el de Telegram
- Descargar sticker (original, PNG, GIF y, en los animados, JSON de Lottie): `ui/Components/KatStickerActions.java` y `KatStickerTools.java`, `OPTION_KAT_SAVE_STICKER` en `ChatActivity`. El GIF lo escribe `messenger/KatGifEncoder.java`. Telegram guarda los .tgs ya descomprimidos: para el original se vuelven a comprimir
- Crear sticker desde una foto (abre el editor de stickers de Telegram) o desde un GIF (hasta 3 s, con recorte): `OPTION_KAT_CREATE_STICKER`. El GIF se codifica a webm con `WebmEncoder.katCreate/katWrite` y se sube con `StickerMakerView` (`katHelperOnly`, y `VideoEditedInfo.katEncodedWebm` para que no lo vuelva a convertir)
- Copia de seguridad de los ajustes de Kat: `ui/Components/KatSettingsBackup.java`. Archivo `Kat Messenger Settings dd-mm-aa.json` (máximo 16 KB, solo claves conocidas con valores sí/no). En el chat, a ese archivo ya descargado se le añade el botón local "Aplicar ajustes" (`decorate`), que nunca se envía. Siempre se muestra qué cambiará antes de aplicar
- Restablecer los ajustes de Kat (con dos confirmaciones): `KatConfig.resetAll`. Cada ajuste nuevo debe añadirse a `KatConfig.DEFAULTS` para que entre en la copia y en el restablecimiento
- Insignias de rango de @HeyKatAI (creador, cofundador, administrador, moderador, usuario libre) junto a los boosts del nombre; al tocarlas se explican: `messenger/KatRoleBadges.java` (datos), `ui/Components/KatRoleBadgeSpan.java` (dibujo), `getKatRole`/`didPressKatRole` en `ChatMessageCell` y `ChatActivity`. Los datos se piden con una consulta inline oculta al bot, `kat:roles <id del grupo>` (no envía nada ni registra al bot en los recientes); el bot solo responde a miembros del grupo. Cada grupo se pregunta como mucho cada 30 min y la respuesta se guarda en el teléfono. Los administradores que pueden cambiar la info del grupo las apagan en Editar grupo (`kat:badges <id> 0|1`), en la miniapp (Staff) o en /settings; cada usuario puede ocultarlas en Ajustes de Kat
- Quitar un bot de los inline recientes (los que salen al escribir @): mantenerlo presionado; `katRemoveRecentInlineBot` en `MediaDataController`
- Insignia Pro (cohete) en la esquina de la foto de los grupos Pro de @HeyKatAI: `ui/Components/KatProBadge.java`, dibujada en `DialogCell`, `ChatAvatarContainer` y `ProfileActivity`. La visibilidad (todos, solo el staff, nadie) se elige en Editar grupo (`katProBadgeCell`), en la miniapp o en /settings; los datos llegan con `kat:probadge` en la misma consulta de las insignias
- Bienvenida de @HeyKatAI al iniciar sesión o crear cuenta, ficha de cambios tras actualizar y regalo de 15 días de tokens infinitos la primera vez: `messenger/KatWelcome.java` (llamado desde `LoginActivity.onAuthSuccess` y `DialogsActivity.onResume`). Usa consultas inline ocultas (`kat:hello`, `kat:alive`, `kat:changes`) firmadas con `KAT_BRIDGE_KEY`; el bot (`lib/kat_messenger.js`) decide y nunca da el regalo dos veces. Los cambios de cada versión se escriben en `CHANGES` de ese archivo del bot
- Widget "Chat de @HeyKatAI" para la pantalla de inicio (ajustable, con el fondo y los colores del tema): `messenger/KatBotWidgetProvider.java` y `KatBotWidgetService.java`, `layout/kat_bot_widget*.xml`. El campo de texto abre el chat; el micrófono abre `ui/KatWidgetVoiceActivity.java`, que graba y envía un audio sin abrir la app (un widget de Android no admite mantener presionado)

## Reglas de Telegram para clientes propios

- Usar un `api_id` propio; nunca el del repositorio oficial
- No llamarse Telegram ni usar su logo, y dejar claro que es un cliente no oficial
- Publicar el código fuente de Kat si se distribuye la app (GPL)
- Condiciones: https://core.telegram.org/api/terms

## Incorporar novedades de Telegram

    git fetch origin master --depth=1
    git merge origin/master
    git submodule update --init --recursive --depth=1
    java Tools/KatBrand.java
