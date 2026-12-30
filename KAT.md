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

El AAB de Google Play usa además `TMessagesProj/config/bundle/AndroidManifest.xml`, que quita «leer el registro de llamadas»
y «hacer llamadas» (Play solo los permite a apps de teléfono; sirven para entrar con una llamada perdida). Su clave de
subida es la misma de los APK (`kat-release.keystore`).

La versión de Play no vende nada (Play exige su propio cobro y no deja mandar a pagar por fuera):
`ApplicationLoader.isPlayStoreBuild()` (`BuildConfig.BUNDLE`) bloquea la compra de Premium y Stars como en los países
donde Telegram las bloquea, y `StarsController.openPaymentForm` rechaza los pagos a @HeyKatAI. A la Mini App de
@HeyKatAI se le añade `#…&katPlay=1` y ahí `static/app.js` del bot esconde la tienda de compras.

## Versión

La de Telegram más un número de Kat: `13.5.0.0`. Está en `gradle.properties`: `KAT_VERSION` (de 0 a 99) se queda en 0 hasta que la
app sea pública; desde entonces sube uno con cada actualización publicada y vuelve a 0 al cambiar `APP_VERSION_NAME` y `APP_VERSION_CODE`. El código interno que exige
Google Play (`7421` + `00` + un dígito) sale solo y siempre va en aumento.

## Notificaciones push

- Proyecto de Firebase: `kat-messenger-b6dc` ("Kat Messenger"), con las apps `app.kat.messenger` y `app.kat.messenger.beta`
- La configuración de la app está en `TMessagesProj_App/google-services.json`
- Telegram envía los avisos con la cuenta de servicio `kat-push`, subida en https://my.telegram.org/apps/fcm_service_account
- Copia local de esa clave: `private/kat-fcm-service-account.json` (fuera de git; no compartir). Para anularla, borrar la
  clave en Google Cloud > IAM > Cuentas de servicio, crear otra y volver a subirla

## Funciones propias de Kat

