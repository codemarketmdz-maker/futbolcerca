@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.futbolcerca.app

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Transaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import android.graphics.Typeface
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val db get() = FirebaseFirestore.getInstance()
private val auth get() = FirebaseAuth.getInstance()
private const val WHATSAPP = "https://wa.me/5492615117220"
private val Green = Color(0xFF123B2D)
private val Lime = Color(0xFFC6F36B)
private val Canvas = Color(0xFFF3F6F1)

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        TesterPing.registrar(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.rgb(18, 59, 45)))
        Configuration.getInstance().userAgentValue = packageName
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Green, secondary = Lime, background = Canvas)) { Root() } }
    }
}

/** Datos de administración (documento config/admin): quiénes son administradores y la clave del servicio de mails. */
private object AdminCfg {
    @Volatile var uids: List<String> = emptyList()
    @Volatile var mailKey: String = ""
    fun load(d: com.google.firebase.firestore.DocumentSnapshot?) {
        uids = (d?.get("uids") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        mailKey = d?.getString("mailKey") ?: ""
    }
}
private object PendingReg { @Volatile var name: String = ""; @Volatile var gender: String = ""; @Volatile var accepted: Boolean = false }

/** Avisa a los administradores: dentro de la app y por mail (si config/admin tiene mailKey de web3forms.com). */
private fun notifyAdmins(fromUid: String, title: String, body: String) {
    AdminCfg.uids.forEach { pushNotice(it, fromUid, title, body) }
    val key = AdminCfg.mailKey
    if (key.isBlank()) return
    Thread {
        try {
            val c = URL("https://api.web3forms.com/submit").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10000; c.readTimeout = 10000
            c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("Accept", "application/json")
            val json = JSONObject().put("access_key", key).put("subject", "Fútbol Cerca: $title").put("from_name", "Fútbol Cerca").put("message", body)
            c.outputStream.use { it.write(json.toString().toByteArray(Charsets.UTF_8)) }
            c.responseCode; c.disconnect()
        } catch (_: Exception) { }
    }.start()
}

/** Precios de licencia en pesos. Se pueden cambiar sin recompilar en Firestore: config/license { pm, pq, pa, om, oq, oa } (números). */
private data class Prices(val pm: Int = 2500, val pq: Int = 6750, val pa: Int = 24000, val om: Int = 5000, val oq: Int = 13500, val oa: Int = 48000) {
    fun of(tier: String, plan: String): Int = if (tier == "O") when (plan) { "M" -> om; "T" -> oq; else -> oa } else when (plan) { "M" -> pm; "T" -> pq; else -> pa }
}
private fun money(v: Int): String = "\$" + String.format(Locale("es", "AR"), "%,d", v)
private fun tierName(t: String) = if (t == "O") "organizador" else "jugador"

@Composable
private fun rememberPrices(): Prices {
    var p by remember { mutableStateOf(Prices()) }
    LaunchedEffect(Unit) {
        db.collection("config").document("license").get().addOnSuccessListener { d ->
            fun n(k: String): Int? = (d.get(k) as? Number)?.toInt()
            p = Prices(n("pm") ?: p.pm, n("pq") ?: p.pq, n("pa") ?: p.pa, n("om") ?: p.om, n("oq") ?: p.oq, n("oa") ?: p.oa)
        }
    }
    return p
}

/** Opción elegible que se resalta bien (verde fuerte con tilde) cuando está seleccionada. */
@Composable
private fun PickChip(selected: Boolean, text: String, onClick: () -> Unit) {
    val check: (@Composable () -> Unit)? = if (selected) { { Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) } } else null
    FilterChip(selected, onClick, label = { Text(text, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
        leadingIcon = check,
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF1FA34A), selectedLabelColor = Color.White, selectedLeadingIconColor = Color.White))
}

@Composable
private fun Root() {
    var user by remember { mutableStateOf(auth.currentUser) }
    var profile by remember { mutableStateOf<Map<String, Any>?>(null) }
    var liveRole by remember { mutableStateOf<String?>(null) }
    var adminUids by remember { mutableStateOf<List<String>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { user = it.currentUser; profile = null; liveRole = null }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }
    // Administradores (config/admin) y rol en vivo (para que al aprobarte como organizador se actualice sin reiniciar).
    DisposableEffect(user?.uid) {
        val u = user
        if (u == null) { adminUids = null; return@DisposableEffect onDispose { } }
        val r1 = db.collection("config").document("admin").addSnapshotListener { s, _ -> AdminCfg.load(s); adminUids = AdminCfg.uids }
        val r2 = db.collection("users").document(u.uid).addSnapshotListener { s, _ -> s?.getString("role")?.let { liveRole = it } }
        onDispose { r1.remove(); r2.remove() }
    }
    LaunchedEffect(user?.uid) {
        val u = user ?: return@LaunchedEffect
        loading = true
        fun loadProfile() {
            db.collection("users").document(u.uid).get()
                .addOnSuccessListener { snap ->
                    val d = snap.data
                    if (snap.exists() && d != null) { profile = d; loading = false }
                    else {
                        // Cuenta nueva (o perfil borrado): se crea el perfil acá, para no quedar cargando para siempre.
                        val nm = PendingReg.name.ifBlank { (u.email ?: "Jugador").substringBefore("@") }
                        val data = hashMapOf<String, Any>("displayName" to nm.trim(), "role" to "Jugador", "orgStatus" to "none", "verificationStatus" to "not_required", "createdAt" to Timestamp.now(), "trialStartedAt" to Timestamp.now(), "availability" to "A coordinar")
                        if (PendingReg.gender.isNotBlank()) data["gender"] = PendingReg.gender
                        if (PendingReg.accepted) { data["termsVersion"] = TERMS_VERSION; data["termsAcceptedAt"] = Timestamp.now() }
                        db.collection("users").document(u.uid).set(data)
                            .addOnSuccessListener {
                                // Se presenta al nuevo jugador a quienes ya estaban registrados.
                                db.collection("announcements").document(u.uid).set(mapOf("type" to "newPlayer", "uid" to u.uid, "name" to nm.trim(), "gender" to (data["gender"] as? String ?: ""), "createdAt" to Timestamp.now()))
                                PendingReg.name = ""; PendingReg.gender = ""; PendingReg.accepted = false; profile = data; loading = false
                            }
                            .addOnFailureListener { message = "No se pudo crear tu perfil: ${it.localizedMessage}"; loading = false }
                    }
                }
                .addOnFailureListener { message = it.localizedMessage ?: "No se pudo cargar el perfil"; loading = false }
        }
        // Si el administrador eliminó esta cuenta, no se vuelve a crear el perfil: se cierra la sesión.
        db.collection("deletedUsers").document(u.uid).get()
            .addOnSuccessListener { t ->
                if (t.exists()) { message = "El administrador eliminó tu cuenta. Si creés que es un error, comunicate con el soporte."; loading = false; auth.signOut() }
                else loadProfile()
            }
            .addOnFailureListener { loadProfile() }
    }
    when {
        user == null -> AuthScreen({ loading = it }, { message = it })
        loading || profile == null || adminUids == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Cargando…", color = Color(0xFF4A4A4A))
                TextButton(onClick = { auth.signOut(); profile = null }) { Text("Cancelar y volver al inicio") }
            }
        }
        else -> {
            val uid = user!!.uid
            val isAdmin = adminUids!!.contains(uid)
            val organizer = (liveRole ?: (profile!!["role"] as? String) ?: "Jugador") != "Jugador"
            val nm = profile!!["displayName"] as? String ?: ""
            if (profile!!["termsVersion"] != TERMS_VERSION) TermsGate({
                db.collection("users").document(uid).update(mapOf("termsVersion" to TERMS_VERSION, "termsAcceptedAt" to Timestamp.now()))
                    .addOnSuccessListener { profile = profile!! + mapOf("termsVersion" to TERMS_VERSION) }
                    .addOnFailureListener { message = "No se pudo guardar tu aceptación: ${it.localizedMessage}" }
            }, { auth.signOut(); profile = null })
            else LicenseHost(uid, user!!.email ?: "", nm, organizer, isAdmin, { message = it }, { auth.signOut(); profile = null }) { license, nowMs, deviceId, onLicense ->
                Home(uid, profile!!, license, nowMs, deviceId, user!!.email ?: "", isAdmin, onLicense, { message = it }) { auth.signOut(); profile = null }
            }
        }
    }
    if (message.isNotBlank()) AlertDialog(onDismissRequest = { message = "" }, title = { Text("Fútbol Cerca") }, text = { Text(message) }, confirmButton = { TextButton(onClick = { message = "" }) { Text("Aceptar") } })
}

@Composable
private fun TermsGate(onAccept: () -> Unit, onDecline: () -> Unit) {
    var checked by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Canvas).systemBarsPadding().padding(16.dp)) {
        Text("Términos y Condiciones", fontFamily = SportFont, fontSize = 28.sp, color = Green)
        Text("Para seguir usando Fútbol Cerca tenés que leer y aceptar los términos.", fontSize = 13.sp, color = Color(0xFF333333))
        Surface(shape = RoundedCornerShape(14.dp), color = Color.White, modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp)) {
            Text(TERMS_TEXT, fontSize = 12.sp, modifier = Modifier.verticalScroll(rememberScrollState()).padding(12.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked, { checked = it }); Text("Leí y acepto los Términos y Condiciones", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
        Button(enabled = checked, onClick = onAccept, modifier = Modifier.fillMaxWidth()) { Text("Aceptar y continuar") }
        TextButton(onClick = onDecline, modifier = Modifier.fillMaxWidth()) { Text("No acepto · Cerrar sesión") }
    }
}

@Composable
private fun fieldColors(accent: Color, tint: Color) = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = accent, unfocusedBorderColor = accent.copy(alpha = .6f), focusedLabelColor = accent, unfocusedLabelColor = accent,
    focusedContainerColor = tint, unfocusedContainerColor = tint, cursorColor = accent)

private val Orange = Color(0xFFFF6B00)
private val SportFont = androidx.compose.ui.text.font.FontFamily(Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC))

