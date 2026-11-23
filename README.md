# Fútbol Cerca 4.3.0

Proyecto Android Kotlin + Jetpack Compose + Firebase Authentication/Firestore + OpenStreetMap (osmdroid).

## Novedades 4.3.0
- Rediseño: encabezado verde con menú ☰, título centrado y pelota de avisos; pines de mapa (pelota = partido, busto = jugador); punto azul con tu ubicación; tarjetas "Partido en X km" y "Jugador disponible"; barra Inicio / Mis Partidos / Mi Perfil.
- Términos y Condiciones obligatorios al registrarse (usuarios existentes los aceptan al próximo ingreso). CodeMarket: codemarketmdz@gmail.com, Mendoza.
- Organizador: para crear partidos debe tener WhatsApp, alias verificado y dirección exacta cargados.
- Formatos de partido: Fútbol 3, 5, 7 y 11.
- Reglas: publicá el nuevo firestore.rules (el admin lee datos de contacto; el partido exige ownerAlias).

## Novedades 4.2.0
- Administrador: pantalla propia (Admin, Mapa, Partidos, Amigos), sin licencia, sin aparecer como jugador, sin invitaciones ni postulaciones.
- Licencias de jugador ($2.500/mes) y de organizador ($5.000/mes), mensual, trimestral (−10%) y anual (−20%). Quien ya pagó jugador y pasa a organizador paga solo la diferencia por los días que le quedan.
- Pedidos de licencia: llegan al administrador (aviso en la app + mail) y el código se genera desde la app con la clave privada cargada en su teléfono; se activa solo en el celular del usuario y además se puede mandar por WhatsApp.
- Perfil: días y horarios, posiciones con lista, género con color, dirección con ejemplo, ubicación actual con confirmación.
- Inicio: colores, tipografía futbolera, ojito en la contraseña, recuperar contraseña, se arregló el "cargando" al recrear una cuenta borrada.
- Firestore: `config/license` { pm, pq, pa, om, oq, oa } (números) cambia los precios; `config/admin` { uids: [...], mailKey: "clave de web3forms.com" } para administradores y mails.

## Novedades 4.1.0
- Todos se registran como Jugador. Para organizar partidos hay que pedirlo desde Perfil → "Organizar partidos": alias de la cuenta de cobro + DNI (frente y dorso) por WhatsApp al administrador.
- Pantalla de administración dentro de Perfil (solo para uids en `config/admin`): aprobar o rechazar solicitudes. Las reglas impiden que alguien se apruebe solo o cree partidos sin estar aprobado.
- **Paso obligatorio:** en Firestore crear el documento `config/admin` con el campo `uids` (array) y tu UID (se ve en Authentication → Usuarios), y publicar las reglas nuevas.

## Novedades 4.0.0
- **Licencias mensuales y trimestrales por celular** (ver sección *Licencias*), con **7 días de prueba gratis** por celular. En el encabezado se ve el tiempo restante (días y horas). En *Perfil → Licencia* están los planes, el precio, el ID del celular, el botón para pedirla por WhatsApp y el campo para activarla.
- **Pie con datos del creador**: CodeMarket y botón directo a WhatsApp 261 511-7220 (`https://wa.me/5492615117220`).
- **Mapa**: un dedo desplaza la pantalla y dos dedos mueven/acercan el mapa.
- **Confirmados visibles**: en cada partido y en cada invitación se ve quiénes ya están confirmados (con su valoración) antes de postularte o aceptar.
- **Ranking de jugadores** (pestaña Amigos), **historial de partidos** (Perfil → Mis partidos) y **recordatorio** unas 3 h antes de cada partido en el que estás confirmado o que organizás.
- Las valoraciones ahora se resumen en el perfil de cada jugador (promedio visible en el mapa, amigos y ranking).