- Perfil fuera de la barra de abajo, arriba en Ajustes (`ID_KAT_PROFILE` en `SettingsActivity`; `MainTabsActivity` salta la pestaña); Ajustes de @HeyKatAI dentro de Ajustes de Kat
- Velocidad: descarga Desactivado/Activado/Extremo (`FileLoadOperation`, partes de 512 KB), subida acelerada (`FileUploadOperation`) y modo red lenta (`ApplicationLoader.isConnectionSlow`); en Ajustes de Kat
- Responder sin bajar si hay más de 10 mensajes debajo: `katKeepPlaceForReply` en `ChatActivity` (aviso con botón para bajar)
- Tamaño de stickers 50–150 %: `KatConfig.stickerScale()` en `ChatMessageCell`
- Favoritos de stickers sin límite de 5 (hasta 300 extra en el teléfono): `KatFaveStickers`, «Ver todos» en `EmojiView`
- Fila flotante (`KatFloatRow`): mantener el botón de stickers/emoji/GIF y deslizar para enviar uno reciente (`KatQuickPicker`); las opciones de @HeyKatAI (burbuja de la lista y gato del chat) con el nombre bajo cada icono
- Sticker de cita animado (webm de 3 s) si la cita lleva stickers animados: `exportAnimated` en `KatQuoteSticker`
- Insignia PRO en grupos públicos aunque no seas miembro (`KatRoleBadges` + `answerRoleBadgesQuery` del bot)
- ID y DC en el perfil: `ui/Cells/KatIdCell.java`, fila `katIdRow` en `ProfileActivity`; se quita en Ajustes de Kat
- Quitar «Suelta para ir al siguiente chat sin leer» (canales y temas): `KatConfig.isPullToNextChat` en `ChatActivity`, se elige en Ajustes de Kat
- "Detalles de mensaje" en el menú de un mensaje: `ui/Components/KatMessageDetailsSheet.java`, `OPTION_KAT_DETAILS` en `ChatActivity`
- Título "Kat Messenger" sobre los chats: es una imagen, `drawable/telegram_logo_2.xml`, generada por `Tools/KatBrand.java`
- "Acciones recientes" en los ⋮ del chat (administradores de supergrupos y canales): `kat_recent_actions` en `ChatActivity`
- Permisos, expulsados, administradores y acciones recientes junto al lápiz de la ficha: `kat_permissions`… en `ProfileActivity`; se esconden al deslizar para dejar ver el título
- Mensajes guardados y @HeyKatAI siempre arriba: `messenger/KatDefaultChats.java`, llamado desde `MessagesController.sortDialogs`. Es un fijado simulado y local: no se puede desfijar, y nada se envía al servidor
- Ajustes de @HeyKatAI (miniapp): en Ajustes, debajo de los de Kat Messenger, y al editar un grupo que administras (`ui/Components/KatGroupBotCell`, que si el bot falta o no es administrador sugiere agregarlo o nombrarlo); los abre `KatDefaultChats`
- Ajustes de Kat Messenger: `ui/KatSettingsActivity.java`; los valores se guardan con `messenger/KatConfig.java`
- Miniapp de @HeyKatAI en una burbuja sobre la de la cámara, en la lista de chats: `katBotButton` en `DialogsActivity`
- Cámara con la que se abre un video redondo (delantera, trasera o la última usada): `KatConfig.roundCameraToOpen`, en los chats y en las historias
- Fechas con formato (`tg-time`) en los mensajes enriquecidos: `katDateText` y `refreshRelativeDates` en `RichMessageLayout` (las relativas se actualizan solas desde `ChatMessageCell`); también en `ArticleViewer` y en las vistas previas (`MessageObject.formatRichText`)
- Botón del bot junto al de adjuntar, escribe `@HeyKatAI ` al inicio del mensaje: `katBotButton` en `ChatActivityEnterView`; mientras se escribe es una burbuja sobre el de enviar (`BUTTON_KAT_BOT`); se quita en Ajustes de Kat
- Consultas inline que se perdían sin aviso o dejaban el panel abierto u oculto (fallos de Telegram): `MentionsAdapter` y `MentionsContainerView`, buscar `kat`/`Kat`
- Fila "Ajustes de Kat Messenger" en los ajustes de la miniapp de @HeyKatAI: `kat_request_app_info` y `kat_open_settings` en `BotWebViewContainer` (solo para ese bot); la fila está en `static/app.js` del bot, y en otros clientes no aparece
- Aviso al copiar un id o un dato de mensaje: `createKatCopyBulletin` en `BulletinFactory` (el de Telegram no sale en Android 12L o posterior)
- Pantalla de carga con el código morse animado (Android 12 o posterior): `drawable/tg_splash_320.xml`, generado por `Tools/KatBrand.java`
- Punto de estado en las fotos (lista de chats y grupos): `ui/Components/KatStatusDot.java`, dibujado en `DialogCell` y en `drawKatStatusDot` de `ChatActivity`; el verde de "en línea" sigue siendo el de Telegram
- Descargar sticker (original, PNG, GIF y, en los animados, JSON de Lottie): `ui/Components/KatStickerActions.java` y `KatStickerTools.java`, `OPTION_KAT_SAVE_STICKER` en `ChatActivity`. El GIF lo escribe `messenger/KatGifEncoder.java`. Telegram guarda los .tgs ya descomprimidos: para el original se vuelven a comprimir
- Crear sticker desde una foto (abre el editor de stickers de Telegram) o desde un GIF (hasta 3 s, con recorte): `OPTION_KAT_CREATE_STICKER`. El GIF se codifica a webm con `WebmEncoder.katCreate/katWrite` y se sube con `StickerMakerView` (`katHelperOnly`, y `VideoEditedInfo.katEncodedWebm` para que no lo vuelva a convertir)
- Crear sticker de cita (el globo de un mensaje sin fondo, como sticker o PNG; con o sin el mensaje citado; seleccionando de 2 a 5 mensajes salen juntos, `kat_quote_sticker` en la barra de selección): `ui/Components/KatQuoteSticker.java`, `OPTION_KAT_QUOTE_STICKER` en `ChatActivity`. Dibuja una `ChatMessageCell` fuera de la vista con `MessageObject.katQuote`, que la pone como recibida y sin hora; el `delegate` propio solo da la etiqueta del miembro, no la insignia de rol, y los boosts se quitan en la copia del mensaje. El texto se recorta con «…» (`shorten`: 450 letras o 14 líneas; menos con medios o con varios mensajes) para que se pueda leer. No sale en chats protegidos, secretos ni en fotos de una sola vez
- Agregar un sticker a un pack propio o a uno nuevo, también los que no son de ningún pack: `ui/Components/KatStickerPacks.java`, `OPTION_KAT_ADD_TO_PACK` en `ChatActivity` y acción 1101 en `ContentPreviewViewer`. Si la referencia del archivo ha caducado la renueva `FileRefController` (un `Runnable` como segundo argumento)
- Ban, Kick, Mute y Warn en el menú de un mensaje de grupo (fila de iconos arriba): `ui/Components/KatModActions.java`, puesta en `ChatActivity.createMenu`. Solo en grupos donde está @HeyKatAI y para quien puede usar esos comandos; tras confirmar envían `/ban@HeyKatAI`… respondiendo al mensaje, o `/dban`… con la casilla de eliminarlo. Los permisos llegan en `s` dentro de `kat:roles` (`KatRoleBadges.canSanction`); el bot los vuelve a comprobar. No salen en mensajes propios, del bot ni de administradores
- Los mismos botones piden duración (Ban y Mute) y motivo: `/mute@HeyKatAI 45m motivo`; `perm` = para siempre y un `-` delante del motivo si su primera palabra podría confundirse con un tiempo o una persona. Quien solo puede borrar con `/del` ve «Eliminar» (`OPTION_KAT_BOT_DELETE`), que pregunta y envía `/del@HeyKatAI` (en un álbum, con los ids de todos sus mensajes). El bot dice qué puede hacer cada uno (`s` en `kat:roles`), solo si él mismo tiene esos permisos
- Botones de administrador en la cabecera del perfil (`katPermissionsItem`…): solo con la cabecera en reposo (`katHeaderCollapsed`), porque la foto y el nombre pasan por su sitio al moverse
- Copia de seguridad de los ajustes de Kat: `ui/Components/KatSettingsBackup.java`. Archivo `Kat Messenger Settings dd-mm-aa.json` (máximo 16 KB, solo claves conocidas con valores sí/no). En el chat, a ese archivo ya descargado se le añade el botón local "Aplicar ajustes" (`decorate`), que nunca se envía. Siempre se muestra qué cambiará antes de aplicar
- Restablecer los ajustes de Kat (con dos confirmaciones): `KatConfig.resetAll`. Cada ajuste nuevo debe añadirse a `KatConfig.DEFAULTS` para que entre en la copia y en el restablecimiento
- Datos al mantener presionada una foto en un grupo (ID, rol, desde cuándo está, grupos en común y conteo de mensajes): `ui/Components/KatPeerInfoView.java` dentro de `AvatarPreviewer`. Los conteos los da Telegram, no el bot: `messenger/KatMessageCounts.java`, una búsqueda por período; para los tipos se leen los mensajes de esa persona de 100 en 100 (Telegram no filtra por tipo y persona a la vez), y los números leídos se guardan en el dispositivo para seguir desde ahí. El conteo por tipo solo empieza con su botón (avisa que puede tardar) y se puede pausar. Pide una página a la vez, lee como máximo 10 000 mensajes por minuto (al llegar, espera a que pase el minuto), cuenta a una sola persona a la vez y hasta 10 conteos grandes al día; y, como una búsqueda da como máximo 10 000 resultados, empieza otra desde la fecha a la que llegó, y sigue aunque se cierre la foto (una persona a la vez). Se apaga en Ajustes de Kat
- Compartir un conteo (solo los totales, o también los tipos si ya se contaron) como imagen con la marca de Kat Messenger (al grupo o a Mensajes guardados): `KatPeerInfoView.createPicture` y `katInfoDelegate` en `ChatActivity`. Va «vía @HeyKatAI» (`messenger/KatCard.java` → acción `km_card` de la Mini App → `cardFromApp` en lib/kat_messenger.js del bot); como foto normal si el bot falla o el grupo no permite inline. Sin ID ni centro de datos
- Para no repetir conteos, `KatMessageCounts` deja los números (no los mensajes) en @HeyKatAI 7 días (consultas `kat:count get|put`) y quien cuente después lee solo lo que falta. Un conteo grande va a una página cada 420 ms, con 10 grandes al día por cuenta. El conteo por tipo es solo para quien tiene Tokens infinitos (`KatPlan`, consulta `kat:plan`)
- `/mensajes` de @HeyKatAI: si se escribe desde Kat Messenger (con cualquiera de sus variantes y los prefijos `/ . ? ;`), `messenger/KatStats.java` lo detecta al enviarse, cuenta los totales, dibuja la imagen (`KatPeerInfoView.draw`) y se la da al bot (`KatCard.giveToBot`), que la envía con mención. El botón «Contar por tipo» (`kmcount k <id>`) lo intercepta `SendMessagesHelper.sendCallback`: pide confirmación y, al terminar, el bot envía la imagen con los tipos. Desde otra aplicación, el bot muestra sus conteos generales y el botón avisa que hace falta Kat Messenger. Parte del bot: `lib/km_stats.js`.
- Mantener presionado el logo de Kat del campo de mensaje: `katShowTools` en `ChatActivity`. En grupos: «Mi conteo de mensajes», «Top del grupo», «Abrir la Mini App» y, para quien puede cambiar la info del grupo (`KatRoleBadges.canEdit`), «Ajustes del grupo». En otros chats: «Abrir la Mini App» y «Ajustes».
- Top del grupo: `messenger/KatGroupTop.java` (conteo), `ui/Components/KatTopSheet.java` (panel) y `KatTopView.java` (filas e imagen). Hasta 6000 mensajes en el periodo los lee todos; con más, toma 40 muestras repartidas por el periodo para saber quién escribe y pregunta a Telegram el número exacto de las 80 personas más activas (más las de tops anteriores). Un conteo a la vez, con pausas, el mismo máximo por minuto que los conteos por tipo y 15 tops grandes al día; sirve 10 minutos. Sin bots, cuentas eliminadas ni quienes se fueron
- Periodos que tiene un grupo: `messenger/KatGroupSpan.java` (fecha del primer mensaje visible y del último). Un periodo aparece solo si el grupo es al menos así de antiguo y tuvo mensajes en él; «Total» siempre. Se usa en el panel del top, en el conteo de cada persona y en los botones del bot (la app le manda `p` y `pp`).
- Tops guardados en el bot: `kat:top get|put` (`km_top:<grupo>:<periodo>`, ids en base 36, firmado). Duran 15 min (24 h), 3 h (7 días), 12 h (30 días), 3 días (año) y 7 días (total). Con uno guardado, `KatGroupTop` lee solo 8 páginas y pregunta por esas personas y las más activas de esas páginas.
- `/topmensajes` (y `/top`…): igual que `/mensajes`, con `KatStats` (`kat:stats take|rank`, botones `kmtop <periodo>`). Sin Kat Messenger, el bot avisa de que solo está aquí. Quién lo ve y quién lo envía: la misma pantalla de conteos del grupo (`top_rules:<chat>`, consulta `kat:tops`). Mientras cuenta, el mensaje del bot lo dice (`wait`) y luego ese mismo recibe la imagen; si la app no puede, lo avisa con `kat:stats fail <trabajo> <motivo>`. «Contar por tipo» funciona igual
- Iniciar sesión con token de bot: enlace en `PhoneView` de `LoginActivity` (`katShowBotLogin`, `auth.importBotAuthorization`). `messenger/KatBotAccount.java` dice si la cuenta es un bot: Telegram no les da lista de chats, historial, búsquedas ni consultas a otros bots, así que `MessagesController` no los pide y la lista se forma con lo que va llegando
- Quién ve y comparte los conteos de un grupo: editar grupo → «Conteos y top de mensajes» (`ui/KatGroupCountsActivity.java`, `KatRoleBadges`). Lo guarda el bot (`count_rules:<chat>`, consulta `kat:counts`, en su lib/roles.js); nunca limita al staff ni el conteo propio
- Responder en privado a un mensaje de grupo: `katReplyInPrivate` en `ChatActivity` (no sale si el grupo o el mensaje no se puede copiar ni reenviar)
- Reenviar sin citar: `OPTION_KAT_FORWARD_NO_QUOTE` y `katForwardNoQuote` en `ChatActivity`
- Insignias de rango de @HeyKatAI (creador, cofundador, administrador, moderador, usuario libre) junto a los boosts del nombre; al tocarlas se explican: `messenger/KatRoleBadges.java` (datos), `ui/Components/KatRoleBadgeSpan.java` (dibujo), `getKatRole`/`didPressKatRole` en `ChatMessageCell` y `ChatActivity`. Los datos se piden con una consulta inline oculta al bot, `kat:roles <id del grupo>` (no envía nada ni registra al bot en los recientes); el bot solo responde a miembros del grupo. Cada grupo se pregunta como mucho cada 30 min y la respuesta se guarda en el teléfono. Los administradores que pueden cambiar la info del grupo las apagan en Editar grupo (`kat:badges <id> 0|1`), en la miniapp (Staff) o en /settings; cada usuario puede ocultarlas en Ajustes de Kat En los grupos sin el bot, solo creador y administrador, con los datos de Telegram (`telegramRole`).
- Escribiendo `@HeyKatAI pregunta`, si el primer resultado es «Preguntar a Kat» (id `ask` del bot), la X que borra el texto es un botón de enviar que lo manda; pulsado antes de que llegue, espera y lo manda al llegar: `getKatAskState` en `MentionsAdapter`, `updateKatAsk`/`sendKatAsk` en `ChatActivity`, `setKatAsk` en `ChatActivityEnterView`.
- Quitar un bot de los inline recientes (los que salen al escribir @): mantenerlo presionado; `katRemoveRecentInlineBot` en `MediaDataController`
- Etiqueta pequeña «🚀 Grupo Pro» en la ficha de los grupos Pro de @HeyKatAI, justo bajo «N miembros» (`katCreateProChip` en `ProfileActivity`; el cohete es `ui/Components/KatProBadge.java`). Al tocarla sale una nota breve. Con la foto agrandada pasa al lado de «N miembros». Ya no se dibuja en la foto (ni en la lista ni en la cabecera del chat), por decisión del dueño (2026-12-18). La visibilidad (todos, solo el staff, nadie) se elige en Editar grupo (`katProBadgeCell`), en la miniapp o en /settings; los datos llegan con `kat:probadge` en la misma consulta de las insignias
- Bienvenida de @HeyKatAI al iniciar sesión o crear cuenta, ficha de cambios tras actualizar y regalo de 15 días de tokens infinitos la primera vez: `messenger/KatWelcome.java` (llamado desde `LoginActivity.onAuthSuccess` y `DialogsActivity.onResume`). Usa consultas inline ocultas (`kat:hello`, `kat:alive`, `kat:changes`) firmadas con `KAT_BRIDGE_KEY`; el bot (`lib/kat_messenger.js`) decide y nunca da el regalo dos veces. Los cambios de cada versión se escriben en `CHANGES` de ese archivo del bot
- Widget "Chat de @HeyKatAI" para la pantalla de inicio (ajustable, con el fondo y los colores del tema): `messenger/KatBotWidgetProvider.java` y `KatBotWidgetService.java`, `layout/kat_bot_widget*.xml`. El campo de texto abre el chat; el micrófono abre `ui/KatWidgetVoiceActivity.java`, que usa la escritura por voz de Android: el texto queda en el campo del widget y, al tocarlo, pasa al campo del chat para editarlo y enviarlo (`KatBotWidgetProvider.addDraft/takeDraft`). Con texto en el campo, el micrófono pasa a ser el botón de enviar y lo manda sin abrir la app (`ACTION_SEND`; `KatBotWidgetJob` mantiene la app despierta hasta la respuesta). «Pensando» (o el borrador en vivo del bot) sale como última fila, 30 s como mucho. Mientras carga, esqueleto que late (`kat_bot_widget_loading.xml`). Desde Android 12 los mensajes van dentro de la actualización (`RemoteCollectionItems`): no usar ahí `notifyAppWidgetViewDataChanged`, que en Android reciente repone el widget anterior