@Composable
private fun AuthScreen(setLoading: (Boolean) -> Unit, showMessage: (String) -> Unit) {
    var registering by remember { mutableStateOf(true) }
    var name by remember { mutableStateOf("") }
    var gender by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var accepted by remember { mutableStateOf(false) }
    var showTerms by remember { mutableStateOf(false) }
    if (showTerms) AlertDialog(onDismissRequest = { showTerms = false }, title = { Text("Términos y Condiciones") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 420.dp)) { Text(TERMS_TEXT, fontSize = 12.sp) } },
        confirmButton = { TextButton(onClick = { accepted = true; showTerms = false }) { Text("Acepto") } },
        dismissButton = { TextButton(onClick = { showTerms = false }) { Text("Cerrar") } })
    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFFE3F6D8), Canvas))).systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.Center) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF0E8A3E), Color(0xFF0A3D2A))))) {
            Column(Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.ic_cancha), null, tint = Color.Unspecified, modifier = Modifier.size(64.dp))
                Row {
                    Text("FÚTBOL ", color = Color.White, fontSize = 40.sp, fontFamily = SportFont, letterSpacing = 2.sp)
                    Text("CERCA", color = Lime, fontSize = 40.sp, fontFamily = SportFont, letterSpacing = 2.sp)
                }
                Text("⚽ Encontrá equipo. Jugá cerca. ⚽", color = Color(0xFFFFD54F), fontFamily = SportFont, fontSize = 16.sp, letterSpacing = 1.sp)
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(if (registering) "Crear cuenta" else "¡Bienvenido de vuelta!", fontFamily = SportFont, fontSize = 26.sp, color = Green)
        Spacer(Modifier.height(6.dp))
        if (registering) {
            OutlinedTextField(name, { name = it }, label = { Text("Nombre y apellido") }, leadingIcon = { Icon(Icons.Default.Person, null) }, singleLine = true, colors = fieldColors(Orange, Color(0xFFFFF1E6)), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Text("Género (para identificarte en el mapa)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Masculino", "Femenino", "Otro").forEach { PickChip(gender == it, it) { gender = it } } }
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(email, { email = it.trim() }, label = { Text("Correo electrónico") }, leadingIcon = { Icon(Icons.Default.Email, null) }, singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Email), colors = fieldColors(Color(0xFF1677C8), Color(0xFFE8F3FD)), modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(password, { password = it }, label = { Text("Contraseña · mínimo 6 caracteres") }, leadingIcon = { Icon(Icons.Default.Lock, null) }, singleLine = true,
            visualTransformation = if (showPass) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { IconButton(onClick = { showPass = !showPass }) { Icon(if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (showPass) "Ocultar contraseña" else "Ver contraseña") } },
            colors = fieldColors(Color(0xFF1FA34A), Color(0xFFE6F6EA)), modifier = Modifier.fillMaxWidth())
        if (!registering) TextButton(onClick = {
            if (email.isBlank()) { showMessage("Escribí tu correo arriba y tocá de nuevo \"Olvidé mi contraseña\"."); return@TextButton }
            auth.sendPasswordResetEmail(email.trim())
                .addOnSuccessListener { showMessage("Te enviamos un correo a ${email.trim()} para elegir una contraseña nueva. Mirá también en spam.") }
                .addOnFailureListener { showMessage("No se pudo enviar el correo: ${it.localizedMessage}") }
        }, modifier = Modifier.align(Alignment.End)) { Text("Olvidé mi contraseña", color = Color(0xFF1677C8), fontWeight = FontWeight.Bold) }
        if (registering) {
            Spacer(Modifier.height(6.dp))
            Text("Todos empiezan como jugadores. Si después querés organizar partidos, lo pedís desde tu Perfil.", fontSize = 13.sp, color = Color(0xFF3A3A3A))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(accepted, { accepted = it })
                Text("Acepto los ", fontSize = 13.sp)
                Text("Términos y Condiciones", color = Color(0xFF1677C8), fontWeight = FontWeight.Bold, fontSize = 13.sp, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline, modifier = Modifier.clickable { showTerms = true })
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = {
            if (email.isBlank() || password.length < 6 || (registering && (name.isBlank() || gender.isBlank()))) { showMessage("Completá tu nombre, tu género y el resto de los datos. La contraseña debe tener al menos 6 caracteres."); return@Button }
            if (registering && !accepted) { showMessage("Para crear tu cuenta tenés que aceptar los Términos y Condiciones."); return@Button }
            setLoading(true)
            if (registering) { PendingReg.name = name.trim(); PendingReg.gender = gender; PendingReg.accepted = true }
            val task = if (registering) auth.createUserWithEmailAndPassword(email.trim(), password) else auth.signInWithEmailAndPassword(email.trim(), password)
            task.addOnSuccessListener { setLoading(false) }
                .addOnFailureListener { setLoading(false); showMessage(it.localizedMessage ?: "Error de acceso") }
        }, colors = ButtonDefaults.buttonColors(containerColor = Orange, contentColor = Color.White), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(if (registering) "¡Crear mi cuenta!" else "Ingresar", fontFamily = SportFont, fontSize = 20.sp, letterSpacing = 1.sp)
        }
        TextButton(onClick = { registering = !registering }, modifier = Modifier.fillMaxWidth()) {
            Text(if (registering) "Ya tengo cuenta · Iniciar sesión" else "Crear cuenta nueva", textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold, color = Green, modifier = Modifier.fillMaxWidth())
        }
        Text("${License.TRIAL_DAYS} días de prueba gratis · Soporte y licencias CodeMarket", color = Color(0xFF3A3A3A), fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

private data class MatchData(val id: String, val title: String, val mode: String, val format: String, val dateLabel: String, val venue: String, val address: String, val zone: String, val price: String, val ownerUid: String, val ownerName: String, val ownerWhatsapp: String?, val playersNeeded: Int, val status: String, val lat: Double?, val lon: Double?, val zoneLat: Double?, val zoneLon: Double?, val zoneRadius: Double?, val eventAtMs: Long, val ownerAlias: String = "")
private data class AppUpdate(val code: Long, val name: String, val url: String, val notes: String)
private data class OrgRequest(val uid: String, val name: String, val alias: String, val note: String, val whatsapp: String)
private data class PlayerData(val uid: String, val name: String, val zone: String, val positions: String, val availability: String, val whatsapp: String?, val lat: Double?, val lon: Double?, val zoneLat: Double?, val zoneLon: Double?, val zoneRadius: Double?, val ratingCount: Long, val punctSum: Long, val levelSum: Long, val age: String = "", val gender: String = "")

// ---------- Zonas en el mapa ----------
private const val DEFAULT_CITY = "Mendoza"
private const val MIN_ZONE_RADIUS = 600.0     // metros: nunca se muestra un punto exacto
private const val MAX_ZONE_RADIUS = 2500.0
private const val SNAP_DEGREES = 0.004         // ~440 m: el centro del círculo se "redondea" para no delatar una dirección

// La app es para Mendoza: todo punto fuera de este recuadro se considera un error de carga y se corrige.
private const val MZA_LAT_MIN = -37.6
private const val MZA_LAT_MAX = -32.0
private const val MZA_LON_MIN = -70.6
private const val MZA_LON_MAX = -66.5
private const val MZA_CENTER_LAT = -32.8895
private const val MZA_CENTER_LON = -68.8458
private fun inMendoza(lat: Double?, lon: Double?): Boolean = lat != null && lon != null && lat in MZA_LAT_MIN..MZA_LAT_MAX && lon in MZA_LON_MIN..MZA_LON_MAX
private fun snapDeg(v: Double): Double = (v / SNAP_DEGREES).roundToInt() * SNAP_DEGREES

/** Lo único que ven los demás de tu dirección: la localidad/barrio, nunca calle ni número. */
private fun coarseZone(raw: String): String {
    val t = raw.trim()
    if (t.isBlank()) return ""
    val parts = t.split(',').map { it.trim() }.filter { it.isNotBlank() && it.none(Char::isDigit) && !it.equals("Argentina", true) && !it.equals("Mendoza", true) }
    return if (t.contains(',')) parts.lastOrNull() ?: DEFAULT_CITY else if (t.any(Char::isDigit)) DEFAULT_CITY else t
}

private fun genderColorInt(g: String): Int = when (g) {
    "Masculino" -> android.graphics.Color.rgb(30, 120, 230)
    "Femenino" -> android.graphics.Color.rgb(236, 64, 150)
    else -> android.graphics.Color.rgb(125, 95, 200)
}
private fun genderColor(g: String): Color = Color(genderColorInt(g))

private data class GeoZone(val lat: Double, val lon: Double, val radius: Double)
private data class MapItem(val isMatch: Boolean, val id: String, val uid: String?, val title: String, val detail: String, val lat: Double, val lon: Double, val radius: Double, val whatsapp: String?, val rating: String?, val gender: String = "", val avail: String = "")
private data class ZoneCluster(val lat: Double, val lon: Double, val radius: Double, val items: List<MapItem>)

private fun distMeters(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
    val dLat = Math.toRadians(bLat - aLat); val dLon = Math.toRadians(bLon - aLon)
    val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLon / 2).pow(2)
    return 2 * 6371000.0 * asin(sqrt(h))
}

/** Convierte un texto (barrio, zona o dirección) en un centro + radio usando OpenStreetMap Nominatim. */
private suspend fun geocodeZone(vararg queries: String): GeoZone? = withContext(Dispatchers.IO) {
    var attempts = 0
    for (raw in queries) {
        val q = raw.trim()
        if (q.isBlank()) continue
        if (attempts++ > 0) delay(1100) // Nominatim permite 1 consulta por segundo
        val full = if (q.contains(DEFAULT_CITY, ignoreCase = true)) q else "$q, $DEFAULT_CITY, Argentina"
        try {
            val url = URL("https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=ar&viewbox=-70.6,-32.0,-66.5,-37.6&bounded=1&q=" + URLEncoder.encode(full, "UTF-8"))
            val conn = url.openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", "FutbolCerca/2.2 (com.futbolcerca.app)")
            conn.connectTimeout = 8000; conn.readTimeout = 8000
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONArray(body)
            if (arr.length() > 0) {
                val o = arr.getJSONObject(0)
                val lat = o.getString("lat").toDouble(); val lon = o.getString("lon").toDouble()
                var radius = MIN_ZONE_RADIUS
                val bb = o.optJSONArray("boundingbox")
                if (bb != null && bb.length() == 4) {
                    val south = bb.getString(0).toDouble(); val north = bb.getString(1).toDouble(); val west = bb.getString(2).toDouble(); val east = bb.getString(3).toDouble()
                    val diag = distMeters(south, west, north, east)
                    radius = (diag / 2).coerceIn(MIN_ZONE_RADIUS, MAX_ZONE_RADIUS)
                }
                if (inMendoza(lat, lon)) return@withContext GeoZone(lat, lon, radius)
            }
        } catch (_: Exception) { }
    }
    // Respaldo: si el servicio de mapas no responde, se reconocen los departamentos del Gran Mendoza.
    val text = java.text.Normalizer.normalize(queries.joinToString(" ").lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    FALLBACK_ZONES.entries.firstOrNull { text.contains(it.key) }?.value
}

/** Siempre devuelve una zona dentro de Mendoza: texto -> GPS del celular -> centro de Mendoza. */
private suspend fun resolveZone(text: String, gpsLat: Double?, gpsLon: Double?): GeoZone {
    geocodeZone(text)?.let { return it }
    if (gpsLat != null && gpsLon != null && inMendoza(gpsLat, gpsLon)) return GeoZone(gpsLat, gpsLon, 1000.0)
    return GeoZone(MZA_CENTER_LAT, MZA_CENTER_LON, MAX_ZONE_RADIUS)
}

/** Posición del jugador en el mapa: zona cargada o GPS; si cae fuera de Mendoza se corrige. */
private fun PlayerData.mapZone(): GeoZone? {
    val la = zoneLat ?: lat; val lo = zoneLon ?: lon
    if (la == null || lo == null) return null
    if (inMendoza(la, lo)) return GeoZone(la, lo, zoneRadius ?: 700.0)
    if (lat != null && lon != null && inMendoza(lat, lon)) return GeoZone(lat, lon, 1000.0)
    return GeoZone(MZA_CENTER_LAT, MZA_CENTER_LON, MAX_ZONE_RADIUS)
}

private val FALLBACK_ZONES: Map<String, GeoZone> = linkedMapOf(
    "chacras de coria" to GeoZone(-33.0063, -68.8790, 1500.0),
    "dorrego" to GeoZone(-32.9172, -68.8031, 1200.0),
    "godoy cruz" to GeoZone(-32.9269, -68.8419, 2500.0),
    "guaymallen" to GeoZone(-32.8997, -68.7747, 2500.0),
    "las heras" to GeoZone(-32.8512, -68.8283, 2500.0),
    "lujan" to GeoZone(-33.0386, -68.8740, 2500.0),
    "maipu" to GeoZone(-32.9772, -68.7897, 2500.0),
    "lavalle" to GeoZone(-32.7216, -68.6000, 2500.0),
    "san martin" to GeoZone(-33.0812, -68.4700, 2500.0),
    "capital" to GeoZone(-32.8895, -68.8458, 2000.0),
    "ciudad de mendoza" to GeoZone(-32.8895, -68.8458, 2000.0),
    "mendoza" to GeoZone(-32.8895, -68.8458, 2500.0)
)

/** Agrupa personas/partidos que caen en la misma zona. Cada grupo se dibuja como un círculo con su cantidad. */
private fun buildZones(items: List<MapItem>): List<ZoneCluster> {
    class Group(var lat: Double, var lon: Double, var radius: Double, val members: MutableList<MapItem>)
    val groups = mutableListOf<Group>()
    items.forEach { item ->
        val g = groups.firstOrNull { distMeters(it.lat, it.lon, item.lat, item.lon) <= max(it.radius, item.radius) }
        if (g == null) groups += Group(item.lat, item.lon, item.radius, mutableListOf(item))
        else {
            g.members += item
            g.lat = g.members.map { it.lat }.average(); g.lon = g.members.map { it.lon }.average()
            g.radius = max(g.radius, item.radius)
        }
    }
    return groups.map { g ->
        val sLat = (g.lat / SNAP_DEGREES).roundToInt() * SNAP_DEGREES
        val sLon = (g.lon / SNAP_DEGREES).roundToInt() * SNAP_DEGREES
        val reach = g.members.maxOf { distMeters(sLat, sLon, it.lat, it.lon) + 350.0 }
        ZoneCluster(sLat, sLon, max(g.radius, reach).coerceAtMost(MAX_ZONE_RADIUS * 2), g.members.toList())
    }
}

private fun countIcon(context: Context, count: Int): BitmapDrawable {
    val size = 96
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = Green.toArgb(); canvas.drawCircle(size / 2f, size / 2f, size / 2f - 5f, paint)
    paint.style = Paint.Style.STROKE; paint.strokeWidth = 6f; paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(size / 2f, size / 2f, size / 2f - 5f, paint)
    paint.style = Paint.Style.FILL; paint.textAlign = Paint.Align.CENTER; paint.textSize = 46f; paint.isFakeBoldText = true
    canvas.drawText(count.toString(), size / 2f, size / 2f + 16f, paint)
    return BitmapDrawable(context.resources, bmp)
}

private data class AppRow(val uid: String, val name: String, val status: String, val whatsapp: String? = null)
private data class FriendRow(val uid: String, val name: String)
private data class FriendInvite(val id: String, val fromUid: String, val fromName: String, val matchId: String, val matchTitle: String)
private data class Notice(val id: String, val title: String, val body: String, val read: Boolean, val at: Long)

private fun normalizeWhatsapp(raw: String): String {
    val d = raw.filter(Char::isDigit).trimStart('0')
    return when { d.isBlank() -> ""; d.startsWith("54") -> d; d.length <= 10 -> "549$d"; else -> d }
}

/** Busto: azul para hombres, rosa para mujeres, violeta si no indicó género. */
private fun bustIcon(context: Context, gender: String): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val w = (40 * d).toInt(); val h = (44 * d).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = w / 2f; val hr = w * 0.2f; val hy = h * 0.32f
    val body = android.graphics.RectF(w * 0.1f, h * 0.58f, w * 0.9f, h * 1.6f)
    val hair = android.graphics.RectF(cx - hr * 1.2f, hy - hr * 1.15f, cx + hr * 1.2f, hy + hr * 2.0f)
    val base = genderColorInt(gender)
    val dark = android.graphics.Color.rgb((android.graphics.Color.red(base) * 0.7f).toInt(), (android.graphics.Color.green(base) * 0.7f).toInt(), (android.graphics.Color.blue(base) * 0.7f).toInt())
    // contorno blanco
    p.color = android.graphics.Color.WHITE; p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = 3.2f * d
    c.drawArc(body, 180f, 180f, true, p); c.drawCircle(cx, hy, hr, p)
    if (gender == "Femenino") c.drawRoundRect(hair, hr, hr, p)
    // figura de color
    p.style = Paint.Style.FILL
    if (gender == "Femenino") { p.color = dark; c.drawRoundRect(hair, hr, hr, p) }
    p.color = base
    c.drawArc(body, 180f, 180f, true, p); c.drawCircle(cx, hy, hr, p)
    return BitmapDrawable(context.resources, bmp)
}

/** Pelota de fútbol para los partidos. */
private fun ballIcon(context: Context): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val size = (36 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = size / 2f; val cy = size / 2f; val r = size / 2f - 2f * d
    p.color = android.graphics.Color.rgb(27, 156, 53); c.drawCircle(cx, cy, r + 1.5f * d, p)
    p.color = android.graphics.Color.WHITE; c.drawCircle(cx, cy, r - 1f * d, p)
    p.color = android.graphics.Color.rgb(20, 30, 25)
    val pent = android.graphics.Path()
    for (i in 0..4) { val a = Math.toRadians(-90.0 + 72 * i); val x = cx + (r * 0.34f * cos(a)).toFloat(); val y = cy + (r * 0.34f * sin(a)).toFloat(); if (i == 0) pent.moveTo(x, y) else pent.lineTo(x, y) }
    pent.close(); c.drawPath(pent, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d
    for (i in 0..4) {
        val a = Math.toRadians(-90.0 + 72 * i)
        c.drawLine(cx + (r * 0.34f * cos(a)).toFloat(), cy + (r * 0.34f * sin(a)).toFloat(), cx + (r * 0.72f * cos(a)).toFloat(), cy + (r * 0.72f * sin(a)).toFloat(), p)
    }
    p.style = Paint.Style.FILL
    for (i in 0..4) { val a = Math.toRadians(-54.0 + 72 * i); c.drawCircle(cx + (r * 0.86f * cos(a)).toFloat(), cy + (r * 0.86f * sin(a)).toFloat(), r * 0.17f, p) }
    return BitmapDrawable(context.resources, bmp)
}

/** Punto azul de "mi ubicación". */
private fun meIcon(context: Context): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val size = (26 * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp); val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = android.graphics.Color.WHITE; c.drawCircle(size / 2f, size / 2f, size / 2f - 1f, p)
    p.color = android.graphics.Color.rgb(20, 90, 235); c.drawCircle(size / 2f, size / 2f, size / 2f - 4f * d, p)
    return BitmapDrawable(context.resources, bmp)
}

/** Avisa a otro usuario: queda en su bandeja y le llega como notificación del teléfono. */
private fun pushNotice(toUid: String, fromUid: String, title: String, body: String) {
    if (toUid.isBlank() || toUid == fromUid) return
    db.collection("users").document(toUid).collection("notifications")
        .add(mapOf("fromUid" to fromUid, "title" to title, "body" to body, "read" to false, "notified" to false, "createdAt" to Timestamp.now()))
}

private fun openWhatsApp(context: Context, number: String) {
    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$number"))) } catch (_: Exception) { }
}

@Composable
private fun Home(uid: String, initial: Map<String, Any>, license: LicenseStatus, nowMs: Long, deviceId: String, email: String, isAdmin: Boolean, onLicense: (LicenseStatus) -> Unit, showMessage: (String) -> Unit, logout: () -> Unit) {
    val context = LocalContext.current
    var profile by remember { mutableStateOf(initial) }
    val role = if ((profile["role"] as? String ?: "Jugador") == "Jugador") "Jugador" else "Capitán"
    var tab by remember { mutableStateOf(if (isAdmin) "Admin" else if ((initial["role"] as? String ?: "Jugador") == "Jugador") "Mapa" else "Partidos") }
    var licReqs by remember { mutableStateOf(listOf<LicReq>()) }
    var menuOpen by remember { mutableStateOf(false) }
    var showTerms by remember { mutableStateOf(false) }
    var pendingOrg by remember { mutableStateOf(listOf<OrgRequest>()) }
    var allMatches by remember { mutableStateOf(listOf<MatchData>()) }
    var mapFilter by remember { mutableStateOf(MapFilter()) }
    var players by remember { mutableStateOf(listOf<PlayerData>()) }
    var friends by remember { mutableStateOf(listOf<FriendRow>()) }
    var notices by remember { mutableStateOf(listOf<Notice>()) }
    var history by remember { mutableStateOf(listOf<HistoryRow>()) }
    var selectedMatchId by remember { mutableStateOf<String?>(null) }
    var selectedZone by remember { mutableStateOf<ZoneCluster?>(null) }
    var syncError by remember { mutableStateOf<String?>(null) }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val myName = profile["displayName"] as? String ?: "Usuario"
    val myWhatsapp = profile["whatsapp"] as? String
    val friendIds = friends.map { it.uid }.toSet()
    val selfPlayer = PlayerData(uid, myName, profile["zone"] as? String ?: "", profile["positions"] as? String ?: "", "", myWhatsapp, null, null, null, null, null, (profile["ratingCount"] as? Number)?.toLong() ?: 0L, (profile["punctSum"] as? Number)?.toLong() ?: 0L, (profile["levelSum"] as? Number)?.toLong() ?: 0L)
    val ratingMap = (players + selfPlayer).mapNotNull { p -> ratingText(p.ratingCount, p.punctSum, p.levelSum)?.let { p.uid to it } }.toMap()
    val ranking = (players + selfPlayer).filter { it.ratingCount > 0L }.sortedWith(compareByDescending<PlayerData> { ratingScore(it) }.thenByDescending { it.ratingCount }).take(10)
    val unread = notices.count { !it.read }
    // Los partidos se ocultan 48 h después de su inicio.
    val matches = allMatches.filter { it.eventAtMs == 0L || it.eventAtMs > nowMs - 48L * 3600_000L }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(uid) {
        Notifier.ensureChannel(context)
        Notifier.schedule(context)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // GPS del celular: se guarda aproximado, para que el mapa quede en Mendoza aunque la dirección escrita sea errónea.
    val gpsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) requestCurrentLocation(context) { loc -> if (loc != null && inMendoza(loc.latitude, loc.longitude)) saveLocation(uid, loc) { _, done -> if (done) profile = profile + mapOf("lat" to snapDeg(loc.latitude), "lon" to snapDeg(loc.longitude)) } }
    }
    LaunchedEffect(uid) {
        if (isAdmin) return@LaunchedEffect
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) requestCurrentLocation(context) { loc -> if (loc != null && inMendoza(loc.latitude, loc.longitude)) saveLocation(uid, loc) { _, done -> if (done) profile = profile + mapOf("lat" to snapDeg(loc.latitude), "lon" to snapDeg(loc.longitude)) } }
        else if (profile["lat"] == null) gpsPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
    // Privacidad: si el perfil tenía una dirección con calle y número, pasa a privado y queda solo la localidad.
    LaunchedEffect(uid, profile["zone"], profile["zoneLat"]) {
        val z = (profile["zone"] as? String).orEmpty().trim()
        if (z.any(Char::isDigit) && profile["zoneLat"] != null) {
            val pub = coarseZone(z)
            db.collection("users").document(uid).collection("private").document("contact").set(mapOf("homeAddress" to z), SetOptions.merge())
                .addOnSuccessListener { db.collection("users").document(uid).update("zone", pub).addOnSuccessListener { profile = profile + mapOf("zone" to pub) } }
        }
    }
    // Presenta a los jugadores nuevos a todos los que ya estaban registrados.
    DisposableEffect(uid) {
        val prefs = context.getSharedPreferences("fc_ann", Context.MODE_PRIVATE)
        val created = (initial["createdAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
        val reg = db.collection("announcements").orderBy("createdAt", Query.Direction.DESCENDING).limit(20).addSnapshotListener { snap, _ ->
            val seen = prefs.getLong("seen", created)
            var maxSeen = seen
            snap?.documents.orEmpty().forEach { d ->
                val at = d.getTimestamp("createdAt")?.toDate()?.time ?: return@forEach
                val newUid = d.getString("uid") ?: return@forEach
                if (at <= seen) return@forEach
                maxSeen = max(maxSeen, at)
                if (newUid == uid) return@forEach
                val nm = d.getString("name").orEmpty().ifBlank { "Una persona nueva" }
                val g = d.getString("gender").orEmpty()
                val title = when (g) { "Femenino" -> "¡Nueva jugadora en Fútbol Cerca! ⚽"; "Masculino" -> "¡Nuevo jugador en Fútbol Cerca! ⚽"; else -> "¡Nuevo integrante en Fútbol Cerca! ⚽" }
                val ref = db.collection("users").document(uid).collection("notifications").document("ann_$newUid")
                ref.get().addOnSuccessListener { ex ->
                    if (!ex.exists()) ref.set(mapOf("fromUid" to uid, "title" to title, "body" to "$nm se sumó a la comunidad. ¡Dale la bienvenida y fijate su horario en el mapa!", "read" to false, "notified" to false, "createdAt" to Timestamp.now()))
                }
            }
            if (maxSeen > seen) prefs.edit().putLong("seen", maxSeen).apply()
        }
        onDispose { reg.remove() }
    }
    // Aviso de licencia: últimos 5 días (prueba o licencia paga).
    val licPaid = license.licenseUntil > nowMs
    val licLeftMs = (if (licPaid) license.licenseUntil else license.trialEnd) - nowMs
    val licWarn = !isAdmin && licLeftMs > 0L && licLeftMs <= 5L * 24 * 3600_000L
    val licDaysLeft = ((licLeftMs + 86_399_999L) / 86_400_000L).toInt()
    LaunchedEffect(licWarn, licDaysLeft, licPaid) {
        if (licWarn) {
            val prefs = context.getSharedPreferences("fc_lic", Context.MODE_PRIVATE)
            val key = (if (licPaid) "paid_" else "trial_") + licDaysLeft
            if (!prefs.getBoolean(key, false)) {
                prefs.edit().putBoolean(key, true).apply()
                Notifier.show(context, 7001, "⏳ Quedan pocos días", if (licPaid) "Tu licencia vence en $licDaysLeft ${if (licDaysLeft == 1) "día" else "días"}. Renovala para no perder el acceso." else "Tu prueba gratis termina en $licDaysLeft ${if (licDaysLeft == 1) "día" else "días"}. Activá tu licencia para seguir usando Fútbol Cerca.")
            }
        }
    }
    // Avisa cuando el administrador publica una versión nueva de la app.
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    var updateDialog by remember { mutableStateOf(false) }
    fun openUpdate(url: String) {
        if (!url.startsWith("http")) showMessage("Todavía no hay enlace de descarga. Probá de nuevo en un rato.")
        else try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { showMessage("No se pudo abrir el enlace de descarga.") }
    }
    // Cada 30 minutos (y al abrir la app) se mira en GitHub si hay una versión más nueva que la instalada.
    LaunchedEffect(uid) {
        val prefs = context.getSharedPreferences("fc_upd", Context.MODE_PRIVATE)
        while (true) {
            val rel = Notifier.latestRelease()
            if (rel != null) {
                if (rel.code > Notifier.installedVersion(context).first) {
                    update = AppUpdate(rel.code, rel.name, rel.url, "")
                    if (prefs.getLong("dialog", 0L) < rel.code) { prefs.edit().putLong("dialog", rel.code).apply(); updateDialog = true }
                    if (prefs.getLong("notified", 0L) < rel.code) {
                        prefs.edit().putLong("notified", rel.code).apply()
                        Notifier.show(context, 7002, "📲 Nueva versión de Fútbol Cerca", "Ya está disponible la versión ${rel.name}. Abrí la app para descargarla.")
                    }
                } else update = null
            }
            delay(30 * 60_000L)
        }
    }
    // Autoreparación: zona escrita pero sin coordenadas.
    LaunchedEffect(uid, profile["zone"]) {
        val z = (profile["zone"] as? String).orEmpty().trim()
        if (z.isNotBlank() && profile["zoneLat"] == null) {
            val g: GeoZone? = geocodeZone(z) ?: resolveZone(z, (profile["lat"] as? Number)?.toDouble(), (profile["lon"] as? Number)?.toDouble())
            if (g != null) {
                db.collection("users").document(uid).set(mapOf("zoneLat" to g.lat, "zoneLon" to g.lon, "zoneRadius" to g.radius), SetOptions.merge())
                profile = profile + mapOf("zoneLat" to g.lat, "zoneLon" to g.lon, "zoneRadius" to g.radius)
            }
        }
    }
    val healedMatches = remember { mutableSetOf<String>() }
    LaunchedEffect(matches) {
        matches.filter { it.ownerUid == uid && it.zoneLat == null && it.zone.isNotBlank() && healedMatches.add(it.id) }.forEach { m ->
            val g = geocodeZone("${m.address}, ${m.zone}", "${m.venue}, ${m.zone}", m.zone)
            if (g != null) db.collection("matches").document(m.id).set(mapOf("zoneLat" to g.lat, "zoneLon" to g.lon, "zoneRadius" to g.radius), SetOptions.merge())
        }
    }
    DisposableEffect(uid) {
        val regs = mutableListOf<ListenerRegistration>()
        regs += db.collection("matches").whereIn("status", listOf("open", "full")).addSnapshotListener { snap, e ->
            if (e != null) syncError = "Partidos: ${e.localizedMessage}" else {
                syncError = null
                allMatches = snap?.documents.orEmpty().map { d ->
                    MatchData(d.id, d.getString("title") ?: "Partido", d.getString("mode") ?: "Mixto", d.getString("format") ?: "Fútbol 5", d.getString("dateLabel") ?: d.getString("dateTime") ?: "", d.getString("venue") ?: "", d.getString("address") ?: "", d.getString("zone") ?: "", d.getString("price") ?: "", d.getString("ownerUid") ?: "", d.getString("ownerName") ?: "", d.getString("ownerWhatsapp"), (d.getLong("playersNeeded") ?: 1L).toInt(), d.getString("status") ?: "open", d.getDouble("lat"), d.getDouble("lon"), d.getDouble("zoneLat"), d.getDouble("zoneLon"), d.getDouble("zoneRadius"), d.getTimestamp("eventAt")?.toDate()?.time ?: 0L, d.getString("ownerAlias") ?: "")
                }
            }
        }
        regs += db.collection("users").whereEqualTo("role", "Jugador").addSnapshotListener { snap, e ->
            if (e != null) syncError = "Jugadores: ${e.localizedMessage}" else players = snap?.documents.orEmpty().mapNotNull { d ->
                if (d.id == uid || AdminCfg.uids.contains(d.id)) null else PlayerData(d.id, d.getString("displayName") ?: "Jugador", coarseZone(d.getString("zone") ?: "").ifBlank { "Zona no indicada" }, d.getString("positions") ?: "Sin posición", d.getString("availability") ?: "Sin disponibilidad", d.getString("whatsapp"), d.getDouble("lat"), d.getDouble("lon"), d.getDouble("zoneLat"), d.getDouble("zoneLon"), d.getDouble("zoneRadius"), d.getLong("ratingCount") ?: 0L, d.getLong("punctSum") ?: 0L, d.getLong("levelSum") ?: 0L, (d.get("age") as? Number)?.toInt()?.toString() ?: "", d.getString("gender") ?: "")
            }
        }
        regs += db.collection("users").document(uid).collection("friends").addSnapshotListener { snap, e ->
            if (e == null) friends = snap?.documents.orEmpty().map { FriendRow(it.id, it.getString("name") ?: "Jugador") }
        }
        regs += db.collection("users").document(uid).collection("notifications").orderBy("createdAt", Query.Direction.DESCENDING).limit(50).addSnapshotListener { snap, e ->
            if (e == null && snap != null) {
                notices = snap.documents.map { Notice(it.id, it.getString("title") ?: "", it.getString("body") ?: "", it.getBoolean("read") == true, it.getTimestamp("createdAt")?.toDate()?.time ?: 0L) }
                snap.documents.filter { it.getBoolean("notified") != true && !it.metadata.hasPendingWrites() }.forEach { d ->
                    Notifier.show(context, d.id.hashCode(), d.getString("title") ?: "Fútbol Cerca", d.getString("body") ?: "")
                    d.reference.update("notified", true)
                }
            }
        }
        regs += db.collection("users").document(uid).addSnapshotListener { snap, e ->
            if (e == null && snap != null && snap.exists()) profile = profile + (snap.data ?: emptyMap<String, Any>()).filterKeys { it == "ratingCount" || it == "punctSum" || it == "levelSum" || it == "role" || it == "orgStatus" || it == "orgAlias" || it == "orgNote" }
        }
        regs += db.collection("users").document(uid).collection("history").orderBy("eventAt", Query.Direction.DESCENDING).limit(50).addSnapshotListener { snap, e ->
            if (e == null) history = snap?.documents.orEmpty().map { HistoryRow(it.id, it.getString("title") ?: "Partido", it.getString("dateLabel") ?: "", it.getString("venue") ?: "", it.getString("zone") ?: "", it.getString("ownerName") ?: "", it.getTimestamp("eventAt")?.toDate()?.time ?: 0L) }
        }
        onDispose { regs.forEach { it.remove() } }
    }
    // Recordatorio unas horas antes de cada partido en el que estoy confirmado o que organizo.
    LaunchedEffect(history, matches) {
        history.filter { it.eventAtMs > System.currentTimeMillis() }.forEach { Notifier.scheduleReminder(context, it.id, uid, it.title, it.eventAtMs) }
        matches.filter { it.ownerUid == uid && it.eventAtMs > System.currentTimeMillis() }.forEach { Notifier.scheduleReminder(context, it.id, uid, it.title, it.eventAtMs) }
    }
    // Administración: solicitudes de organizador y pedidos de licencia pendientes.
    DisposableEffect(isAdmin) {
        if (!isAdmin) return@DisposableEffect onDispose { }
        val r1 = db.collection("users").whereEqualTo("orgStatus", "pending").addSnapshotListener { snap, e ->
            if (e == null) pendingOrg = snap?.documents.orEmpty().map { OrgRequest(it.id, it.getString("displayName") ?: "Sin nombre", it.getString("orgAlias") ?: "", it.getString("orgNote") ?: "", it.getString("orgWhatsapp") ?: "") }
        }
        val r2 = db.collection("licenseRequests").whereEqualTo("status", "pending").addSnapshotListener { snap, e ->
            if (e == null) licReqs = snap?.documents.orEmpty().map { LicReq(it.id, it.getString("uid") ?: "", it.getString("name") ?: "", it.getString("email") ?: "", it.getString("deviceId") ?: "", it.getString("plan") ?: "M", it.getString("tier") ?: "J", (it.get("price") as? Number)?.toInt() ?: 0, (it.get("days") as? Number)?.toInt() ?: 0, it.getString("whatsapp") ?: "") }
        }
        onDispose { r1.remove(); r2.remove() }
    }
    val tabs = if (isAdmin) listOf("Admin", "Mapa", "Partidos", "Amigos") else if (role == "Jugador") listOf("Mapa", "Partidos", "Invitaciones", "Amigos", "Perfil") else listOf("Partidos", "Mapa", "Solicitudes", "Publicar", "Perfil")
    fun tabLabel(t: String) = when (t) { "Solicitudes" -> "Pedidos"; "Publicar" -> "Crear"; "Invitaciones" -> "Invitac."; else -> t }
    update?.let { up ->
        if (updateDialog) AlertDialog(
            onDismissRequest = { updateDialog = false },
            title = { Text("📲 Hay una versión nueva") },
            text = { Text("Versión ${up.name}" + (if (up.notes.isNotBlank()) "\n\n${up.notes}" else "") + "\n\nDescargala e instalala para tener las últimas mejoras. Si Android te lo pide, permití instalar desde este origen.") },
            confirmButton = { TextButton(onClick = { updateDialog = false; openUpdate(up.url) }) { Text("Descargar") } },
            dismissButton = { TextButton(onClick = { updateDialog = false }) { Text("Más tarde") } })
    }
    if (showTerms) AlertDialog(onDismissRequest = { showTerms = false }, title = { Text("Términos y Condiciones") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 460.dp)) { Text(TERMS_TEXT, fontSize = 12.sp) } },
        confirmButton = { TextButton(onClick = { showTerms = false }) { Text("Cerrar") } })
    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = Canvas,
        topBar = {
            val paid = license.licenseUntil > nowMs
            val left = (if (paid) license.licenseUntil else license.trialEnd) - nowMs
            val licenseHeader = when {
                isAdmin -> "👑 Administrador"
                left <= 0L -> "⛔ Licencia vencida"
                paid -> "🔑 Licencia: quedan ${License.remaining(left)}"
                else -> "🎁 Prueba gratis: quedan ${License.remaining(left)}"
            }
            Surface(color = Color(0xFF1B9C35)) {
                Column(Modifier.statusBarsPadding().padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.Menu, "Menú", tint = Color.White, modifier = Modifier.size(32.dp)) }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                val items = buildList<Pair<String, () -> Unit>> {
                                    add("🔔 Avisos" to { tab = "Avisos" })
                                    if (!isAdmin && role == "Jugador") add("✉️ Invitaciones" to { tab = "Invitaciones" })
                                    if (!isAdmin && role != "Jugador") { add("📨 Pedidos de jugadores" to { tab = "Solicitudes" }); add("➕ Crear partido" to { tab = "Publicar" }) }
                                    add("👥 Amigos" to { tab = "Amigos" })
                                    if (!isAdmin) add("🔑 Mi licencia" to { tab = "Perfil" })
                                    add("📄 Términos y Condiciones" to { showTerms = true })
                                    add("Cerrar sesión" to { logout() })
                                }
                                items.forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = { menuOpen = false; action() }) }
                            }
                        }
                        Text("Fútbol Cerca", modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = Color.White, fontSize = 28.sp, fontFamily = SportFont, maxLines = 1)
                        IconButton(onClick = { tab = "Avisos" }) {
                            BadgedBox(badge = { if (unread > 0) Badge { Text("$unread") } }) { Icon(Icons.Default.SportsSoccer, "Avisos", tint = Color.White, modifier = Modifier.size(36.dp)) }
                        }
                    }
                    Text(licenseHeader, color = if (left < 5L * 24 * 3600_000L) Color(0xFFFFF59D) else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().clickable { tab = if (isAdmin) "Admin" else "Perfil" })
                }
            }
        },
        bottomBar = {
            if (!imeVisible) NavigationBar(containerColor = Color.White) {
                val navItems = if (isAdmin) listOf(Triple("Inicio", "Mapa", Icons.Default.Home), Triple("Partidos", "Partidos", Icons.Default.EmojiEvents), Triple("Admin", "Admin", Icons.Default.AdminPanelSettings))
                else listOf(Triple("Inicio", "Mapa", Icons.Default.Home), Triple("Mis Partidos", "Partidos", Icons.Default.EmojiEvents), Triple("Mi Perfil", "Perfil", Icons.Default.Person))
                navItems.forEach { (label, t, icon) ->
                    val sel = tab == t || (t == "Partidos" && (tab == "Invitaciones" || tab == "Solicitudes" || tab == "Publicar"))
                    NavigationBarItem(selected = sel, onClick = { tab = t }, icon = { Icon(icon, null, modifier = Modifier.size(28.dp)) },
                        label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Color(0xFF1B9C35), selectedTextColor = Color(0xFF1B9C35), indicatorColor = Color(0xFFE6F6EA)))
                }
            }
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            update?.let { up -> item { UpdateCard(up) { openUpdate(up.url) } } }
            if (licWarn && tab != "Perfil") item { LicenseWarningCard(licDaysLeft, licPaid) { tab = "Perfil" } }
            syncError?.let { err -> item { Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFE0DD))) { Column(Modifier.fillMaxWidth().padding(12.dp)) { Text("No se pueden leer los datos", fontWeight = FontWeight.Bold, color = Color(0xFF8A1C12)); Text(err, fontSize = 12.sp); Text("Si dice PERMISSION_DENIED: publicá las reglas de firestore.rules en Firebase Console → Firestore Database → Reglas.", fontSize = 12.sp, color = Color.DarkGray) } } } }
            if (tab != "Mapa") item { Column { Text(if (isAdmin) "Panel de administración 👑" else "Hola, ${myName.substringBefore(" ")} 👋", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(if (role == "Capitán") "Organizá tus partidos" else "El fútbol está más cerca", color = Color(0xFF4A4A4A)) } }
            when (tab) {
                "Mapa" -> {
                    item { MapFilters(mapFilter) { mapFilter = it; selectedZone = null } }
                    item { InAppMap(players.filter { playerPasses(it, mapFilter) }, matches.filter { matchPasses(it, mapFilter, nowMs) }, (profile["lat"] as? Number)?.toDouble(), (profile["lon"] as? Number)?.toDouble()) { selectedZone = it } }
                    selectedZone?.let { z ->
                        item(key = "zone-detail") {
                            ZoneDetail(z, { selectedZone = null }) { item ->
                                val pid = item.uid
                                if (pid != null) {
                                    if (isAdmin) Unit else if (role == "Capitán") InviteMenu(pid, item.title, matches.filter { it.ownerUid == uid && it.status == "open" }, uid, myName, showMessage)
                                    else if (friendIds.contains(pid)) Text("✓ Ya son amigos", fontWeight = FontWeight.Bold, color = Green)
                                    else Button(onClick = { sendFollowRequest(uid, myName, pid, showMessage) }, modifier = Modifier.fillMaxWidth()) { Text("Seguir a ${item.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                            }
                        }
                    }
                    item {
                        NearbyCards(players.filter { playerPasses(it, mapFilter) }, matches.filter { matchPasses(it, mapFilter, nowMs) }, (profile["lat"] as? Number)?.toDouble(), (profile["lon"] as? Number)?.toDouble(),
                            onMatch = { tab = "Partidos" },
                            onPlayer = { p ->
                                val pz = p.mapZone()
                                if (pz == null) showMessage("Este jugador todavía no cargó su zona.")
                                else selectedZone = ZoneCluster(pz.lat, pz.lon, pz.radius, listOf(MapItem(false, p.uid, p.uid, p.name, "${p.zone} · ${p.positions}", pz.lat, pz.lon, pz.radius, p.whatsapp, ratingText(p.ratingCount, p.punctSum, p.levelSum), p.gender, p.availability)))
                            })
                    }
                    item { Text("☝️ Un dedo desplaza la pantalla · ✌️ dos dedos mueven y acercan el mapa. Los círculos son zonas aproximadas: nunca se muestra una dirección exacta. 🔵 Hombres · 🩷 Mujeres · ⚽ Partidos.", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B1B1B)) }
                }
                "Admin" -> item { AdminScreen(uid, pendingOrg, licReqs, players, showMessage) }
                "Perfil" -> {
                    item { ProfileEditor(uid, profile, { profile = it }, showMessage) }
                    item { OrganizerCard(uid, profile, showMessage) }
                    item { LicensePanel(deviceId, email, license, nowMs, role != "Jugador", uid, myName, showMessage, onLicense) }
                    item { MyMatchesHistory(history, nowMs) }
                }
                "Avisos" -> item { NotificationsScreen(uid, notices) }
                "Invitaciones" -> item { PlayerInvitations(matches, uid, myName, myWhatsapp, ratingMap, showMessage) }
                "Amigos" -> item { FriendsScreen(uid, myName, friends, players, matches, ranking, showMessage) }
                "Publicar" -> item { PublishForm(uid, profile, showMessage) }
                "Solicitudes" -> {
                    val ownMatches = matches.filter { it.ownerUid == uid }
                    item { Text("Pedidos y confirmados", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                    if (ownMatches.isEmpty()) item { EmptyState("No tenés partidos publicados", "Publicá un partido para recibir postulaciones e invitar jugadores desde el mapa.") }
                    items(ownMatches, key = { it.id }) { m -> Card { Column(Modifier.fillMaxWidth().padding(12.dp)) { Text(m.title, fontWeight = FontWeight.Bold); Text(if (m.status == "full") "COMPLETO" else "${m.playersNeeded} vacantes", color = Color(0xFF4A4A4A)); Button(onClick = { selectedMatchId = if (selectedMatchId == m.id) null else m.id }, modifier = Modifier.fillMaxWidth()) { Text(if (selectedMatchId == m.id) "Ocultar" else "Ver pedidos y confirmados") } } } }
                    ownMatches.firstOrNull { it.id == selectedMatchId }?.let { m -> item(key = "panel-${m.id}") { MatchManagement(m, showMessage) } }
                }
                else -> {
                    item { Text(if (role == "Jugador" || isAdmin) "Partidos disponibles" else "Mis partidos publicados", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                    val visible = if (role == "Jugador" || isAdmin) matches else matches.filter { it.ownerUid == uid }
                    if (visible.isEmpty()) item { EmptyState("Todavía no hay partidos publicados", "Cuando alguien publique un encuentro, aparecerá acá.") }
                    items(visible, key = { it.id }) { m -> MatchCard(m, role == "Jugador" && !isAdmin, uid, myName, myWhatsapp, ratingMap, showMessage) }
                    if (role != "Jugador" && !isAdmin) item { Button(onClick = { tab = "Publicar" }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Crear partido") } }
                }
            }
            item { Divider(); CreatorCard(); TextButton(onClick = logout, modifier = Modifier.fillMaxWidth()) { Text("Cerrar sesión") } }
        }
    }
}

@Composable
private fun InAppMap(players: List<PlayerData>, matches: List<MatchData>, myLat: Double?, myLon: Double?, onSelect: (ZoneCluster?) -> Unit) {
    val context = LocalContext.current
    val zones = remember(players, matches) {
        val items = mutableListOf<MapItem>()
        players.forEach { p ->
            p.mapZone()?.let { z -> items += MapItem(false, p.uid, p.uid, p.name, "${p.zone} · ${p.positions}", z.lat, z.lon, z.radius, p.whatsapp, ratingText(p.ratingCount, p.punctSum, p.levelSum), p.gender, p.availability) }
        }
        matches.forEach { m ->
            val lat = m.zoneLat ?: m.lat; val lon = m.zoneLon ?: m.lon
            if (lat != null && lon != null) items += MapItem(true, m.id, null, m.title, "${m.dateLabel} · ${m.venue} · ${m.zone}", lat, lon, m.zoneRadius ?: 700.0, m.ownerWhatsapp, null)
        }
        buildZones(items)
    }
    var mapRef by remember { mutableStateOf<MapView?>(null) }
    val matchPin = remember { ballIcon(context) }; val pinMale = remember { bustIcon(context, "Masculino") }; val pinFemale = remember { bustIcon(context, "Femenino") }; val pinOther = remember { bustIcon(context, "") }; val mePin = remember { meIcon(context) }
    Box(Modifier.fillMaxWidth().height(400.dp).clip(RoundedCornerShape(22.dp))) {
    AndroidView(modifier = Modifier.fillMaxSize(), factory = {
        TwoFingerMapView(it).apply { setTileSource(TileSourceFactory.MAPNIK); setMultiTouchControls(true); zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER); controller.setZoom(12.5); controller.setCenter(GeoPoint(-32.8895, -68.8458)); mapRef = this }
    }, update = { map ->
        map.overlays.clear()
        zones.forEach { z ->
            val center = GeoPoint(z.lat, z.lon)
            val circle = Polygon(map)
            circle.points = Polygon.pointsAsCircle(center, z.radius)
            circle.fillPaint.color = android.graphics.Color.argb(40, 27, 156, 53)
            circle.outlinePaint.color = android.graphics.Color.argb(150, 27, 156, 53)
            circle.outlinePaint.strokeWidth = 4f
            circle.setOnClickListener { _, _, _ -> onSelect(z); true }
            map.overlays.add(circle)
            if (z.items.size > 1) {
                val badge = Marker(map)
                badge.position = center
                badge.icon = countIcon(context, z.items.size)
                badge.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                badge.setOnMarkerClickListener { _, _ -> onSelect(z); true }
                map.overlays.add(badge)
            }
            // Un punto por persona/partido, dentro de la zona (posición aproximada, no exacta).
            z.items.forEach { item ->
                val h = item.id.hashCode() and 0x7fffffff
                val ang = Math.toRadians((h % 360).toDouble())
                val rr = z.radius * (0.25 + ((h / 360) % 50) / 100.0)
                val dLat = rr * sin(ang) / 111320.0
                val dLon = rr * cos(ang) / (111320.0 * cos(Math.toRadians(z.lat)))
                val dot = Marker(map)
                dot.position = GeoPoint(z.lat + dLat, z.lon + dLon)
                dot.icon = if (item.isMatch) matchPin else when (item.gender) { "Masculino" -> pinMale; "Femenino" -> pinFemale; else -> pinOther }
                dot.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                dot.setOnMarkerClickListener { _, _ -> onSelect(ZoneCluster(z.lat, z.lon, z.radius, listOf(item))); true }
                map.overlays.add(dot)
            }
        }
        if (myLat != null && myLon != null) {
            val me = GeoPoint(myLat, myLon)
            val halo = Polygon(map); halo.points = Polygon.pointsAsCircle(me, 260.0)
            halo.fillPaint.color = android.graphics.Color.argb(80, 30, 110, 230); halo.outlinePaint.color = android.graphics.Color.argb(0, 0, 0, 0)
            map.overlays.add(halo)
            val mk = Marker(map); mk.position = me; mk.icon = mePin; mk.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); mk.setOnMarkerClickListener { _, _ -> true }
            map.overlays.add(mk)
        }
        if (zones.isEmpty() && myLat != null && myLon != null && map.tag == null) { map.tag = "me"; map.controller.setZoom(14.5); map.controller.setCenter(GeoPoint(myLat, myLon)) }
        if (zones.isNotEmpty() && map.tag != zones) {
            map.tag = zones
            val pts = zones.flatMap { z ->
                val dLat = z.radius / 111320.0; val dLon = z.radius / (111320.0 * cos(Math.toRadians(z.lat)))
                listOf(GeoPoint(z.lat + dLat, z.lon), GeoPoint(z.lat - dLat, z.lon), GeoPoint(z.lat, z.lon + dLon), GeoPoint(z.lat, z.lon - dLon))
            }
            map.post { try { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts), false, 60) } catch (_: Exception) { } }
        }
        map.invalidate()
    })
    Column(Modifier.align(Alignment.CenterEnd).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SmallFloatingActionButton(onClick = {
            if (myLat != null && myLon != null) { mapRef?.controller?.setZoom(15.0); mapRef?.controller?.animateTo(GeoPoint(myLat, myLon)) }
            else android.widget.Toast.makeText(context, "Cargá tu ubicación en Mi Perfil para verla acá.", android.widget.Toast.LENGTH_LONG).show()
        }, containerColor = Color.White, contentColor = Color(0xFF1B1B1B)) { Icon(Icons.Default.MyLocation, "Mi ubicación") }
        SmallFloatingActionButton(onClick = { mapRef?.controller?.zoomIn() }, containerColor = Color.White, contentColor = Color(0xFF1B1B1B)) { Icon(Icons.Default.Add, "Acercar") }
        SmallFloatingActionButton(onClick = { mapRef?.controller?.zoomOut() }, containerColor = Color.White, contentColor = Color(0xFF1B1B1B)) { Icon(Icons.Default.Remove, "Alejar") }
    }
    }
}

@Composable
private fun UpdateCard(up: AppUpdate, onDownload: () -> Unit) {
    Surface(color = Color(0xFFE3F2FD), shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF1E78E6))) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("📲", fontSize = 28.sp)
            Column(Modifier.weight(1f)) {
                Text("Hay una versión nueva (${up.name})", fontWeight = FontWeight.Bold, color = Color(0xFF0B3C73))
                Text(if (up.notes.isNotBlank()) up.notes else "Descargala e instalala para tener las últimas mejoras.", fontSize = 12.sp, color = Color(0xFF0B3C73), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Button(onClick = onDownload) { Text("Descargar") }
        }
    }
}

@Composable
private fun LicenseWarningCard(days: Int, paid: Boolean, onOpen: () -> Unit) {
    Surface(color = Color(0xFFFFF3CD), shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFFC107))) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("⏳", fontSize = 28.sp)
            Column(Modifier.weight(1f)) {
                Text(if (days <= 1) "¡Último día ${if (paid) "de tu licencia" else "de prueba gratis"}!" else "Te quedan $days días ${if (paid) "de licencia" else "de prueba gratis"}", fontWeight = FontWeight.Bold, color = Color(0xFF5A4300))
                Text(if (paid) "Renová tu licencia para no perder el acceso." else "Activá tu licencia para no perder el acceso.", fontSize = 12.sp, color = Color(0xFF5A4300))
            }
            Button(onClick = onOpen) { Text(if (paid) "Renovar" else "Activar") }
        }
    }
}