## Licencias
- **Prueba gratis**: al abrir la app por primera vez en un celular se crea `devices/{ID}` en Firestore con la hora del servidor. No se puede editar ni borrar, así que reinstalar o crear otra cuenta en el mismo celular no reinicia los 7 días.
- **Código de licencia**: lo genera CodeMarket con `herramientas/generador-licencias.html` (se abre en el navegador, sin internet). Hay que cargar la **clave privada** (`clave-privada-codemarket.pem`, **no está en este proyecto y no debe subirse a GitHub**), el **ID del celular** del cliente (lo ve en Perfil → Licencia), el plan y la fecha. El código solo funciona en ese celular, se puede activar hasta 15 días después de generarlo y no se puede reutilizar. La app solo lleva la clave pública, por lo que no se puede fabricar un código válido sin la privada.
- **Renovación**: si la licencia sigue vigente, el código nuevo suma los días a continuación del vencimiento.
- **Hora**: se corrige con la hora del servidor y nunca retrocede, para que cambiar el reloj del teléfono no regale días.
- **Precios**: por defecto $5.000 mensual y $12.000 trimestral (valores de ejemplo). Se cambian sin recompilar creando en Firestore el documento `config/license` con los campos de texto `monthly` y `quarterly` (ej. `$7.500`).
- **Límite conocido**: no hay servidor de cobro; la activación se guarda en el teléfono (copia de seguridad automática de Android incluida). Si el cliente borra los datos de la app o la desinstala sin copia, hay que enviarle el código otra vez.

## Novedades 3.1.0
- **Valoraciones**: terminado el partido, los confirmados se valoran entre sí (puntualidad y nivel, 1 a 5 estrellas; una vez por persona y partido, no se puede editar). El promedio se ve en el mapa y en Amigos.
- **Chat del partido** entre el organizador y los confirmados.
- **Salir de un partido**: el jugador libera su lugar (vuelve una vacante y se avisa al organizador).
- **Anular partido**: el organizador lo cancela y se avisa a confirmados, postulados e invitados.
- **Filtros del mapa**: ver jugadores/partidos, formato (F5/F7), cuándo (hoy, mañana, fin de semana) y costo máximo.
- Los partidos desaparecen de las listas y del mapa 48 h después de su inicio.
- Reglas nuevas: `ratings`, `messages` y salida de partido (hay que volver a publicar `firestore.rules`).

## Novedades 3.0.0
- **Roles**: solo *Jugador* y *Capitán / Organizador* (se quitó "dueño de cancha"; las cuentas viejas de cancha pasan a Capitán).
- **Capitán**: ya no ve una lista de jugadores. Los ve en el mapa como puntos azules dentro de su zona; al tocar uno ve sus datos (y su WhatsApp si lo hizo público) y puede **invitarlo** a un partido suyo. Los jugadores que se postulan aparecen en *Pedidos*.
- **Red de jugadores**: desde el mapa se puede **seguir** a otro jugador; al aceptar son amigos. Desde *Amigos* se invitan entre sí a postularse a un partido; el invitado lo ve en *Invitaciones → Tus amigos te invitaron*.
- **Invitación completa**: muestra costo, dirección de la cancha, organizador, vacantes y **quiénes ya están confirmados** en el equipo, con Aceptar / Rechazar.
- **Avisos**: campana con contador + notificación del teléfono cuando llega una invitación, postulación, confirmación o solicitud de amistad. Con la app abierta o en segundo plano llegan al instante; con la app cerrada se revisan cada ~15 min (WorkManager). El aviso instantáneo con la app cerrada requiere Firebase Cloud Messaging + Cloud Functions (plan Blaze), no incluido.
- **WhatsApp**: cada usuario puede cargarlo en Perfil y elegir con un interruptor si se muestra a otros (mapa, partidos, equipo). Si está apagado queda guardado solo para él (`users/{uid}/private/contact`).
- Al publicar un partido se pide la **dirección** de la cancha (solo se muestra la zona en el mapa).
- Texto bajo el mapa en negrita y color oscuro; textos secundarios más legibles.

## Novedades 2.3.0
- Ícono de la app (cancha de fútbol) y recursos `res/` que faltaban.
- Pantalla solo vertical, pensada para celulares: chips y botones se acomodan en varias líneas, barra inferior con etiquetas cortas.
- Los formularios suben con el teclado y se pueden desplazar; la barra inferior se oculta mientras se escribe.
- El mapa se ajusta solo para mostrar todas las zonas, indica cuántos jugadores/partidos tienen zona y completa solas las zonas que quedaron sin coordenadas.
- Si Firestore rechaza una lectura (reglas sin publicar), aparece un cartel rojo con el error real en vez de quedar el mapa vacío.

