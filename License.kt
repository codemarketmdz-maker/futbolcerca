package com.futbolcerca.app

import android.content.Context
import android.provider.Settings
import android.util.Base64
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Fin de la prueba gratis y fin de la licencia pagada (milisegundos). */
/** tier: J = licencia de jugador, O = licencia de organizador. */
data class LicenseStatus(val trialEnd: Long, val licenseUntil: Long, val tier: String = "J") {
    val until: Long get() = maxOf(trialEnd, licenseUntil)
}

/**
 * Licencias por celular. El código lo firma CodeMarket con su clave privada (generador-licencias.html)
 * y la app solo lleva la clave pública: sin la privada no se puede fabricar un código válido.
 * El código solo sirve para el ID del celular para el que se generó.
 */
object License {
    const val TRIAL_DAYS = 15
    private const val DAY = 24L * 3600_000L
    private const val PUBLIC_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAELTlxCOop2IQ+LkQZRZsexT3dcH7Coi52dIOeJlovZxmyWBgk1hJ4hn29Xu8jn6/vk7tk04CrUqW3mndQ1+wHbQ=="
    private val AR: TimeZone = TimeZone.getTimeZone("America/Argentina/Buenos_Aires")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("licencia", Context.MODE_PRIVATE)

    /** ID corto y estable de este celular (ej. 3FA9-12BC-77D0). Se muestra al usuario para pedir la licencia. */
    fun deviceId(ctx: Context): String {
        val raw = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "desconocido"
        val h = MessageDigest.getInstance("SHA-256").digest(("futbolcerca:" + raw).toByteArray()).joinToString("") { "%02X".format(it) }
        return h.substring(0, 4) + "-" + h.substring(4, 8) + "-" + h.substring(8, 12)
    }

    /** Hora "confiable": reloj del teléfono corregido con la hora del servidor, y nunca hacia atrás. */
    fun now(ctx: Context): Long {
        val p = prefs(ctx)
        val last = p.getLong("last", 0L)
        val t = System.currentTimeMillis() + p.getLong("offset", 0L)
        val v = maxOf(t, last)
        if (v != last) p.edit().putLong("last", v).apply()
        return v
    }

    fun setServerTime(ctx: Context, serverMs: Long) {
        prefs(ctx).edit().putLong("offset", serverMs - System.currentTimeMillis()).putLong("last", serverMs).apply()
    }

    fun cachedTrialStart(ctx: Context): Long = prefs(ctx).getLong("trialStart", 0L)
    fun saveTrialStart(ctx: Context, ms: Long) { prefs(ctx).edit().putLong("trialStart", ms).apply() }
    fun licenseUntil(ctx: Context): Long = prefs(ctx).getLong("until", 0L)
    fun tier(ctx: Context): String = prefs(ctx).getString("tier", "J") ?: "J"
    fun status(ctx: Context, trialStart: Long) = LicenseStatus(trialStart + TRIAL_DAYS * DAY, licenseUntil(ctx), tier(ctx))

    private class Activation(val plan: String, val issue: String, val days: Int, val tier: String)

    fun planName(plan: String) = when (plan) { "M" -> "mensual"; "T" -> "trimestral"; "A" -> "anual"; else -> "de diferencia a organizador" }
    fun planDays(plan: String) = when (plan) { "M" -> 30; "T" -> 90; "A" -> 365; else -> 0 }