@Composable
private fun NearbyRow(isMatch: Boolean, title: String, sub: String, gender: String = "", onClick: () -> Unit) {
    Card(onClick = onClick, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(3.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(if (isMatch) Color(0xFF1B9C35) else genderColor(gender)), contentAlignment = Alignment.Center) {
                Icon(if (isMatch) Icons.Default.SportsSoccer else Icons.Default.Person, null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Black, fontSize = 18.sp, color = Color(0xFF1B1B1B), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, color = Color(0xFF444444), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.ChevronRight, null, tint = Color(0xFF1B1B1B))
        }
    }
}

/** Tarjetas de abajo del mapa: partidos y jugadores más cercanos. */
@Composable
private fun NearbyCards(players: List<PlayerData>, matches: List<MatchData>, myLat: Double?, myLon: Double?, onMatch: (MatchData) -> Unit, onPlayer: (PlayerData) -> Unit) {
    fun dist(lat: Double?, lon: Double?): Double? = if (myLat != null && myLon != null && lat != null && lon != null) distMeters(myLat, myLon, lat, lon) else null
    fun near(d: Double?): String = when { d == null -> ""; d < 1000 -> " a ${(d / 50).roundToInt() * 50} m"; else -> " a ${(d / 1000).roundToInt().coerceAtLeast(1)} km" }
    val ms = matches.sortedBy { dist(it.zoneLat ?: it.lat, it.zoneLon ?: it.lon) ?: Double.MAX_VALUE }.take(5)
    val ps = players.sortedBy { dist(it.mapZone()?.lat, it.mapZone()?.lon) ?: Double.MAX_VALUE }.take(5)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ms.forEach { m -> NearbyRow(true, "Partido" + near(dist(m.zoneLat ?: m.lat, m.zoneLon ?: m.lon)), "${m.dateLabel.ifBlank { m.title }} · faltan ${m.playersNeeded}") { onMatch(m) } }
        ps.forEach { p -> NearbyRow(false, "Jugador disponible" + near(dist(p.mapZone()?.lat, p.mapZone()?.lon)), "🕒 ${p.availability} · ${p.positions}" + (if (p.age.isNotBlank()) " · ${p.age} años" else ""), gender = p.gender) { onPlayer(p) } }
        if (ms.isEmpty() && ps.isEmpty()) Text("Todavía no hay partidos ni jugadores con zona cargada.", color = Color(0xFF333333), fontSize = 13.sp)
    }
}