## Novedades 2.2.0
- **Aceptar/rechazar ya no da PERMISSION_DENIED** (hay que publicar las reglas nuevas, ver abajo).
- **Conexión real jugador ↔ capitán/dueño**: al aceptar una postulación o invitación el jugador queda *confirmado* (`matches/{id}/participants`) y se descuenta una vacante; cuando llega a 0 el partido pasa a "COMPLETO".
  - El jugador ve en cada partido el estado de su postulación (pendiente / aceptada / rechazada) en tiempo real y un historial de invitaciones.
  - El organizador, en *Solicitudes*, ve por partido: confirmados, postulaciones (aceptar/rechazar) e invitaciones enviadas con su estado.
- **Mapa por zonas**: lo que se escribe en "Barrio, zona o dirección" se convierte (OpenStreetMap Nominatim) en un círculo. Los jugadores y partidos de la misma zona se agrupan en un solo círculo con un número; al tocarlo se ven quiénes son. Nunca se dibuja la dirección exacta (el círculo es de ≥ 600 m y el centro se redondea).

## Cambios anteriores
- Interfaz renovada con navegación inferior y tarjetas Material 3.
- Mapa OpenStreetMap integrado dentro de la app (no abre el navegador).
- Marcadores de jugadores y partidos que tengan coordenadas guardadas.
- Solicitud de permiso de ubicación y guardado de latitud/longitud aproximadas desde Perfil.
- Publicación de partidos en Firestore con fecha y hora mediante selectores nativos de calendario y reloj.
- Listado de partidos en tiempo real y postulaciones guardadas en Firestore.
- Selección de jugadores e invitaciones por partido; pantalla para responder invitaciones.
- Pantalla para revisar y aceptar/rechazar postulaciones.
- Reglas Firestore para usuarios, partidos, postulaciones e invitaciones.
- WhatsApp CodeMarket: +54 9 261 511-7220.

## IMPORTANTE: publicar las reglas de Firestore
Subir `firestore.rules` a GitHub **no cambia automáticamente** las reglas activas del proyecto Firebase. (Alternativa por consola: `firebase deploy --only firestore:rules`; el repo ya trae `firebase.json`.) Para que crear partidos, postularse e invitar jugadores funcione, hay que abrir Firebase Console → Firestore Database → Rules, reemplazar el contenido por `firestore.rules` y presionar **Publicar**. No cambies las reglas de Authentication.

## Mapa y privacidad
El mapa usa OpenStreetMap sin Google Maps ni facturación de Google. El usuario debe entrar en Perfil y tocar “Actualizar mi ubicación en el mapa”, aceptar el permiso y tener activada la ubicación del teléfono. Se guarda latitud/longitud del teléfono para mostrar un marcador; la interfaz pide además una zona/barrio aproximado. No se debe usar una dirección particular como zona pública.

Los marcadores solo pueden aparecer para cuentas que hayan guardado coordenadas. Los perfiles antiguos no tienen ubicación automáticamente: cada usuario debe actualizarla. Los mapas dependen de conexión a Internet para cargar las teselas de OpenStreetMap.

## Compilación
GitHub Actions ejecuta `gradle assembleDebug` y publica el artefacto `app-debug.apk`. La versión usa `applicationId` `com.futbolcerca.app`, `versionCode` 3 y `versionName` 2.1.0.

## Límites y verificación pendiente
Este código se preparó para corregir los problemas reportados, pero **no fue compilado ni probado contra el Firebase real en este entorno**. Hay que comprobar el resultado de GitHub Actions y luego probar registro, publicación, mapa, postulación e invitaciones con dos cuentas distintas. La prueba de 7 días y el sistema de licencias siguen sin validación segura ni panel de administración; no se presentan como funciones terminadas. No incluye almacenamiento de fotos/videos ni notificaciones push.

No se necesita Firebase Blaze, Google Maps billing, Cloud Functions ni un servidor pago para estas funciones básicas.