    /** Verifica y activa un código. Devuelve (éxito, mensaje para mostrar). */
    fun activate(ctx: Context, token: String): Pair<Boolean, String> {
        val (a, err) = parse(token, deviceId(ctx))
        if (a == null) return false to err
        val now = now(ctx)
        val issueMs = try { SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = AR }.parse(a.issue)!!.time } catch (_: Exception) { return false to "El código tiene una fecha inválida." }
        if (now < issueMs - 2 * DAY) return false to "La fecha del código es futura. Revisá la fecha de tu celular."
        if (now > issueMs + 15 * DAY) return false to "Este código venció (se puede activar hasta 15 días después de generarlo). Pedí uno nuevo."
        val p = prefs(ctx)
        val hash = MessageDigest.getInstance("SHA-256").digest(token.filter { !it.isWhitespace() }.toByteArray()).joinToString("") { "%02x".format(it) }.substring(0, 24)
        val used = p.getStringSet("usedCodes", emptySet()) ?: emptySet()
        if (used.contains(hash)) return false to "Este código ya fue usado."
        val oldUntil = p.getLong("until", 0L)
        val oldTier = p.getString("tier", "J") ?: "J"
        val active = oldUntil > now
        val until: Long; val tier: String
        if (a.plan == "U") {          // diferencia: pasa la licencia vigente a organizador sin cambiar su vencimiento
            if (!active) return false to "Este código es para pasar a organizador una licencia vigente, y hoy no tenés ninguna activa."
            until = oldUntil + a.days * DAY; tier = "O"
        } else {
            until = maxOf(now, oldUntil) + a.days * DAY
            tier = if (a.tier == "O" || (active && oldTier == "O")) "O" else "J"
        }
        p.edit().putLong("until", until).putString("tier", tier).putString("lastIssue", a.issue).putStringSet("usedCodes", HashSet(used) + hash).apply()
        return true to "¡Licencia ${planName(a.plan)} ${if (tier == "O") "de organizador " else ""}activada! Vence el ${formatDate(until)}."
    }

    private fun parse(token: String, dev: String): Pair<Activation?, String> {
        val bad = "El código no es válido. Copialo completo, tal como te lo enviaron."
        val raw = try { Base64.decode(token.filter { !it.isWhitespace() }, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP) } catch (_: Exception) { return null to bad }
        if (raw.size < 70) return null to bad
        val len = raw[0].toInt() and 0xFF
        if (raw.size != 1 + len + 64) return null to bad
        val payload = raw.copyOfRange(1, 1 + len)
        val sig = raw.copyOfRange(1 + len, raw.size)
        val ok = try {
            val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(PUBLIC_KEY, Base64.DEFAULT)))
            val s = Signature.getInstance("SHA256withECDSA")
            s.initVerify(pub); s.update(payload); s.verify(p1363ToDer(sig))
        } catch (_: Exception) { false }
        if (!ok) return null to bad
        val parts = String(payload, Charsets.US_ASCII).split("|")
        // FC1|celular|plan|fecha (versión anterior, licencia de jugador)  ·  FC2|celular|plan|fecha|tier|días
        val tier: String; val days: Int
        if (parts.size == 4 && parts[0] == "FC1") { if (parts[2] != "M" && parts[2] != "T") return null to bad; tier = "J"; days = planDays(parts[2]) }
        else if (parts.size == 6 && parts[0] == "FC2") {
            if (parts[2] !in listOf("M", "T", "A", "U") || parts[4] !in listOf("J", "O")) return null to bad
            tier = parts[4]; days = parts[5].toIntOrNull()?.takeIf { it in 0..800 } ?: return null to bad
        } else return null to bad
        if (parts[1] != dev) return null to "Este código es de otro celular. El ID de este celular es $dev."
        return Activation(parts[2], parts[3], days, tier) to ""
    }

    // ---- Solo para el administrador: firmar códigos desde la app con la clave privada que pega en su propio teléfono ----
    private fun adminPrefs(ctx: Context) = ctx.getSharedPreferences("admin_key", Context.MODE_PRIVATE)
    fun hasAdminKey(ctx: Context) = !adminPrefs(ctx).getString("pem", "").isNullOrBlank()
    fun saveAdminKey(ctx: Context, pem: String): Boolean {
        return try { loadPrivate(pem); adminPrefs(ctx).edit().putString("pem", pem).apply(); true } catch (_: Exception) { false }
    }
    fun clearAdminKey(ctx: Context) { adminPrefs(ctx).edit().clear().apply() }
    private fun loadPrivate(pem: String): java.security.PrivateKey {
        val b64 = pem.replace(Regex("-----[^-]+-----"), "").filter { !it.isWhitespace() }
        return KeyFactory.getInstance("EC").generatePrivate(java.security.spec.PKCS8EncodedKeySpec(Base64.decode(b64, Base64.DEFAULT)))
    }
    /** Genera el código de licencia (mismo formato que generador-licencias.html). */
    fun sign(ctx: Context, dev: String, plan: String, tier: String, days: Int): Pair<String?, String> {
        val pem = adminPrefs(ctx).getString("pem", "") ?: ""
        if (pem.isBlank()) return null to "Primero cargá la clave privada."
        val d = dev.trim().uppercase(Locale.ROOT)
        if (!Regex("[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}").matches(d)) return null to "El ID del celular debe verse así: 3FA9-12BC-77D0."
        return try {
            val issue = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = AR }.format(Date(now(ctx)))
            val payload = "FC2|$d|$plan|$issue|$tier|$days".toByteArray(Charsets.US_ASCII)
            val sg = Signature.getInstance("SHA256withECDSA"); sg.initSign(loadPrivate(pem)); sg.update(payload)
            val sig = derToP1363(sg.sign())
            val out = byteArrayOf(payload.size.toByte()) + payload + sig
            Base64.encodeToString(out, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP) to ""
        } catch (e: Exception) { null to "No se pudo firmar: ${e.localizedMessage}" }
    }
    private fun derToP1363(der: ByteArray): ByteArray {
        var i = 2; if (der[1].toInt() and 0x80 != 0) i = 2 + (der[1].toInt() and 0x7F)
        fun read(): ByteArray { val n = der[i + 1].toInt() and 0xFF; val v = der.copyOfRange(i + 2, i + 2 + n); i += 2 + n; return v }
        fun fix(v: ByteArray): ByteArray { var t = v; while (t.size > 32 && t[0].toInt() == 0) t = t.copyOfRange(1, t.size); return ByteArray(32 - t.size) + t }
        val r = fix(read()); val sv = fix(read())
        return r + sv
    }

    /** La firma viene como r||s (64 bytes); Java la espera en formato DER. */
    private fun p1363ToDer(sig: ByteArray): ByteArray {
        fun asInt(b: ByteArray): ByteArray {
            var i = 0
            while (i < b.size - 1 && b[i].toInt() == 0) i++
            var v = b.copyOfRange(i, b.size)
            if (v[0].toInt() and 0x80 != 0) v = byteArrayOf(0) + v
            return byteArrayOf(0x02, v.size.toByte()) + v
        }
        val r = asInt(sig.copyOfRange(0, 32)); val s = asInt(sig.copyOfRange(32, 64))
        return byteArrayOf(0x30, (r.size + s.size).toByte()) + r + s
    }

    fun remaining(ms: Long): String {
        if (ms <= 0) return "0 d 0 h"
        val d = ms / DAY; val h = (ms % DAY) / 3600_000L
        return "$d d $h h"
    }
    fun formatDate(ms: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).apply { timeZone = AR }.format(Date(ms))
}