@Composable
private fun ZoneDetail(zone: ZoneCluster, onClose: () -> Unit, playerActions: @Composable (MapItem) -> Unit) {
    Card(shape = RoundedCornerShape(18.dp)) { Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (zone.items.size == 1) "Detalle" else "En esta zona (${zone.items.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("Cerrar") }
        }
        zone.items.forEach { item ->
            Text("${if (item.isMatch) "⚽ Partido" else if (item.gender == "Femenino") "🩷 Jugadora" else if (item.gender == "Masculino") "🔵 Jugador" else "🟣 Jugador/a"}: ${item.title}", fontWeight = FontWeight.Bold)
            Text(item.detail, color = Color(0xFF333333), fontSize = 13.sp)
            if (!item.isMatch) Text("🕒 Disponible: ${item.avail.ifBlank { "A coordinar" }}", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color(0xFF0B6B2B))
            item.rating?.let { Text(it, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1B1B1B)) }
            item.whatsapp?.let { w -> WhatsAppButton(w, if (item.isMatch) "Escribir al organizador" else "WhatsApp") }
            if (!item.isMatch) playerActions(item)
            Divider()
        }
    } }
}

@Composable
private fun WhatsAppButton(number: String, label: String = "WhatsApp") {
    val ctx = LocalContext.current
    OutlinedButton(onClick = { openWhatsApp(ctx, number) }) { Icon(Icons.Default.Chat, null); Spacer(Modifier.width(6.dp)); Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** El organizador invita a un jugador (desde el mapa) a uno de sus partidos abiertos. */
@Composable
private fun InviteMenu(playerUid: String, playerName: String, ownMatches: List<MatchData>, myUid: String, myName: String, showMessage: (String) -> Unit) {
    var expanded by remember(playerUid) { mutableStateOf(false) }
    Button(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) { Text(if (expanded) "Cerrar" else "Invitar a un partido") }
    if (expanded) {
        if (ownMatches.isEmpty()) Text("Primero publicá un partido abierto (pestaña Crear).", color = Color(0xFF333333), fontSize = 13.sp)
        ownMatches.forEach { m ->
            TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                val ref = db.collection("matches").document(m.id).collection("invitations").document(playerUid)
                ref.get().addOnSuccessListener { existing ->
                    if (existing.exists()) showMessage("Ya invitaste a $playerName a este partido (estado: ${statusLabel(existing.getString("status"))}).")
                    else {
                        val invite = mapOf("playerUid" to playerUid, "playerName" to playerName, "matchId" to m.id, "matchTitle" to m.title, "ownerUid" to myUid, "status" to "pending", "createdAt" to Timestamp.now())
                        ref.set(invite)
                            .addOnSuccessListener { showMessage("Invitación enviada a $playerName."); pushNotice(playerUid, myUid, "Te invitaron a un partido", "$myName te invitó a ${m.title}") }
                            .addOnFailureListener { showMessage("No se pudo invitar: ${it.localizedMessage}") }
                    }
                }.addOnFailureListener { showMessage("No se pudo invitar: ${it.localizedMessage}") }
            }) { Text("${m.title} · ${m.dateLabel}") }
        }
    }
}

private fun sendFollowRequest(myUid: String, myName: String, targetUid: String, showMessage: (String) -> Unit) {
    val ref = db.collection("users").document(targetUid).collection("friendRequests").document(myUid)
    ref.get().addOnSuccessListener { existing ->
        if (existing.exists()) showMessage("Ya enviaste una solicitud (estado: ${statusLabel(existing.getString("status"))}).")
        else ref.set(mapOf("fromUid" to myUid, "fromName" to myName, "status" to "pending", "createdAt" to Timestamp.now()))
            .addOnSuccessListener { showMessage("Solicitud enviada. Cuando la acepte podrán invitarse a partidos."); pushNotice(targetUid, myUid, "Nueva solicitud de amistad", "$myName quiere seguirte") }
            .addOnFailureListener { showMessage("No se pudo enviar: ${it.localizedMessage}") }
    }.addOnFailureListener { showMessage("No se pudo enviar: ${it.localizedMessage}") }
}

@Composable
private fun ProfileEditor(uid: String, data: Map<String, Any>, onSaved: (Map<String, Any>) -> Unit, showMessage: (String) -> Unit) {
    var name by remember { mutableStateOf(data["displayName"] as? String ?: "") }
    var age by remember { mutableStateOf((data["age"] as? Number)?.toInt()?.toString() ?: "") }
    var gender by remember { mutableStateOf(data["gender"] as? String ?: "Masculino") }
    var positions by remember { mutableStateOf(data["positions"] as? String ?: "") }
    var skills by remember { mutableStateOf(data["skills"] as? String ?: "") }
    val availDays = remember { mutableStateListOf<String>().apply { (data["availDays"] as? List<*>)?.filterIsInstance<String>()?.let { addAll(it) } } }
    val availSlots = remember { mutableStateListOf<String>().apply { (data["availSlots"] as? List<*>)?.filterIsInstance<String>()?.let { addAll(it) } } }
    val selPos = remember { mutableStateListOf<String>().apply { addAll((data["positions"] as? String ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }) } }
    var foundAddr by remember { mutableStateOf<String?>(null) }
    var foundLoc by remember { mutableStateOf<Location?>(null) }
    var zone by remember { mutableStateOf(data["zone"] as? String ?: "") }
    var phone by remember { mutableStateOf(data["whatsapp"] as? String ?: "") }
    var showPhone by remember { mutableStateOf(data["whatsapp"] != null) }
    var saving by remember { mutableStateOf(false) }
    val isPlayer = (data["role"] as? String ?: "Jugador") == "Jugador"
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // El WhatsApp guardado en privado se recupera aunque no esté visible para otros.
    var initialAddr by remember { mutableStateOf(data["zone"] as? String ?: "") }
    LaunchedEffect(uid) {
        db.collection("users").document(uid).collection("private").document("contact").get()
            .addOnSuccessListener {
                if (phone.isBlank()) it.getString("whatsapp")?.let { w -> phone = w }
                // La dirección completa se guarda solo en privado; en el perfil público queda solo la localidad.
                it.getString("homeAddress")?.takeIf { a -> a.isNotBlank() }?.let { a -> if (zone == initialAddr) zone = a; initialAddr = a }
            }
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            requestCurrentLocation(context) { loc ->
                if (loc != null) {
                    scope.launch {
                        foundLoc = loc
                        foundAddr = reverseGeocode(loc.latitude, loc.longitude) ?: "Lat %.5f, Lon %.5f".format(Locale.US, loc.latitude, loc.longitude)
                    }
                } else showMessage("No se pudo obtener la ubicación. Activá la ubicación del teléfono y probá nuevamente.")
            }
        } else showMessage("Necesitamos permiso de ubicación aproximada para ubicarte en el mapa.")
    }
    Card(shape = RoundedCornerShape(22.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(if (isPlayer) "Mi perfil deportivo" else "Mi perfil de organizador", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        OutlinedTextField(name, { name = it }, label = { Text("Nombre y apellido") }, singleLine = true, colors = fieldColors(Orange, Color(0xFFFFF1E6)), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(age, { age = it.filter(Char::isDigit).take(2) }, label = { Text("Edad") }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), colors = fieldColors(Color(0xFF1677C8), Color(0xFFE8F3FD)), modifier = Modifier.fillMaxWidth())
        Text("Género", fontWeight = FontWeight.SemiBold); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Masculino", "Femenino", "Otro").forEach { PickChip(gender == it, it) { gender = it } } }
        if (isPlayer) {
            Text("Posiciones (elegí las que jugás)", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Arquero", "Defensor central", "Lateral derecho", "Lateral izquierdo", "Mediocampista", "Enganche", "Extremo", "Delantero").forEach { o ->
                    PickChip(selPos.contains(o), o) { if (selPos.contains(o)) selPos.remove(o) else selPos.add(o) }
                }
            }
            OutlinedTextField(skills, { skills = it }, label = { Text("Habilidades / experiencia") }, colors = fieldColors(Color(0xFF1FA34A), Color(0xFFE6F6EA)), modifier = Modifier.fillMaxWidth(), minLines = 2)
            Text("¿Qué días podés jugar?", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { WEEK_DAYS.forEach { d -> PickChip(availDays.contains(d), d) { if (availDays.contains(d)) availDays.remove(d) else availDays.add(d) } } }
            Text("¿En qué horarios?", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Mañana (8-13 h)", "Tarde (13-19 h)", "Noche (19-24 h)").forEach { o -> PickChip(availSlots.contains(o), o) { if (availSlots.contains(o)) availSlots.remove(o) else availSlots.add(o) } } }
        }
        OutlinedTextField(zone, { zone = it }, label = { Text("Dirección: calle y altura, localidad") }, supportingText = { Text("Ejemplo: Paraná 645, Guaymallén. Tu dirección es privada: los demás solo ven tu localidad y una zona aproximada en el mapa.") }, colors = fieldColors(Color(0xFF7B3FE4), Color(0xFFF1EAFD)), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(phone, { phone = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(20) }, label = { Text("WhatsApp (ej. 261 555 1234)") }, singleLine = true, colors = fieldColors(Color(0xFF1FA34A), Color(0xFFE6F6EA)), modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = showPhone, onCheckedChange = { showPhone = it })
            Spacer(Modifier.width(10.dp))
            Text(if (isPlayer) "Mostrar mi WhatsApp a otros usuarios (en el mapa junto a mis datos)" else "Mostrar mi WhatsApp en mis partidos", Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(if (showPhone) "Tu número será visible para los demás usuarios." else "Tu número queda guardado solo para vos; nadie más lo ve.", fontSize = 12.sp, color = Color(0xFF4A4A4A))
        OutlinedButton(onClick = { locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.MyLocation, null); Spacer(Modifier.width(8.dp)); Text("Usar mi ubicación actual", Modifier.weight(1f, fill = false)) }
        foundAddr?.let { addr ->
            Surface(color = Color(0xFFE8F3FD), shape = RoundedCornerShape(14.dp)) { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("📍 Tu ubicación actual", fontWeight = FontWeight.Bold)
                Text(addr, fontWeight = FontWeight.SemiBold)
                Text("¿Es correcta? Si la confirmás, se usa como tu zona.", fontSize = 12.sp, color = Color(0xFF4A4A4A))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val loc = foundLoc
                        if (!addr.startsWith("Lat ")) zone = addr
                        foundAddr = null
                        if (loc != null) saveLocation(uid, loc) { text, ok -> showMessage(text + " Tocá \"Guardar perfil\" para terminar."); if (ok) onSaved(data + mapOf("lat" to loc.latitude, "lon" to loc.longitude)) }
                    }, modifier = Modifier.weight(1f)) { Text("Confirmar") }
                    OutlinedButton(onClick = { foundAddr = null; foundLoc = null }, modifier = Modifier.weight(1f)) { Text("No es acá") }
                }
            } }
        }
        Button(enabled = !saving, onClick = {
            if (name.isBlank()) { showMessage("Ingresá tu nombre."); return@Button }
            saving = true
            scope.launch {
                val values = hashMapOf<String, Any>("displayName" to name.trim(), "gender" to gender, "positions" to selPos.joinToString(", "), "skills" to skills.trim(), "availability" to availText(availDays, availSlots), "availDays" to availDays.toList(), "availSlots" to availSlots.toList(), "zone" to coarseZone(zone), "profileUpdatedAt" to Timestamp.now())
                age.toIntOrNull()?.let { values["age"] = it }
                val local = HashMap(data); local.putAll(values)
                val remote = HashMap<String, Any>(values)
                var note = ""
                val digits = normalizeWhatsapp(phone)
                db.collection("users").document(uid).collection("private").document("contact").set(mapOf("whatsapp" to digits, "homeAddress" to zone.trim()), SetOptions.merge())
                if (digits.isNotBlank() && showPhone) { remote["whatsapp"] = digits; local["whatsapp"] = digits }
                else { remote["whatsapp"] = FieldValue.delete(); local.remove("whatsapp") }
                val zoneText = zone.trim()
                val zoneChanged = zoneText != initialAddr || data["zoneLat"] == null
                initialAddr = zoneText
                if (zoneText.isBlank()) {
                    remote["zoneLat"] = FieldValue.delete(); remote["zoneLon"] = FieldValue.delete(); remote["zoneRadius"] = FieldValue.delete()
                    local.remove("zoneLat"); local.remove("zoneLon"); local.remove("zoneRadius")
                } else if (zoneChanged) {
                    val geo: GeoZone? = geocodeZone(zoneText)
                    val g = geo ?: resolveZone(zoneText, (data["lat"] as? Number)?.toDouble(), (data["lon"] as? Number)?.toDouble())
                    remote["zoneLat"] = g.lat; remote["zoneLon"] = g.lon; remote["zoneRadius"] = g.radius
                    local["zoneLat"] = g.lat; local["zoneLon"] = g.lon; local["zoneRadius"] = g.radius
                    if (geo == null) note = " No pude ubicar esa dirección: te dejé en una zona aproximada de Mendoza (usé la ubicación de tu celular si la tenías activada)."
                }
                db.collection("users").document(uid).set(remote, SetOptions.merge())
                    .addOnSuccessListener { saving = false; onSaved(local); showMessage("Perfil guardado.$note") }
                    .addOnFailureListener { saving = false; showMessage("No se pudo guardar el perfil: ${it.localizedMessage}") }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (saving) "Guardando…" else "Guardar perfil") }
    } }
}