- Etiqueta «∞ Tokens infinitos» en el perfil de quien los tiene, como la de Grupo Pro: `katChipKind` en `ProfileActivity`, datos de `messenger/KatInfiniteUsers.java` (consulta `kat:inf <id>` al bot, que mira `isTokenFrozen`), dibujo `KatProBadge.drawInfinite`
- Reacción rápida: si el chat no permite la elegida, el doble toque usa la primera que permita (`KatConfig.REACTION_FALLBACK`, `katDoubleTapReaction` en `ChatActivity`). El interruptor está en `ReactionsDoubleTapManageActivity` (`katFallbackRow`), que también se abre desde Ajustes de Kat (`ID_QUICK_REACTION`): es la misma pantalla
- Traducir el texto de una imagen, como Lens: botón «Traducir» al copiar el texto (`KatOcr`), con `messages.translateText` de Telegram al idioma de la app; «Ver original» lo deshace. El lector de texto solo reconoce el alfabeto latino
- Insignia de rango en la lista de miembros, junto a la etiqueta del miembro como en los mensajes: `UserCell.katSetRoleBadge`, usado en `ProfileActivity` y `SharedMediaLayout`
- Eliminar inactivos (editar grupo, `ui/KatInactiveActivity.java` + `messenger/KatInactive.java`): Kat Messenger revisa a cada miembro (`messages.search` por persona y fecha) y manda la lista a @HeyKatAI (`kat:inactive <grupo> new|add|go|status|cancel`), que expulsa, banea o silencia de a poco (`inactiveBatchJob` en lib/kat_messenger.js) y avisa en el grupo. Nunca toca a administradores, moderadores, usuarios libres ni bots. Permiso propio del bot «Eliminar inactivos» (`inactive` en lib/roles.js): creador y cofundadores siempre; administradores y moderadores si se lo dan en Staff

## Idiomas

Los textos de Kat están en español, inglés, árabe, portugués (Brasil), ruso y chino simplificado; en los demás idiomas salen en inglés.

- Archivos: `res/values` (inglés), `values-es`, `values-ar`, `values-pt-rBR`, `values-ru` y `values-zh`. Un texto nuevo se escribe en los seis
- La app pide el portugués como `pt`: `GenerateLocalizationUtilsJavaTask` (buildSrc) le da el archivo de `pt-BR`
- En árabe, antes de `@HeyKatAI` va la marca invisible U+200E; sin ella la @ sale al otro lado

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

Después de unir, el código propio de Kat que use nombres viejos de clases TL (`TLRPC.TL_messages_getHistory`, `TLRPC.User`…) se pasa a
los generados (`TLMethod_messages_getHistory`, `TLGen_User`) con `node Tools/kat-tl-names.cjs` (la misma herramienta que
`Tools/tl_method_names.py` de Telegram, sin Python). Si Telegram agrega algo que Kat ya tenía, se queda lo de Telegram y solo
se pasan a él las opciones de Kat que no tenga. El número de Kat (`KAT_VERSION`) vuelve a 0.