private fun availText(days: List<String>, slots: List<String>): String {
    if (days.isEmpty() && slots.isEmpty()) return "A coordinar"
    val d = WEEK_DAYS.filter { days.contains(it) }.joinToString(", ")
    return listOf(d, slots.joinToString(" y ") { it.substringBefore(" (") }.lowercase(Locale.ROOT)).filter { it.isNotBlank() }.joinToString(" · ")
}

/** Dirección aproximada (calle y altura, localidad) a partir de coordenadas, con OpenStreetMap Nominatim. */
private suspend fun reverseGeocode(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
    try {
        val url = URL("https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=18&addressdetails=1&lat=$lat&lon=$lon")
        val conn = url.openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", "FutbolCerca/4.1 (com.futbolcerca.app)"); conn.connectTimeout = 8000; conn.readTimeout = 8000
        val a = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optJSONObject("address") ?: return@withContext null
        val street = (a.optString("road") + " " + a.optString("house_number")).trim()
        val place = listOf("suburb", "city_district", "town", "city", "village", "municipality").map { a.optString(it) }.firstOrNull { it.isNotBlank() } ?: a.optString("county")
        listOf(street, place).filter { it.isNotBlank() }.joinToString(", ").ifBlank { null }
    } catch (_: Exception) { null }
}

private fun requestCurrentLocation(context: Context, onResult: (Location?) -> Unit) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        onResult(null); return
    }
    val client = LocationServices.getFusedLocationProviderClient(context)
    val token = CancellationTokenSource()
    try {
        client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, token.token)
            .addOnSuccessListener { location -> onResult(location) }
            .addOnFailureListener { onResult(null) }
    } catch (_: SecurityException) { onResult(null) }
}
private fun saveLocation(uid: String, loc: Location, show: (String, Boolean) -> Unit) {
    db.collection("users").document(uid).set(mapOf("lat" to snapDeg(loc.latitude), "lon" to snapDeg(loc.longitude), "locationUpdatedAt" to Timestamp.now()), com.google.firebase.firestore.SetOptions.merge())
        .addOnSuccessListener { show("Ubicación actualizada. Ya podés aparecer en el mapa.", true) }
        .addOnFailureListener { show("No se pudo guardar la ubicación: ${it.localizedMessage}", false) }
}


@Composable
private fun PublishForm(uid: String, profile: Map<String, Any>, showMessage: (String) -> Unit) {
    var title by remember { mutableStateOf("") }; var mode by remember { mutableStateOf("Mixto") }; var format by remember { mutableStateOf("Fútbol 5") }
    var date by remember { mutableStateOf("") }; var venue by remember { mutableStateOf("") }; var address by remember { mutableStateOf("") }
    var zone by remember { mutableStateOf(profile["zone"] as? String ?: "") }
    var price by remember { mutableStateOf("") }; var needed by remember { mutableStateOf("1") }; var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val alias = profile["orgAlias"] as? String ?: ""
    var wa by remember { mutableStateOf("") }; var exact by remember { mutableStateOf("") }; var savedWa by remember { mutableStateOf("") }; var savedExact by remember { mutableStateOf("") }; var savingContact by remember { mutableStateOf(false) }
    LaunchedEffect(uid) {
        db.collection("users").document(uid).collection("private").document("contact").get().addOnSuccessListener { d -> wa = d.getString("whatsapp") ?: ""; exact = d.getString("exactAddress") ?: ""; savedWa = wa; savedExact = exact }
    }
    val ready = alias.isNotBlank() && savedWa.isNotBlank() && savedExact.isNotBlank()
    val cal = remember { Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 20); set(Calendar.MINUTE, 0) } }
    fun pickDateTime() {
        DatePickerDialog(context, { _, y, m, d ->
            cal.set(Calendar.YEAR, y); cal.set(Calendar.MONTH, m); cal.set(Calendar.DAY_OF_MONTH, d)
            TimePickerDialog(context, { _, h, min -> cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, min); date = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(cal.time) }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.minDate = System.currentTimeMillis()
            show()
        }
    }
    Card(shape = RoundedCornerShape(22.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Crear partido", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Surface(color = if (ready) Color(0xFFE6F6EA) else Color(0xFFFFF4E0), shape = RoundedCornerShape(14.dp)) { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (ready) "✅ Tus datos de organizador están completos" else "Antes de publicar completá tus datos de organizador (son obligatorios)", fontWeight = FontWeight.Bold)
            Text(if (alias.isNotBlank()) "🏦 Alias de cobro verificado: $alias" else "🏦 Todavía no tenés un alias verificado. Se carga al pedir ser organizador; si falta, escribile a CodeMarket.", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(wa, { wa = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(20) }, label = { Text("Tu WhatsApp (obligatorio)") }, singleLine = true, colors = fieldColors(Color(0xFF1FA34A), Color(0xFFE6F6EA)), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(exact, { exact = it.take(120) }, label = { Text("Tu dirección exacta: calle, altura, localidad (obligatorio)") }, supportingText = { Text("Se usa solo para verificarte. En el mapa solo se ve una zona aproximada.") }, colors = fieldColors(Color(0xFF7B3FE4), Color(0xFFF1EAFD)), modifier = Modifier.fillMaxWidth())
            OutlinedButton(enabled = !savingContact, onClick = {
                if (wa.filter(Char::isDigit).length < 8 || exact.trim().length < 8) { showMessage("Completá un WhatsApp válido y tu dirección exacta (calle, altura y localidad)."); return@OutlinedButton }
                savingContact = true
                db.collection("users").document(uid).collection("private").document("contact").set(mapOf("whatsapp" to wa.trim(), "exactAddress" to exact.trim()), SetOptions.merge())
                    .addOnSuccessListener { savingContact = false; savedWa = wa.trim(); savedExact = exact.trim(); showMessage("Datos guardados.") }
                    .addOnFailureListener { savingContact = false; showMessage("No se pudo guardar: ${it.localizedMessage}") }
            }) { Text(if (savingContact) "Guardando…" else "Guardar mis datos") }
        } }
        OutlinedTextField(title, { title = it }, label = { Text("Título de la convocatoria") }, modifier = Modifier.fillMaxWidth())
        Text("Modalidad"); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Masculino", "Femenino", "Mixto").forEach { PickChip(mode == it, it) { mode = it } } }
        Text("Formato"); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Fútbol 3", "Fútbol 5", "Fútbol 7", "Fútbol 11").forEach { PickChip(format == it, it) { format = it } } }
        OutlinedButton(onClick = { pickDateTime() }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.CalendarMonth, null); Spacer(Modifier.width(8.dp)); Text(if (date.isBlank()) "Elegir fecha y hora" else date) }
        OutlinedTextField(venue, { venue = it }, label = { Text("Nombre de la cancha") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(address, { address = it }, label = { Text("Dirección de la cancha (calle y número)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(zone, { zone = it }, label = { Text("Barrio o zona (es lo que se ve en el mapa)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(price, { price = it }, label = { Text("Costo por jugador (ej. \$5000)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(needed, { needed = it.filter(Char::isDigit).take(2) }, label = { Text("Jugadores que faltan") }, modifier = Modifier.fillMaxWidth())
        Button(enabled = !saving && ready, onClick = {
            if (!ready) { showMessage("Completá tu WhatsApp, tu dirección exacta y tené tu alias verificado para publicar."); return@Button }
            if (title.isBlank() || date.isBlank() || venue.isBlank() || address.isBlank() || zone.isBlank()) { showMessage("Completá título, fecha, cancha, dirección y zona."); return@Button }
            saving = true
            scope.launch {
                val data = hashMapOf<String, Any>("title" to title.trim(), "mode" to mode, "format" to format, "dateLabel" to date, "dateTime" to date, "eventAt" to Timestamp(cal.time), "venue" to venue.trim(), "address" to address.trim(), "zone" to zone.trim(), "price" to price.trim(), "playersNeeded" to (needed.toIntOrNull() ?: 1).coerceAtLeast(1), "ownerUid" to uid, "ownerAlias" to alias, "ownerName" to (profile["displayName"] as? String ?: "Organizador"), "status" to "open", "createdAt" to Timestamp.now())
                (profile["whatsapp"] as? String)?.let { data["ownerWhatsapp"] = it }
                val g = geocodeZone("${address.trim()}, ${zone.trim()}", "${venue.trim()}, ${zone.trim()}", zone.trim())
                if (g != null) { data["zoneLat"] = g.lat; data["zoneLon"] = g.lon; data["zoneRadius"] = g.radius }
                else { (profile["lat"] as? Double)?.let { data["lat"] = it }; (profile["lon"] as? Double)?.let { data["lon"] = it } }
                db.collection("matches").add(data)
                    .addOnSuccessListener { saving = false; title = ""; showMessage(if (g != null) "¡Partido publicado! Ya está visible en el mapa y para los demás." else "¡Partido publicado! No pude ubicar la zona en el mapa; probá con barrio y ciudad.") }
                    .addOnFailureListener { saving = false; showMessage("No se pudo publicar. Revisá las reglas de Firestore: ${it.localizedMessage}") }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (saving) "Publicando…" else "Publicar partido") }
    } }
}

@Composable
private fun MatchCard(m: MatchData, canApply: Boolean, uid: String, playerName: String, playerWhatsapp: String?, ratingOf: Map<String, String>, showMessage: (String) -> Unit) {
    var appStatus by remember(m.id) { mutableStateOf<String?>(null) }
    var joined by remember(m.id) { mutableStateOf(false) }
    var showChat by remember(m.id) { mutableStateOf(false) }
    var showRate by remember(m.id) { mutableStateOf(false) }
    var confirmLeave by remember(m.id) { mutableStateOf(false) }
    DisposableEffect(m.id, uid, canApply) {
        if (!canApply) return@DisposableEffect onDispose { }
        val base = db.collection("matches").document(m.id)
        val r1 = base.collection("applications").document(uid).addSnapshotListener { s, _ -> appStatus = if (s != null && s.exists()) s.getString("status") else null }
        val r2 = base.collection("participants").document(uid).addSnapshotListener { s, _ -> joined = s?.exists() == true }
        onDispose { r1.remove(); r2.remove() }
    }
    val full = m.status == "full"
    Card(shape = RoundedCornerShape(20.dp)) { Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Surface(color = if (full) Color(0xFFFFE0DD) else Color(0xFFE7F4DD), shape = CircleShape) { Text(if (full) "COMPLETO" else "${m.playersNeeded} VACANTES", Modifier.padding(8.dp), color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold) }; Spacer(Modifier.weight(1f)); Text(m.format, color = Green, fontWeight = FontWeight.Bold, maxLines = 1) }
        Text(m.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("${m.mode} · ${m.dateLabel}")
        Text("📍 ${listOf(m.venue, m.address, m.zone).filter { it.isNotBlank() }.joinToString(" · ")}")
        Text("💰 Costo por jugador: ${m.price.ifBlank { "A confirmar" }}")
        if (m.ownerAlias.isNotBlank()) Text("🏦 Alias de cobro: ${m.ownerAlias}", fontWeight = FontWeight.SemiBold)
        Text("Organiza: ${m.ownerName}")
        m.ownerWhatsapp?.let { WhatsAppButton(it, "Escribir al organizador") }
        if (canApply) ConfirmedList(m.id, ratingOf)
        if (canApply) {
            val label = when {
                joined || appStatus == "accepted" -> "✓ Confirmado en este partido"
                appStatus == "pending" -> "Postulación enviada · esperando respuesta"
                appStatus == "rejected" -> "Postulación rechazada"
                full -> "Partido completo"
                else -> "Postularme"
            }
            val enabled = !joined && appStatus == null && !full
            Button(enabled = enabled, onClick = {
                val values = hashMapOf<String, Any>("uid" to uid, "playerName" to playerName, "status" to "pending", "createdAt" to Timestamp.now())
                playerWhatsapp?.let { values["whatsapp"] = it }
                db.collection("matches").document(m.id).collection("applications").document(uid).set(values)
                    .addOnSuccessListener { showMessage("Postulación enviada. El organizador recibirá un aviso."); pushNotice(m.ownerUid, uid, "Nueva postulación", "$playerName quiere sumarse a ${m.title}") }
                    .addOnFailureListener { showMessage("No se pudo postular: ${it.localizedMessage}") }
            }, modifier = Modifier.fillMaxWidth()) { Text(label) }
            if (joined) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(onClick = { showChat = !showChat }) { Text(if (showChat) "Cerrar chat" else "Chat del partido") }
                    if (m.eventAtMs in 1..System.currentTimeMillis()) OutlinedButton(onClick = { showRate = !showRate }) { Text(if (showRate) "Cerrar" else "Valorar compañeros") }
                    TextButton(onClick = { confirmLeave = true }) { Text("Salir del partido", color = Color(0xFF8A1C12)) }
                }
                if (showChat) ChatPanel(m.id, uid, playerName, showMessage)
                if (showRate) RatePanel(m.id, uid, playerName, showMessage)
            }
        }
    } }
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text("¿Salir del partido?") },
        text = { Text("Vas a liberar tu lugar en ${m.title} y se le avisará al organizador.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; leaveMatch(m, uid, playerName, showMessage) }) { Text("Salir") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancelar") } }
    )
}

private fun statusLabel(status: String?) = when (status) { "accepted" -> "aceptada"; "rejected" -> "rechazada"; else -> "pendiente" }

/** Confirma a un jugador en el partido y descuenta una vacante, todo junto (o nada). */
private fun joinMatch(matchId: String, playerUid: String, playerName: String, playerWhatsapp: String?, via: String, responseRef: com.google.firebase.firestore.DocumentReference, responseFields: Map<String, Any>, okMessage: String, showMessage: (String) -> Unit, onDone: () -> Unit) {
    val matchRef = db.collection("matches").document(matchId)
    val partRef = matchRef.collection("participants").document(playerUid)
    db.runTransaction(Transaction.Function<Boolean> { tx ->
        val match = tx.get(matchRef)
        val part = tx.get(partRef)
        if (!part.exists()) {
            val needed = match.getLong("playersNeeded") ?: 0L
            if (needed <= 0L) throw FirebaseFirestoreException("Este partido ya está completo.", FirebaseFirestoreException.Code.ABORTED)
            val left = needed - 1L
            val person = hashMapOf<String, Any>("uid" to playerUid, "name" to playerName, "via" to via, "joinedAt" to Timestamp.now())
            if (!playerWhatsapp.isNullOrBlank()) person["whatsapp"] = playerWhatsapp
            tx.set(partRef, person)
            tx.update(matchRef, mapOf("playersNeeded" to left, "status" to if (left <= 0L) "full" else "open"))
            val hist = hashMapOf<String, Any>("matchId" to matchId, "title" to (match.getString("title") ?: "Partido"), "dateLabel" to (match.getString("dateLabel") ?: ""), "venue" to (match.getString("venue") ?: ""), "zone" to (match.getString("zone") ?: ""), "ownerName" to (match.getString("ownerName") ?: ""), "joinedAt" to Timestamp.now())
            match.getTimestamp("eventAt")?.let { hist["eventAt"] = it }
            tx.set(db.collection("users").document(playerUid).collection("history").document(matchId), hist)
        }
        tx.update(responseRef, responseFields)
        true
    }).addOnSuccessListener { showMessage(okMessage); onDone() }
        .addOnFailureListener { showMessage(it.localizedMessage ?: "No se pudo completar la acción") }
}

@Composable
private fun MatchManagement(m: MatchData, showMessage: (String) -> Unit) {
    var applications by remember(m.id) { mutableStateOf(listOf<AppRow>()) }
    var invitations by remember(m.id) { mutableStateOf(listOf<AppRow>()) }
    var participants by remember(m.id) { mutableStateOf(listOf<AppRow>()) }
    var showChat by remember(m.id) { mutableStateOf(false) }
    var showRate by remember(m.id) { mutableStateOf(false) }
    var confirmCancel by remember(m.id) { mutableStateOf(false) }
    DisposableEffect(m.id) {
        val base = db.collection("matches").document(m.id)
        val r1 = base.collection("applications").addSnapshotListener { snap, e ->
            if (e != null) showMessage("Error de solicitudes: ${e.localizedMessage}")
            else applications = snap?.documents.orEmpty().map { AppRow(it.id, it.getString("playerName") ?: "Jugador", it.getString("status") ?: "pending", it.getString("whatsapp")) }
        }
        val r2 = base.collection("invitations").addSnapshotListener { snap, e ->
            if (e == null) invitations = snap?.documents.orEmpty().map { AppRow(it.id, it.getString("playerName") ?: "Jugador", it.getString("status") ?: "pending") }
        }
        val r3 = base.collection("participants").addSnapshotListener { snap, e ->
            if (e == null) participants = snap?.documents.orEmpty().map { AppRow(it.id, it.getString("name") ?: "Jugador", "accepted", it.getString("whatsapp")) }
        }
        onDispose { r1.remove(); r2.remove(); r3.remove() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${m.title} · ${if (m.status == "full") "completo" else "${m.playersNeeded} vacantes"}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = { showChat = !showChat }) { Text(if (showChat) "Cerrar chat" else "Chat del partido") }
            if (m.eventAtMs in 1..System.currentTimeMillis()) OutlinedButton(onClick = { showRate = !showRate }) { Text(if (showRate) "Cerrar" else "Valorar jugadores") }
            TextButton(onClick = { confirmCancel = true }) { Text("Anular partido", color = Color(0xFF8A1C12)) }
        }
        if (showChat) ChatPanel(m.id, m.ownerUid, m.ownerName, showMessage)
        if (showRate) RatePanel(m.id, m.ownerUid, m.ownerName, showMessage)

        Text("Confirmados (${participants.size})", fontWeight = FontWeight.Bold)
        if (participants.isEmpty()) Text("Todavía no hay jugadores confirmados.", color = Color(0xFF4A4A4A))
        participants.forEach { p -> Row(verticalAlignment = Alignment.CenterVertically) { Text("✓ ${p.name}", Modifier.weight(1f)); p.whatsapp?.let { WhatsAppButton(it, "Chat") } } }

        Text("Postulaciones recibidas", fontWeight = FontWeight.Bold)
        if (applications.isEmpty()) Text("Todavía no hay postulaciones.", color = Color(0xFF4A4A4A))
        applications.sortedBy { it.status != "pending" }.forEach { a ->
            Card { Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Text(a.name, fontWeight = FontWeight.Bold)
                Text("Estado: ${statusLabel(a.status)}", color = Color(0xFF4A4A4A))
                a.whatsapp?.let { WhatsAppButton(it) }
                if (a.status == "pending") FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = {
                        val ref = db.collection("matches").document(m.id).collection("applications").document(a.uid)
                        joinMatch(m.id, a.uid, a.name, a.whatsapp, "application", ref, mapOf("status" to "accepted", "decidedAt" to Timestamp.now()), "${a.name} quedó confirmado en el partido.", showMessage) {
                            pushNotice(a.uid, m.ownerUid, "¡Postulación aceptada!", "Quedaste confirmado en ${m.title}")
                        }
                    }) { Text("Aceptar") }
                    TextButton(onClick = {
                        db.collection("matches").document(m.id).collection("applications").document(a.uid)
                            .update(mapOf("status" to "rejected", "decidedAt" to Timestamp.now()))
                            .addOnSuccessListener { showMessage("Solicitud rechazada."); pushNotice(a.uid, m.ownerUid, "Postulación rechazada", "No pudiste sumarte a ${m.title} esta vez") }
                            .addOnFailureListener { showMessage(it.localizedMessage ?: "Error al rechazar") }
                    }) { Text("Rechazar") }
                }
            } }
        }

        Text("Invitaciones enviadas", fontWeight = FontWeight.Bold)
        if (invitations.isEmpty()) Text("No enviaste invitaciones para este partido.", color = Color(0xFF4A4A4A))
        invitations.forEach { i -> Text("${i.name} · ${statusLabel(i.status)}") }
    }
    if (confirmCancel) AlertDialog(
        onDismissRequest = { confirmCancel = false },
        title = { Text("¿Anular el partido?") },
        text = { Text("Se le avisará a ${participants.size} confirmados y a quienes tengan pedidos o invitaciones pendientes.") },
        confirmButton = {
            TextButton(onClick = {
                confirmCancel = false
                val who = (participants.map { it.uid } + applications.filter { it.status == "pending" }.map { it.uid } + invitations.filter { it.status == "pending" }.map { it.uid }).toSet()
                cancelMatch(m, who, showMessage)
            }) { Text("Anular") }
        },
        dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("Volver") } }
    )
}

@Composable
private fun InvitationCard(match: MatchData, uid: String, playerName: String, playerWhatsapp: String?, ratingOf: Map<String, String>, showMessage: (String) -> Unit) {
    var team by remember(match.id) { mutableStateOf(listOf<AppRow>()) }
    DisposableEffect(match.id) {
        val reg = db.collection("matches").document(match.id).collection("participants").addSnapshotListener { snap, e ->
            if (e == null) team = snap?.documents.orEmpty().map { AppRow(it.id, it.getString("name") ?: "Jugador", "accepted", it.getString("whatsapp")) }
        }
        onDispose { reg.remove() }
    }
    Card(shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(match.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("📅 ${match.dateLabel} · ${match.format} · ${match.mode}")
            Text("📍 ${listOf(match.venue, match.address, match.zone).filter { it.isNotBlank() }.joinToString(" · ")}")
            Text("💰 Costo por jugador: ${match.price.ifBlank { "A confirmar" }}", fontWeight = FontWeight.SemiBold)
            Text("Organiza: ${match.ownerName} · ${if (match.status == "full") "completo" else "${match.playersNeeded} vacantes"}")
            match.ownerWhatsapp?.let { WhatsAppButton(it, "Escribir al organizador") }
            Text("Ya confirmados en el equipo (${team.size})", fontWeight = FontWeight.Bold)
            if (team.isEmpty()) Text("Todavía no hay nadie confirmado. ¡Serías el primero!", color = Color(0xFF4A4A4A))
            team.forEach { p -> Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("✓ ${p.name}", fontWeight = FontWeight.SemiBold); ratingOf[p.uid]?.let { Text(it, fontSize = 12.sp, color = Color(0xFF4A4A4A)) } }; p.whatsapp?.let { WhatsAppButton(it, "Chat") } } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(enabled = match.status == "open", onClick = {
                    val ref = db.collection("matches").document(match.id).collection("invitations").document(uid)
                    joinMatch(match.id, uid, playerName, playerWhatsapp, "invitation", ref, mapOf("status" to "accepted", "respondedAt" to Timestamp.now()), "¡Listo! Quedaste confirmado en ${match.title}.", showMessage) {
                        pushNotice(match.ownerUid, uid, "Invitación aceptada", "$playerName aceptó tu invitación a ${match.title}")
                    }
                }) { Text("Aceptar") }
                TextButton(onClick = {
                    db.collection("matches").document(match.id).collection("invitations").document(uid)
                        .update(mapOf("status" to "rejected", "respondedAt" to Timestamp.now()))
                        .addOnSuccessListener { showMessage("Invitación rechazada."); pushNotice(match.ownerUid, uid, "Invitación rechazada", "$playerName no podrá jugar ${match.title}") }
                        .addOnFailureListener { showMessage(it.localizedMessage ?: "No se pudo rechazar") }
                }) { Text("Rechazar") }
            }
        }
    }
}

@Composable
private fun PlayerInvitations(matches: List<MatchData>, uid: String, playerName: String, playerWhatsapp: String?, ratingOf: Map<String, String>, showMessage: (String) -> Unit) {
    var statuses by remember { mutableStateOf(mapOf<String, String>()) }
    var friendInvites by remember { mutableStateOf(listOf<FriendInvite>()) }
    val ids = matches.map { it.id }
    DisposableEffect(ids.joinToString(","), uid) {
        val regs = ids.map { id ->
            db.collection("matches").document(id).collection("invitations").document(uid).addSnapshotListener { snap, _ ->
                statuses = if (snap != null && snap.exists()) statuses + (id to (snap.getString("status") ?: "pending")) else statuses - id
            }
        }
        onDispose { regs.forEach { it.remove() } }
    }
    DisposableEffect(uid) {
        val reg = db.collection("users").document(uid).collection("matchInvites").whereEqualTo("status", "pending").addSnapshotListener { snap, e ->
            if (e == null) friendInvites = snap?.documents.orEmpty().map { FriendInvite(it.id, it.getString("fromUid") ?: "", it.getString("fromName") ?: "Un amigo", it.getString("matchId") ?: "", it.getString("matchTitle") ?: "un partido") }
        }
        onDispose { reg.remove() }
    }
    val pending = matches.filter { statuses[it.id] == "pending" }
    val answered = matches.filter { statuses[it.id] == "accepted" || statuses[it.id] == "rejected" }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Invitaciones de organizadores", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (pending.isEmpty()) Text("Todavía no tenés invitaciones pendientes.", color = Color(0xFF4A4A4A))
        pending.forEach { match -> InvitationCard(match, uid, playerName, playerWhatsapp, ratingOf, showMessage) }

        Text("Tus amigos te invitaron", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (friendInvites.isEmpty()) Text("Cuando un amigo te sugiera un partido, aparece acá.", color = Color(0xFF4A4A4A))
        friendInvites.forEach { inv ->
            val match = matches.firstOrNull { it.id == inv.matchId }
            Card(shape = RoundedCornerShape(18.dp)) { Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("${inv.fromName} te invitó a postularte", fontWeight = FontWeight.Bold)
                Text(inv.matchTitle, style = MaterialTheme.typography.titleMedium)
                if (match == null) Text("Este partido ya no está disponible.", color = Color(0xFF4A4A4A))
                else {
                    Text("📅 ${match.dateLabel}")
                    Text("📍 ${listOf(match.venue, match.address, match.zone).filter { it.isNotBlank() }.joinToString(" · ")}")
                    Text("💰 Costo por jugador: ${match.price.ifBlank { "A confirmar" }}", fontWeight = FontWeight.SemiBold)
                }
                val inviteRef = db.collection("users").document(uid).collection("matchInvites").document(inv.id)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(enabled = match != null && match.status == "open", onClick = {
                        val m = match ?: return@Button
                        val appRef = db.collection("matches").document(m.id).collection("applications").document(uid)
                        appRef.get().addOnSuccessListener { existing ->
                            if (existing.exists()) { inviteRef.update("status", "accepted"); showMessage("Ya estabas postulado a este partido.") }
                            else {
                                val values = hashMapOf<String, Any>("uid" to uid, "playerName" to playerName, "status" to "pending", "createdAt" to Timestamp.now())
                                playerWhatsapp?.let { values["whatsapp"] = it }
                                val batch = db.batch()
                                batch.set(appRef, values)
                                batch.update(inviteRef, mapOf("status" to "accepted"))
                                batch.commit()
                                    .addOnSuccessListener {
                                        showMessage("Postulación enviada.")
                                        pushNotice(m.ownerUid, uid, "Nueva postulación", "$playerName quiere sumarse a ${m.title} (invitado por ${inv.fromName})")
                                        pushNotice(inv.fromUid, uid, "Tu amigo se postuló", "$playerName se postuló a ${m.title}")
                                    }
                                    .addOnFailureListener { showMessage("No se pudo postular: ${it.localizedMessage}") }
                            }
                        }.addOnFailureListener { showMessage("No se pudo postular: ${it.localizedMessage}") }
                    }) { Text("Postularme") }
                    TextButton(onClick = { inviteRef.update("status", "dismissed") }) { Text("Ahora no") }
                }
            } }
        }

        if (answered.isNotEmpty()) {
            Text("Respondidas", fontWeight = FontWeight.Bold)
            answered.forEach { match -> Text("${match.title} · ${statusLabel(statuses[match.id])}", color = Color(0xFF4A4A4A)) }
        }
    }
}

@Composable
private fun FriendsScreen(uid: String, myName: String, friends: List<FriendRow>, players: List<PlayerData>, matches: List<MatchData>, ranking: List<PlayerData>, showMessage: (String) -> Unit) {
    var requests by remember { mutableStateOf(listOf<AppRow>()) }
    DisposableEffect(uid) {
        val reg = db.collection("users").document(uid).collection("friendRequests").whereEqualTo("status", "pending").addSnapshotListener { snap, e ->
            if (e == null) requests = snap?.documents.orEmpty().map { AppRow(it.id, it.getString("fromName") ?: "Jugador", "pending") }
        }
        onDispose { reg.remove() }
    }
    val invitable = matches.filter { it.status == "open" && it.ownerUid != uid }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Mis amigos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Buscá jugadores en el Mapa y tocá Seguir. Cuando acepten, pueden invitarse entre sí a postularse a un partido.", fontWeight = FontWeight.SemiBold, color = Color(0xFF1B1B1B), fontSize = 13.sp)

        Text("Solicitudes recibidas", fontWeight = FontWeight.Bold)
        if (requests.isEmpty()) Text("No tenés solicitudes pendientes.", color = Color(0xFF4A4A4A))
        requests.forEach { r ->
            Card { Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Text("${r.name} quiere seguirte", fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = {
                        val me = db.collection("users").document(uid)
                        val other = db.collection("users").document(r.uid)
                        val batch = db.batch()
                        batch.update(me.collection("friendRequests").document(r.uid), mapOf("status" to "accepted", "respondedAt" to Timestamp.now()))
                        batch.set(me.collection("friends").document(r.uid), mapOf("uid" to r.uid, "name" to r.name, "since" to Timestamp.now()))
                        batch.set(other.collection("friends").document(uid), mapOf("uid" to uid, "name" to myName, "since" to Timestamp.now()))
                        batch.commit()
                            .addOnSuccessListener { showMessage("Ahora ${r.name} y vos son amigos."); pushNotice(r.uid, uid, "Solicitud aceptada", "$myName aceptó tu solicitud. ¡Ya pueden invitarse a partidos!") }
                            .addOnFailureListener { showMessage("No se pudo aceptar: ${it.localizedMessage}") }
                    }) { Text("Aceptar") }
                    TextButton(onClick = {
                        db.collection("users").document(uid).collection("friendRequests").document(r.uid)
                            .update(mapOf("status" to "rejected", "respondedAt" to Timestamp.now()))
                            .addOnFailureListener { showMessage("No se pudo rechazar: ${it.localizedMessage}") }
                    }) { Text("Rechazar") }
                }
            } }
        }

        Text("Amigos (${friends.size})", fontWeight = FontWeight.Bold)
        if (friends.isEmpty()) EmptyState("Todavía no seguís a nadie", "Abrí el Mapa, tocá un punto azul y seguí a otros jugadores.")
        friends.forEach { f ->
            val info = players.firstOrNull { it.uid == f.uid }
            var expanded by remember(f.uid) { mutableStateOf(false) }
            Card { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(f.name, fontWeight = FontWeight.Bold)
                info?.let { Text("${it.zone} · ${it.positions} · ${it.availability}", color = Color(0xFF333333), fontSize = 13.sp) }
                info?.let { ratingText(it.ratingCount, it.punctSum, it.levelSum) }?.let { Text(it, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1B1B1B)) }
                info?.whatsapp?.let { WhatsAppButton(it) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = { expanded = !expanded }) { Text(if (expanded) "Cerrar" else "Invitar a un partido") }
                    TextButton(onClick = {
                        val batch = db.batch()
                        batch.delete(db.collection("users").document(uid).collection("friends").document(f.uid))
                        batch.delete(db.collection("users").document(f.uid).collection("friends").document(uid))
                        batch.commit().addOnFailureListener { showMessage("No se pudo quitar: ${it.localizedMessage}") }
                    }) { Text("Dejar de seguir") }
                }
                if (expanded) {
                    if (invitable.isEmpty()) Text("No hay partidos abiertos para invitar ahora.", color = Color(0xFF4A4A4A))
                    invitable.forEach { m ->
                        TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                            val data = mapOf("fromUid" to uid, "fromName" to myName, "matchId" to m.id, "matchTitle" to m.title, "status" to "pending", "createdAt" to Timestamp.now())
                            db.collection("users").document(f.uid).collection("matchInvites").document("${m.id}_$uid").set(data)
                                .addOnSuccessListener { showMessage("Invitación enviada a ${f.name}."); pushNotice(f.uid, uid, "Un amigo te invitó a jugar", "$myName te invitó a postularte a ${m.title}") }
                                .addOnFailureListener { showMessage("No se pudo invitar: ${it.localizedMessage}") }
                        }) { Text("${m.title} · ${m.dateLabel}") }
                    }
                }
            } }
        }
        RankingSection(ranking, uid)
    }
}

@Composable
private fun NotificationsScreen(uid: String, notices: List<Notice>) {
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Avisos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { notices.filter { !it.read }.forEach { n -> db.collection("users").document(uid).collection("notifications").document(n.id).update("read", true) } }) { Text("Marcar leídos") }
        }
        if (notices.isEmpty()) EmptyState("Sin avisos", "Acá vas a ver invitaciones, postulaciones y confirmaciones.")
        notices.forEach { n ->
            Card(colors = CardDefaults.cardColors(containerColor = if (n.read) Color.White else Color(0xFFE7F4DD)), onClick = {
                if (!n.read) db.collection("users").document(uid).collection("notifications").document(n.id).update("read", true)
            }) { Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Text(n.title, fontWeight = FontWeight.Bold)
                Text(n.body)
                if (n.at > 0) Text(fmt.format(Date(n.at)), fontSize = 11.sp, color = Color(0xFF4A4A4A))
            } }
        }
    }
}

@Composable
private fun EmptyState(title: String, subtitle: String) { Card { Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(painterResource(R.drawable.ic_cancha), null, tint = Green, modifier = Modifier.size(36.dp)); Text(title, fontWeight = FontWeight.Bold); Text(subtitle, color = Color(0xFF4A4A4A)) } } }

// ---------- Filtros del mapa ----------
private data class MapFilter(val show: String = "Todo", val format: String = "Todos", val day: String = "Todos", val maxPrice: Long? = null)

private fun matchPasses(m: MatchData, f: MapFilter, now: Long): Boolean {
    if (f.show == "Jugadores") return false
    if (f.format != "Todos" && m.format != f.format) return false
    if (f.day != "Todos") {
        if (m.eventAtMs == 0L) return false
        val cal = Calendar.getInstance().apply { timeInMillis = m.eventAtMs }
        val today = Calendar.getInstance().apply { timeInMillis = now }
        val tomorrow = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, 1) }
        fun sameDay(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        val ok = when (f.day) {
            "Hoy" -> sameDay(cal, today)
            "Mañana" -> sameDay(cal, tomorrow)
            else -> cal.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY || cal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
        }
        if (!ok) return false
    }
    if (f.maxPrice != null) {
        val digits = m.price.filter(Char::isDigit)
        val price = digits.toLongOrNull() ?: return false
        if (price > f.maxPrice) return false
    }
    return true
}

private val WEEK_DAYS = listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom")
private fun dayAbbr(offset: Int): String {
    val c = Calendar.getInstance(); c.add(Calendar.DAY_OF_YEAR, offset)
    return WEEK_DAYS[(c.get(Calendar.DAY_OF_WEEK) + 5) % 7]   // Calendar: domingo = 1
}

private fun playerPasses(p: PlayerData, f: MapFilter): Boolean {
    if (f.show == "Partidos") return false
    return when (f.day) {
        "Todos" -> true
        "Hoy" -> p.availability == "Ahora mismo" || p.availability == "Esta noche" || p.availability.contains(dayAbbr(0))
        "Mañana" -> p.availability == "Mañana" || p.availability.contains(dayAbbr(1))
        else -> p.availability == "Fines de semana" || p.availability.contains("Sáb") || p.availability.contains("Dom")
    }
}

@Composable
private fun MapFilters(f: MapFilter, onChange: (MapFilter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val active = f != MapFilter()
    Card(shape = RoundedCornerShape(16.dp)) { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (active) "Filtros activos" else "Filtros", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (active) TextButton(onClick = { onChange(MapFilter()) }) { Text("Limpiar") }
            TextButton(onClick = { open = !open }) { Text(if (open) "Ocultar" else "Mostrar") }
        }
        if (open) {
            Text("Ver", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Todo", "Jugadores", "Partidos").forEach { FilterChip(f.show == it, { onChange(f.copy(show = it)) }, label = { Text(it) }) } }
            Text("Formato (partidos)", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Todos", "Fútbol 3", "Fútbol 5", "Fútbol 7", "Fútbol 11").forEach { FilterChip(f.format == it, { onChange(f.copy(format = it)) }, label = { Text(it) }) } }
            Text("Cuándo", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Todos", "Hoy", "Mañana", "Fin de semana").forEach { FilterChip(f.day == it, { onChange(f.copy(day = it)) }, label = { Text(it) }) } }
            Text("Costo máximo (partidos)", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf<Pair<String, Long?>>("Todos" to null, "\$3.000" to 3000L, "\$6.000" to 6000L, "\$10.000" to 10000L).forEach { (label, value) -> FilterChip(f.maxPrice == value, { onChange(f.copy(maxPrice = value)) }, label = { Text(label) }) }
            }
        }
    } }
}

// ---------- Chat del partido ----------
private data class ChatMsg(val id: String, val uid: String, val name: String, val text: String)

@Composable
private fun ChatPanel(matchId: String, uid: String, myName: String, showMessage: (String) -> Unit) {
    var msgs by remember(matchId) { mutableStateOf(listOf<ChatMsg>()) }
    var text by remember(matchId) { mutableStateOf("") }
    DisposableEffect(matchId) {
        val reg = db.collection("matches").document(matchId).collection("messages").orderBy("createdAt").limitToLast(100).addSnapshotListener { snap, e ->
            if (e != null) showMessage("No se pudo abrir el chat: ${e.localizedMessage}")
            else msgs = snap?.documents.orEmpty().map { ChatMsg(it.id, it.getString("uid") ?: "", it.getString("name") ?: "Jugador", it.getString("text") ?: "") }
        }
        onDispose { reg.remove() }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF3F6F1)), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Chat del partido", fontWeight = FontWeight.Bold)
            if (msgs.isEmpty()) Text("Todavía no hay mensajes. Coordiná acá con el equipo.", color = Color(0xFF4A4A4A), fontSize = 13.sp)
            msgs.forEach { m ->
                val mine = m.uid == uid
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                    Surface(color = if (mine) Lime else Color.White, shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.padding(8.dp)) {
                            if (!mine) Text(m.name, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Green)
                            Text(m.text)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(text, { text = it.take(500) }, placeholder = { Text("Escribí un mensaje") }, modifier = Modifier.weight(1f), maxLines = 3)
                IconButton(onClick = {
                    val t = text.trim()
                    if (t.isNotEmpty()) {
                        text = ""
                        db.collection("matches").document(matchId).collection("messages").add(mapOf("uid" to uid, "name" to myName, "text" to t, "createdAt" to Timestamp.now()))
                            .addOnFailureListener { showMessage("No se pudo enviar: ${it.localizedMessage}") }
                    }
                }) { Icon(Icons.Default.Send, "Enviar", tint = Green) }
            }
        }
    }
}

// ---------- Valoraciones ----------
@Composable
private fun StarPicker(value: Int, onChange: (Int) -> Unit) {
    Row { (1..5).forEach { i -> Text(if (i <= value) "★" else "☆", fontSize = 30.sp, color = Color(0xFFF9A825), modifier = Modifier.clickable { onChange(i) }.padding(horizontal = 3.dp)) } }
}

@Composable
private fun RateRow(matchId: String, myUid: String, myName: String, target: AppRow, alreadyRated: Boolean, showMessage: (String) -> Unit) {
    var punctuality by remember(target.uid) { mutableStateOf(0) }
    var level by remember(target.uid) { mutableStateOf(0) }
    var sent by remember(target.uid, alreadyRated) { mutableStateOf(alreadyRated) }
    Card { Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(target.name, fontWeight = FontWeight.Bold)
        if (sent) Text("✓ Ya valoraste a ${target.name}", color = Green, fontWeight = FontWeight.SemiBold)
        else {
            Text("Puntualidad", fontSize = 12.sp); StarPicker(punctuality) { punctuality = it }
            Text("Nivel de juego", fontSize = 12.sp); StarPicker(level) { level = it }
            Button(enabled = punctuality > 0 && level > 0, onClick = {
                val data = mapOf("fromUid" to myUid, "fromName" to myName, "matchId" to matchId, "punctuality" to punctuality, "level" to level, "createdAt" to Timestamp.now())
                val ratingId = "${matchId}_$myUid"
                val userRef = db.collection("users").document(target.uid)
                val batch = db.batch()
                batch.set(userRef.collection("ratings").document(ratingId), data)
                batch.update(userRef, mapOf("ratingCount" to FieldValue.increment(1L), "punctSum" to FieldValue.increment(punctuality.toLong()), "levelSum" to FieldValue.increment(level.toLong()), "lastRatingId" to ratingId))
                batch.commit()
                    .addOnSuccessListener { sent = true; showMessage("Valoración enviada.") }
                    .addOnFailureListener { showMessage("No se pudo valorar: ${it.localizedMessage}") }
            }) { Text("Enviar valoración") }
        }
    } }
}

@Composable
private fun RatePanel(matchId: String, myUid: String, myName: String, showMessage: (String) -> Unit) {
    var team by remember(matchId) { mutableStateOf(listOf<AppRow>()) }
    var rated by remember(matchId) { mutableStateOf(setOf<String>()) }
    DisposableEffect(matchId) {
        val reg = db.collection("matches").document(matchId).collection("participants").addSnapshotListener { snap, e ->
            if (e == null) team = snap?.documents.orEmpty().filter { it.id != myUid }.map { AppRow(it.id, it.getString("name") ?: "Jugador", "accepted") }
        }
        onDispose { reg.remove() }
    }
    LaunchedEffect(team.map { it.uid }.joinToString(",")) {
        team.forEach { t ->
            db.collection("users").document(t.uid).collection("ratings").document("${matchId}_$myUid").get().addOnSuccessListener { if (it.exists()) rated = rated + t.uid }
        }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF3F6F1)), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Valorá a los jugadores", fontWeight = FontWeight.Bold)
            if (team.isEmpty()) Text("No hay otros jugadores confirmados para valorar.", color = Color(0xFF4A4A4A), fontSize = 13.sp)
            team.forEach { t -> key(t.uid) { RateRow(matchId, myUid, myName, t, rated.contains(t.uid), showMessage) } }
        }
    }
}

// ---------- Salir de un partido / anular un partido ----------
private fun leaveMatch(m: MatchData, uid: String, name: String, showMessage: (String) -> Unit) {
    val matchRef = db.collection("matches").document(m.id)
    val partRef = matchRef.collection("participants").document(uid)
    val appRef = matchRef.collection("applications").document(uid)
    db.runTransaction(Transaction.Function<Boolean> { tx ->
        val match = tx.get(matchRef)
        val part = tx.get(partRef)
        val app = tx.get(appRef)
        if (part.exists()) {
            val needed = match.getLong("playersNeeded") ?: 0L
            tx.delete(partRef)
            tx.delete(db.collection("users").document(uid).collection("history").document(m.id))
            tx.update(matchRef, mapOf("playersNeeded" to needed + 1L, "status" to "open"))
            if (app.exists()) tx.delete(appRef)
        }
        true
    }).addOnSuccessListener {
        showMessage("Saliste del partido. Tu lugar quedó libre.")
        pushNotice(m.ownerUid, uid, "Un jugador se bajó", "$name salió de ${m.title}. Se liberó una vacante.")
    }.addOnFailureListener { showMessage("No se pudo salir: ${it.localizedMessage}") }
}

private fun cancelMatch(m: MatchData, notify: Set<String>, showMessage: (String) -> Unit) {
    db.collection("matches").document(m.id).update(mapOf("status" to "cancelled", "cancelledAt" to Timestamp.now()))
        .addOnSuccessListener {
            notify.forEach { pushNotice(it, m.ownerUid, "Partido anulado", "${m.title} (${m.dateLabel}) fue anulado por el organizador.") }
            showMessage("Partido anulado. Avisamos a ${notify.size} personas.")
        }
        .addOnFailureListener { showMessage("No se pudo anular: ${it.localizedMessage}") }
}

// ---------- Licencia ----------
/** El administrador no necesita licencia. Los demás pasan por el control de prueba / licencia. */
@Composable
private fun LicenseHost(uid: String, email: String, name: String, organizer: Boolean, isAdmin: Boolean, showMessage: (String) -> Unit, logout: () -> Unit, content: @Composable (LicenseStatus, Long, String, (LicenseStatus) -> Unit) -> Unit) {
    val ctx = LocalContext.current
    if (isAdmin) content(LicenseStatus(0L, 4_102_444_800_000L, "O"), License.now(ctx), "", { }) else LicenseGate(uid, email, name, organizer, showMessage, logout, content)
}

@Composable
private fun LicenseGate(uid: String, email: String, name: String, organizer: Boolean, showMessage: (String) -> Unit, logout: () -> Unit, content: @Composable (LicenseStatus, Long, String, (LicenseStatus) -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val deviceId = remember { License.deviceId(ctx) }
    var status by remember { mutableStateOf<LicenseStatus?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var nowMs by remember { mutableStateOf(License.now(ctx)) }
    LaunchedEffect(Unit) { while (true) { nowMs = License.now(ctx); delay(30_000) } }
    // Cuando el administrador genera tu código, se activa solo.
    DisposableEffect(uid) {
        val tried = HashSet<String>()
        val r = db.collection("licenseRequests").whereEqualTo("uid", uid).addSnapshotListener { snap, _ ->
            snap?.documents?.forEach { d ->
                val code = d.getString("code")
                if (d.getString("status") == "sent" && !code.isNullOrBlank() && tried.add(d.id)) {
                    val (ok, msg) = License.activate(ctx, code)
                    showMessage(msg)
                    if (ok) { status = status?.copy(licenseUntil = License.licenseUntil(ctx), tier = License.tier(ctx)); nowMs = License.now(ctx) }
                    d.reference.update(mapOf("status" to (if (ok) "activated" else "failed"), "activatedAt" to Timestamp.now()))
                }
            }
        }
        onDispose { r.remove() }
    }
    LaunchedEffect(uid, attempt) {
        failed = null
        val devRef = db.collection("devices").document(deviceId)
        val userRef = db.collection("users").document(uid)
        // Hora del servidor: evita ganar días cambiando el reloj del teléfono.
        userRef.set(mapOf("lastSeen" to FieldValue.serverTimestamp()), SetOptions.merge()).addOnSuccessListener {
            userRef.get().addOnSuccessListener { s -> s.getTimestamp("lastSeen")?.toDate()?.time?.let { License.setServerTime(ctx, it); nowMs = License.now(ctx) } }
        }
        fun finish(startMs: Long) { License.saveTrialStart(ctx, startMs); status = License.status(ctx, startMs) }
        devRef.get().addOnSuccessListener { snap ->
            if (snap.exists()) finish(snap.getTimestamp("trialStartedAt")?.toDate()?.time ?: System.currentTimeMillis())
            else devRef.set(mapOf("trialStartedAt" to FieldValue.serverTimestamp(), "createdBy" to uid))
                .addOnSuccessListener {
                    devRef.get().addOnSuccessListener { s2 -> finish(s2.getTimestamp("trialStartedAt")?.toDate()?.time ?: System.currentTimeMillis()) }
                        .addOnFailureListener { finish(System.currentTimeMillis()) }
                }
                .addOnFailureListener { e -> failed = "No se pudo iniciar la prueba gratis: ${e.localizedMessage}" }
        }.addOnFailureListener { e ->
            val cached = License.cachedTrialStart(ctx)
            if (cached > 0L) finish(cached) else failed = "No se pudo verificar la licencia: ${e.localizedMessage}. Conectate a internet y reintentá."
        }
    }
    val st = status
    val orgBlock = organizer && st != null && st.trialEnd <= nowMs && st.licenseUntil > nowMs && st.tier != "O"
    when {
        failed != null -> Column(Modifier.fillMaxSize().background(Canvas).systemBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(failed ?: "", textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { attempt++ }) { Text("Reintentar") }
            TextButton(onClick = logout) { Text("Cerrar sesión") }
        }
        st == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        nowMs >= st.until || orgBlock -> LicenseExpiredScreen(deviceId, email, name, uid, organizer, orgBlock, st, nowMs, showMessage, { status = it }, logout)
        else -> content(st, nowMs, deviceId) { status = it }
    }
}

@Composable
private fun LicenseExpiredScreen(deviceId: String, email: String, name: String, uid: String, organizer: Boolean, orgBlock: Boolean, status: LicenseStatus, nowMs: Long, showMessage: (String) -> Unit, onChanged: (LicenseStatus) -> Unit, logout: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Canvas).systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(color = Green, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.ic_cancha), null, tint = Color.Unspecified, modifier = Modifier.size(56.dp))
                Text(if (orgBlock) "Pasá tu licencia a organizador" else if (status.licenseUntil > 0L) "Tu licencia venció" else "Terminó tu prueba gratis", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Text(if (orgBlock) "Tu licencia es de jugador. Para seguir organizando partidos pagás solo la diferencia." else "Activá una licencia para seguir usando Fútbol Cerca.", color = Color.White.copy(alpha = .85f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        LicensePanel(deviceId, email, status, nowMs, organizer, uid, name, showMessage, onChanged)
        CreatorCard()
        TextButton(onClick = logout, modifier = Modifier.fillMaxWidth()) { Text("Cerrar sesión") }
    }
}

/** ¿Querés organizar partidos? Se pide con alias de cobro y DNI (frente y dorso) por WhatsApp al administrador. */
@Composable
private fun OrganizerCard(uid: String, profile: Map<String, Any>, showMessage: (String) -> Unit) {
    val context = LocalContext.current
    val prices = rememberPrices()
    val status = profile["orgStatus"] as? String ?: "none"
    val isOrg = (profile["role"] as? String ?: "Jugador") != "Jugador"
    var alias by remember { mutableStateOf(profile["orgAlias"] as? String ?: "") }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val name = profile["displayName"] as? String ?: ""
    fun sendWhatsApp(al: String) {
        val text = "Hola, soy $name y quiero ser organizador en Fútbol Cerca. Mi alias para cobrar es $al (está a mi nombre). Te mando foto del DNI, frente y dorso. ID: ${uid.take(8)}"
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WHATSAPP + "?text=" + Uri.encode(text)))) } catch (_: Exception) { }
    }
    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF4E0))) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("⚽ ¿Querés organizar partidos?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        when {
            isOrg -> Text("✅ ¡Ya sos organizador! Podés crear partidos y juntar a tu gente." + ((profile["orgAlias"] as? String)?.let { "\nTu alias de cobro: $it" } ?: ""), fontWeight = FontWeight.SemiBold)
            status == "pending" -> {
                Text("⏳ Recibimos tu pedido y lo estamos revisando. Si todavía no mandaste la foto del DNI por WhatsApp, mandala para que podamos aprobarte.", fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = { sendWhatsApp(profile["orgAlias"] as? String ?: alias) }, modifier = Modifier.fillMaxWidth()) { Text("Mandar el DNI por WhatsApp") }
            }
            else -> {
                if (status == "rejected") Text("❌ Tu pedido anterior no pudo aprobarse" + ((profile["orgNote"] as? String)?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "") + ". Podés intentarlo de nuevo.", color = Color(0xFFB3261E), fontWeight = FontWeight.SemiBold)
                Text("Si armás los partidos, juntás la plata y pagás la cancha, ¡esta es tu cancha! Para cuidar a todos los jugadores, primero verificamos que seas vos: te pedimos una foto del DNI (frente y dorso) y el alias de una cuenta a tu nombre.", fontSize = 14.sp, color = Color(0xFF333333))
                Surface(color = Color(0xFFFFE0B2), shape = RoundedCornerShape(12.dp)) { Text("💡 Ojo: ser organizador tiene otra licencia, más alta que la de jugador: ${money(prices.om)} por mes (trimestral ${money(prices.oq)} y anual ${money(prices.oa)}). Si ya pagaste la de jugador, solo se te cobra la diferencia.", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(10.dp)) }
                OutlinedTextField(alias, { alias = it.trim().take(40) }, label = { Text("Alias de tu cuenta para cobrar") }, singleLine = true, colors = fieldColors(Orange, Color(0xFFFFF1E6)), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it.take(200) }, label = { Text("Contanos algo de vos (opcional)") }, colors = fieldColors(Color(0xFF1677C8), Color(0xFFE8F3FD)), modifier = Modifier.fillMaxWidth(), minLines = 2)
                Button(enabled = !sending, onClick = {
                    if (alias.length < 6) { showMessage("Escribí el alias de tu cuenta."); return@Button }
                    sending = true
                    db.collection("users").document(uid).update(mapOf("orgStatus" to "pending", "orgAlias" to alias, "orgNote" to note, "orgRequestedAt" to Timestamp.now()))
                        .addOnSuccessListener {
                            sending = false
                            notifyAdmins(uid, "Quieren ser organizador", "$name pidió ser organizador. Alias de cobro: $alias. Te va a mandar el DNI por WhatsApp.")
                            showMessage("¡Pedido enviado! Ahora mandanos la foto del DNI por WhatsApp.")
                            sendWhatsApp(alias)
                        }
                        .addOnFailureListener { sending = false; showMessage("No se pudo enviar: ${it.localizedMessage}") }
                }, colors = ButtonDefaults.buttonColors(containerColor = Orange), modifier = Modifier.fillMaxWidth()) { Text("¡Quiero ser organizador!", fontWeight = FontWeight.Bold) }
            }
        }
    } }
}

private data class LicReq(val id: String, val uid: String, val name: String, val email: String, val deviceId: String, val plan: String, val tier: String, val price: Int, val days: Int, val whatsapp: String)

/** Pantalla del administrador: pedidos de licencia, generador, clave privada y solicitudes de organizador. */
@Composable
private fun AdminScreen(adminUid: String, pendingOrg: List<OrgRequest>, licReqs: List<LicReq>, players: List<PlayerData>, showMessage: (String) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var hasKey by remember { mutableStateOf(License.hasAdminKey(context)) }
    var pem by remember { mutableStateOf("") }
    var mDev by remember { mutableStateOf("") }
    var mTier by remember { mutableStateOf("J") }
    var mPlan by remember { mutableStateOf("M") }
    var mCode by remember { mutableStateOf("") }
    fun openWa(number: String, text: String) {
        val base = if (number.isBlank()) "https://wa.me/" else "https://wa.me/$number"
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$base?text=" + URLEncoder.encode(text, "UTF-8").replace("+", "%20")))) } catch (_: Exception) { }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(shape = RoundedCornerShape(22.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("🔑 Pedidos de licencia (${licReqs.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (!hasKey) Text("Para generar códigos cargá primero tu clave privada (más abajo).", color = Color(0xFFB3261E), fontWeight = FontWeight.SemiBold)
            if (licReqs.isEmpty()) Text("No hay pedidos pendientes.")
            licReqs.forEach { r ->
                Surface(color = Color(0xFFE8F3FD), shape = RoundedCornerShape(14.dp)) { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(r.name.ifBlank { r.email }, fontWeight = FontWeight.Bold)
                    Text("Licencia ${License.planName(r.plan)} de ${tierName(r.tier)} · ${money(r.price)}", fontWeight = FontWeight.SemiBold)
                    Text("${r.email}\nCelular: ${r.deviceId}" + (if (r.whatsapp.isNotBlank()) "\nWhatsApp: ${r.whatsapp}" else ""), fontSize = 12.sp, color = Color(0xFF333333))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = hasKey, onClick = {
                            val (code, err) = License.sign(context, r.deviceId, r.plan, r.tier, r.days)
                            if (code == null) { showMessage(err); return@Button }
                            db.collection("licenseRequests").document(r.id).update(mapOf("code" to code, "status" to "sent", "sentAt" to Timestamp.now()))
                                .addOnSuccessListener {
                                    pushNotice(r.uid, adminUid, "Tu licencia está lista 🔑", "Se activa sola al abrir la app.")
                                    showMessage("Código generado. ${r.name} lo recibe dentro de la app" + if (r.whatsapp.isNotBlank()) " y se abre WhatsApp para mandárselo también." else ".")
                                    if (r.whatsapp.isNotBlank()) openWa(normalizeWhatsapp(r.whatsapp), "Hola ${r.name}! Esta es tu licencia ${License.planName(r.plan)} de Fútbol Cerca. Se activa sola al abrir la app; si no, andá a Perfil → Licencia, pegá el código y tocá Activar:\n\n$code")
                                }
                                .addOnFailureListener { showMessage("No se pudo guardar: ${it.localizedMessage}") }
                        }, modifier = Modifier.weight(1f)) { Text("Generar y enviar") }
                        OutlinedButton(onClick = { db.collection("licenseRequests").document(r.id).update(mapOf("status" to "rejected")) }, modifier = Modifier.weight(1f)) { Text("Descartar") }
                    }
                } }
            }
        } }
        AdminPanel(adminUid, pendingOrg, showMessage)
        AdminPlayers(adminUid, players, showMessage)
        Card(shape = RoundedCornerShape(22.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("🧾 Generar un código a mano", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Para quien paga en persona o por otro medio. Pedile el ID que ve en Perfil → Licencia.", fontSize = 12.sp, color = Color(0xFF4A4A4A))
            OutlinedTextField(mDev, { mDev = it.uppercase().take(14) }, label = { Text("ID del celular (3FA9-12BC-77D0)") }, singleLine = true, colors = fieldColors(Color(0xFF1677C8), Color(0xFFE8F3FD)), modifier = Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { PickChip(mTier == "J", "Jugador") { mTier = "J" }; PickChip(mTier == "O", "Organizador") { mTier = "O" } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { PickChip(mPlan == "M", "Mensual") { mPlan = "M" }; PickChip(mPlan == "T", "Trimestral") { mPlan = "T" }; PickChip(mPlan == "A", "Anual") { mPlan = "A" } }
            Button(enabled = hasKey, onClick = {
                val (code, err) = License.sign(context, mDev, mPlan, mTier, License.planDays(mPlan))
                if (code == null) showMessage(err) else mCode = code
            }, modifier = Modifier.fillMaxWidth()) { Text("Generar código") }
            if (mCode.isNotBlank()) {
                Text(mCode, fontSize = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(mCode)); showMessage("Código copiado.") }, modifier = Modifier.weight(1f)) { Text("Copiar") }
                    OutlinedButton(onClick = { openWa("", "Esta es tu licencia ${License.planName(mPlan)} de Fútbol Cerca. En la app: Perfil → Licencia → pegá el código y tocá Activar:\n\n$mCode") }, modifier = Modifier.weight(1f)) { Text("Enviar por WhatsApp") }
                }
            }
        } }
        Card(shape = RoundedCornerShape(22.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("🔐 Clave privada de licencias", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (hasKey) {
                Text("✅ La clave está cargada en este teléfono.", fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = { License.clearAdminKey(context); hasKey = false }) { Text("Quitar la clave de este teléfono") }
            } else {
                Text("Abrí el archivo clave-privada-codemarket.pem con un editor de texto, copiá TODO su contenido y pegalo acá. Se guarda solo en este teléfono (nunca en la nube ni en la app).", fontSize = 12.sp, color = Color(0xFF4A4A4A))
                OutlinedTextField(pem, { pem = it }, label = { Text("Contenido del archivo .pem") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                Button(enabled = pem.isNotBlank(), onClick = {
                    if (License.saveAdminKey(context, pem)) { hasKey = true; pem = ""; showMessage("Clave guardada en este teléfono.") } else showMessage("Esa clave no es válida. Copiá el archivo completo, con las líneas BEGIN y END.")
                }) { Text("Guardar clave") }
            }
        } }
    }
}

/** Solo para administradores (uid en config/admin): aprueba o rechaza solicitudes de organizador. */
@Composable
private fun AdminPanel(adminUid: String, pending: List<OrgRequest>, showMessage: (String) -> Unit) {
    Card(shape = RoundedCornerShape(22.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("🧢 Solicitudes de organizador (${pending.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Comprobá que el titular del alias (lo ves en tu app del banco al transferir) coincida con el nombre del DNI que te llegó por WhatsApp.", fontSize = 12.sp, color = Color(0xFF4A4A4A))
        if (pending.isEmpty()) Text("No hay solicitudes pendientes.")
        pending.forEach { r ->
            var reason by remember(r.uid) { mutableStateOf("") }
            Surface(color = Color(0xFFF1F5EE), shape = RoundedCornerShape(14.dp)) { Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(r.name, fontWeight = FontWeight.Bold)
                Text("Alias: ${r.alias}", fontWeight = FontWeight.SemiBold)
                if (r.note.isNotBlank()) Text(r.note, fontSize = 13.sp)
                Text("ID: ${r.uid.take(8)}", fontSize = 12.sp, color = Color(0xFF4A4A4A))
                if (r.uid != adminUid) OutlinedTextField(reason, { reason = it.take(120) }, label = { Text("Motivo (solo si rechazás)") }, modifier = Modifier.fillMaxWidth())
                else Text("Es tu propia solicitud: no se puede aprobar ni rechazar, pero podés eliminarla.", fontSize = 12.sp, color = Color(0xFF4A4A4A))
                if (r.uid != adminUid) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        db.collection("users").document(r.uid).update(mapOf("role" to "Capitán", "orgStatus" to "approved", "orgDecidedAt" to Timestamp.now()))
                            .addOnSuccessListener { pushNotice(r.uid, adminUid, "Ya sos organizador ✅", "Verificamos tu identidad. Ya podés crear partidos."); showMessage("Aprobado: ${r.name}") }
                            .addOnFailureListener { showMessage("No se pudo aprobar: ${it.localizedMessage}") }
                    }, modifier = Modifier.weight(1f)) { Text("Aprobar") }
                    OutlinedButton(onClick = {
                        db.collection("users").document(r.uid).update(mapOf("orgStatus" to "rejected", "orgNote" to reason.trim(), "orgDecidedAt" to Timestamp.now()))
                            .addOnSuccessListener { pushNotice(r.uid, adminUid, "Solicitud de organizador rechazada", reason.ifBlank { "No pudimos verificar tus datos." }); showMessage("Rechazado: ${r.name}") }
                            .addOnFailureListener { showMessage("No se pudo rechazar: ${it.localizedMessage}") }
                    }, modifier = Modifier.weight(1f)) { Text("Rechazar") }
                }
                OutlinedButton(onClick = {
                    db.collection("users").document(r.uid).update(mapOf("orgStatus" to "none", "orgDecidedAt" to Timestamp.now()))
                        .addOnSuccessListener { showMessage("Solicitud eliminada: ${r.name}") }
                        .addOnFailureListener { showMessage("No se pudo eliminar: ${it.localizedMessage}") }
                }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFB3261E))) { Text("Eliminar solicitud (sin motivo ni aviso)") }
            } }
        }
    } }
}

/** Solo para administradores: lista de jugadores con opción de eliminarlos. */
@Composable
private fun AdminPlayers(adminUid: String, players: List<PlayerData>, showMessage: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<PlayerData?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val filtered = players.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }.sortedBy { it.name.lowercase() }
    val shown = filtered.take(50)
    Card(shape = RoundedCornerShape(22.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("👥 Jugadores (${players.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Eliminá cuentas de jugadores. La persona no podrá volver a entrar con ese usuario.", fontSize = 12.sp, color = Color(0xFF4A4A4A))
        OutlinedTextField(query, { query = it.take(60) }, label = { Text("Buscar por nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (shown.isEmpty()) Text("No hay jugadores para mostrar.")
        shown.forEach { p ->
            Surface(color = Color(0xFFF6F1F1), shape = RoundedCornerShape(14.dp)) { Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.zone} · ${p.positions}", fontSize = 12.sp, color = Color(0xFF4A4A4A), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("ID: ${p.uid.take(8)}", fontSize = 11.sp, color = Color(0xFF6A6A6A))
                }
                OutlinedButton(onClick = { toDelete = p }, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFB3261E))) { Text("Eliminar") }
            } }
        }
        if (filtered.size > shown.size) Text("Se muestran ${shown.size} de ${filtered.size}. Usá el buscador para encontrar a otros.", fontSize = 12.sp, color = Color(0xFF4A4A4A))
    } }
    toDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { if (!deleting) toDelete = null },
            title = { Text("¿Eliminar a ${p.name}?") },
            text = { Text("Se borra su perfil y desaparece del mapa y de las listas. Esta acción no se puede deshacer y esa cuenta no podrá volver a usar la app.") },
            confirmButton = {
                TextButton(enabled = !deleting, onClick = {
                    deleting = true
                    val batch = db.batch()
                    batch.set(db.collection("deletedUsers").document(p.uid), mapOf("name" to p.name, "deletedBy" to adminUid, "deletedAt" to Timestamp.now()))
                    batch.delete(db.collection("users").document(p.uid).collection("private").document("contact"))
                    batch.delete(db.collection("users").document(p.uid))
                    batch.commit()
                        .addOnSuccessListener { deleting = false; toDelete = null; showMessage("Jugador eliminado: ${p.name}") }
                        .addOnFailureListener { deleting = false; toDelete = null; showMessage("No se pudo eliminar: ${it.localizedMessage}") }
                }) { Text("Eliminar", color = Color(0xFFB3261E), fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(enabled = !deleting, onClick = { toDelete = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun LicensePanel(deviceId: String, email: String, status: LicenseStatus, nowMs: Long, organizer: Boolean, uid: String, name: String, showMessage: (String) -> Unit, onChanged: (LicenseStatus) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val prices = rememberPrices()
    val tier = if (organizer) "O" else "J"
    val paid = status.licenseUntil > nowMs
    val dayMs = 24L * 3600_000L
    val remainingDays = if (paid) ((status.licenseUntil - nowMs + dayMs - 1) / dayMs).toInt() else 0
    val upgrade = organizer && paid && status.tier != "O"
    val diff = if (upgrade) (((prices.om - prices.pm) * remainingDays) / 30.0).roundToInt() else 0
    var plan by remember(upgrade) { mutableStateOf(if (upgrade) "U" else "T") }
    var code by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var myReqs by remember { mutableStateOf(listOf<String>()) }
    LaunchedEffect(uid) {
        db.collection("users").document(uid).collection("private").document("contact").get().addOnSuccessListener { d -> d.getString("whatsapp")?.let { if (phone.isBlank()) phone = it } }
    }
    DisposableEffect(uid) {
        val r = db.collection("licenseRequests").whereEqualTo("uid", uid).addSnapshotListener { snap, _ ->
            myReqs = snap?.documents.orEmpty().filter { it.getString("status") == "pending" }.map { "${License.planName(it.getString("plan") ?: "M")} de ${tierName(it.getString("tier") ?: "J")}" }
        }
        onDispose { r.remove() }
    }
    val statusLine = when {
        paid -> "✅ Licencia de ${tierName(status.tier)} activa · quedan ${License.remaining(status.licenseUntil - nowMs)} (vence ${License.formatDate(status.licenseUntil)})"
        status.trialEnd > nowMs -> "🎁 Prueba gratis · quedan ${License.remaining(status.trialEnd - nowMs)} (hasta ${License.formatDate(status.trialEnd)})"
        else -> "⛔ Sin licencia activa"
    }
    fun planPrice(pl: String) = if (pl == "U") diff else prices.of(tier, pl)
    fun pct(pl: String): Int { val full = prices.of(tier, "M") * (if (pl == "T") 3 else 12); return if (full > 0) 100 - planPrice(pl) * 100 / full else 0 }
    Card(shape = RoundedCornerShape(22.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("🔑 Licencia ${if (organizer) "de organizador" else "de jugador"}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(statusLine, fontWeight = FontWeight.Bold, color = Color(0xFF1B1B1B))
        if (organizer) Surface(color = Color(0xFFFFE0B2), shape = RoundedCornerShape(12.dp)) { Text("💡 Como organizador, el valor de la licencia es mayor que el de jugador (${money(prices.om)} por mes contra ${money(prices.pm)}). Si ya pagaste la de jugador, solo se te cobra la diferencia por los días que te quedan.", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(10.dp)) }
        Text("Elegí tu plan (${License.TRIAL_DAYS} días de prueba gratis al instalar):", fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (upgrade) PickChip(plan == "U", "Solo la diferencia · ${money(diff)}") { plan = "U" }
            PickChip(plan == "M", "Mensual · ${money(planPrice("M"))}") { plan = "M" }
            PickChip(plan == "T", "Trimestral · ${money(planPrice("T"))} (−${pct("T")}%)") { plan = "T" }
            PickChip(plan == "A", "Anual · ${money(planPrice("A"))} (−${pct("A")}%)") { plan = "A" }
        }
        if (plan == "U") Text("Te quedan $remainingDays días de licencia de jugador. Pagás ${money(diff)} y pasás a organizador sin cambiar la fecha de vencimiento.", fontSize = 13.sp, color = Color(0xFF333333))
        if (myReqs.isNotEmpty()) Text("⏳ Pedido enviado: licencia ${myReqs.first()}. Cuando se confirme el pago se activa sola.", fontWeight = FontWeight.Bold, color = Color(0xFF9A5B00))
        Text("1) Tocá \"Pedir licencia\" y coordiná el pago con CodeMarket por WhatsApp.\n2) Cuando se confirma, la licencia se activa sola en este celular (también te llega el código por WhatsApp).", fontSize = 13.sp, color = Color(0xFF333333))
        if (phone.isBlank()) OutlinedTextField(phone, { phone = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(20) }, label = { Text("Tu WhatsApp (para enviarte el código)") }, singleLine = true, colors = fieldColors(Color(0xFF1FA34A), Color(0xFFE6F6EA)), modifier = Modifier.fillMaxWidth())
        Text("ID de este celular: $deviceId", fontWeight = FontWeight.Bold, color = Color(0xFF1B1B1B))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(enabled = !sending, colors = ButtonDefaults.buttonColors(containerColor = Orange), onClick = {
                val price = planPrice(plan)
                val days = if (plan == "U") 0 else License.planDays(plan)
                sending = true
                db.collection("licenseRequests").add(mapOf("uid" to uid, "name" to name, "email" to email, "deviceId" to deviceId, "plan" to plan, "tier" to tier, "price" to price, "days" to days, "whatsapp" to phone.trim(), "status" to "pending", "createdAt" to Timestamp.now()))
                    .addOnSuccessListener {
                        sending = false
                        notifyAdmins(uid, "Pedido de licencia", "$name (${email}) quiere la licencia ${License.planName(plan)} de ${tierName(tier)} por ${money(price)}. Celular: $deviceId. WhatsApp: ${phone.trim().ifBlank { "no indicó" }}")
                        val msg = "Hola CodeMarket! Quiero la licencia ${License.planName(plan)} de ${tierName(tier)} de Fútbol Cerca (${money(price)}).\nID de mi celular: $deviceId\nMi cuenta: $email"
                        showMessage("¡Pedido enviado! Coordiná el pago por WhatsApp; cuando se confirme se activa sola.")
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$WHATSAPP?text=" + URLEncoder.encode(msg, "UTF-8").replace("+", "%20")))) } catch (_: Exception) { }
                    }
                    .addOnFailureListener { sending = false; showMessage("No se pudo enviar el pedido: ${it.localizedMessage}") }
            }) { Text("Pedir licencia") }
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(deviceId)); showMessage("ID copiado: $deviceId") }) { Text("Copiar ID") }
        }
        OutlinedTextField(code, { code = it }, label = { Text("¿Ya tenés un código? Pegalo acá") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        Button(enabled = code.isNotBlank(), onClick = {
            val (ok, msg) = License.activate(context, code)
            showMessage(msg)
            if (ok) { code = ""; onChanged(status.copy(licenseUntil = License.licenseUntil(context), tier = License.tier(context))) }
        }, modifier = Modifier.fillMaxWidth()) { Text("Activar licencia") }
    } }
}

@Composable
private fun CreatorCard() {
    val context = LocalContext.current
    Card(colors = CardDefaults.cardColors(containerColor = Green), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Desarrollada por", color = Color.White.copy(alpha = .8f), fontSize = 12.sp)
            Text("CodeMarket", color = Lime, fontWeight = FontWeight.Black, fontSize = 22.sp)
            Text("Licencias, soporte y desarrollo de apps a medida", color = Color.White, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WHATSAPP))) }, colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Green)) {
                Icon(Icons.Default.Chat, null); Spacer(Modifier.width(6.dp)); Text("WhatsApp 261 511-7220", fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------- Mapa: un dedo mueve la pantalla, dos dedos mueven el mapa ----------
private class TwoFingerMapView(context: Context) : MapView(context) {
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(false)
            MotionEvent.ACTION_POINTER_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        // Con un solo dedo arrastrando, el mapa no se mueve: se desplaza la pantalla.
        if (ev.pointerCount == 1 && ev.actionMasked == MotionEvent.ACTION_MOVE) return false
        return super.dispatchTouchEvent(ev)
    }
}

// ---------- Valoraciones, ranking e historial ----------
private fun ratingText(count: Long, punctSum: Long, levelSum: Long): String? {
    if (count <= 0L) return null
    return String.format(Locale.US, "⭐ Puntualidad %.1f · Nivel %.1f (%d)", punctSum.toDouble() / count, levelSum.toDouble() / count, count)
}

private fun ratingScore(p: PlayerData): Double = if (p.ratingCount <= 0L) 0.0 else (p.punctSum + p.levelSum).toDouble() / (2.0 * p.ratingCount)

@Composable
private fun RankingSection(ranking: List<PlayerData>, myUid: String) {
    Text("🏆 Ranking de jugadores", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Text("Según las valoraciones de puntualidad y nivel que dejan sus compañeros.", fontSize = 13.sp, color = Color(0xFF333333))
    if (ranking.isEmpty()) Text("Todavía no hay valoraciones. Después de cada partido, valorá a tus compañeros.", color = Color(0xFF4A4A4A))
    ranking.forEachIndexed { i, p ->
        Card(colors = CardDefaults.cardColors(containerColor = if (p.uid == myUid) Color(0xFFE7F4DD) else Color.White)) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(when (i) { 0 -> "🥇"; 1 -> "🥈"; 2 -> "🥉"; else -> "#${i + 1}" }, fontSize = 20.sp, modifier = Modifier.width(44.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (p.uid == myUid) "${p.name} (vos)" else p.name, fontWeight = FontWeight.Bold)
                    Text("${p.zone} · ${p.positions}", fontSize = 12.sp, color = Color(0xFF4A4A4A))
                }
                Text(String.format(Locale.US, "%.1f ⭐", ratingScore(p)), fontWeight = FontWeight.Bold)
            }
        }
    }
}

private data class HistoryRow(val id: String, val title: String, val dateLabel: String, val venue: String, val zone: String, val owner: String, val eventAtMs: Long)

@Composable
private fun MyMatchesHistory(history: List<HistoryRow>, nowMs: Long) {
    val played = history.count { it.eventAtMs in 1..nowMs }
    val next = history.count { it.eventAtMs > nowMs }
    Card(shape = RoundedCornerShape(22.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("📒 Mis partidos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Jugados: $played · Próximos: $next", fontWeight = FontWeight.SemiBold)
        if (history.isEmpty()) Text("Cuando te confirmen en un partido aparece acá.", color = Color(0xFF4A4A4A))
        history.forEach { h ->
            val done = h.eventAtMs in 1..nowMs
            Text("${if (done) "✓ Jugado" else "⏳ Próximo"} · ${h.title}", fontWeight = FontWeight.Bold)
            Text("${h.dateLabel} · ${listOf(h.venue, h.zone).filter { it.isNotBlank() }.joinToString(" · ")} · Organiza ${h.owner}", fontSize = 12.sp, color = Color(0xFF4A4A4A))
        }
    } }
}

/** Quiénes ya están confirmados en un partido (para decidir si te postulás). */
@Composable
private fun ConfirmedList(matchId: String, ratingOf: Map<String, String>) {
    var team by remember(matchId) { mutableStateOf(listOf<AppRow>()) }
    var open by remember(matchId) { mutableStateOf(true) }
    DisposableEffect(matchId) {
        val reg = db.collection("matches").document(matchId).collection("participants").addSnapshotListener { snap, e ->
            if (e == null) team = snap?.documents.orEmpty().map { AppRow(it.id, it.getString("name") ?: "Jugador", "accepted") }
        }
        onDispose { reg.remove() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("👥 Ya confirmados (${team.size})", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { open = !open }) { Text(if (open) "Ocultar" else "Ver") }
        }
        if (open) {
            if (team.isEmpty()) Text("Todavía no hay nadie confirmado. ¡Serías el primero!", color = Color(0xFF4A4A4A), fontSize = 13.sp)
            team.forEach { p ->
                Text("✓ ${p.name}", fontWeight = FontWeight.SemiBold)
                ratingOf[p.uid]?.let { Text(it, fontSize = 12.sp, color = Color(0xFF4A4A4A)) }
            }
        }
    }
}
