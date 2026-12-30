package com.aurora

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import org.json.JSONObject

/**
 * 0.35: hace el paso listo de un pendiente ([Paso]). El mensaje nunca sale solo: se abre WhatsApp (o los SMS) con el texto puesto y la
 * persona toca enviar ahí. Llamar y navegar van por el mismo camino que cuando se piden hablando ([PhoneActions]).
 */
object PasoTelefono {
    private val WHATSAPP = listOf("com.whatsapp", "com.whatsapp.w4b")

    /** "" si se hizo; si no, por qué no, para enseñarlo tal cual. */
    fun haz(ctx: Context, texto: String): String {
        val o = runCatching { JSONObject(texto) }.getOrNull() ?: return "No entendí ese paso."
        val p = Paso(o.optString("kind"), o.optString("who").trim(), o.optString("text").trim())
        p.falta()?.let { return it }
        if (!p.delTelefono) return "Ese paso se hace en la pantalla."
        return when (p.kind) {
            Paso.MENSAJE -> mensaje(ctx, p)
            Paso.LLAMADA -> motivo(PhoneActions.call(ctx, p.who))
            else -> motivo(PhoneActions.navigate(ctx, p.who))
        }
    }

    private fun motivo(r: Pair<Boolean, String>) = if (r.first) "" else r.second.replaceFirstChar { it.uppercase() }

    private fun mensaje(ctx: Context, p: Paso): String {
        if (!ContactMatch.isNumber(p.who) && ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return "Falta el permiso de contactos. Dalo en Conexiones."
        val quien = when (val q = PasoContacto.elige(p.who, runCatching { contactos(ctx) }.getOrDefault(emptyList()))) {
            is PasoContacto.Quien.No -> return q.porque
            is PasoContacto.Quien.Uno -> q
        }
        val whats = WHATSAPP.filter { runCatching { ctx.packageManager.getPackageInfo(it, 0) }.isSuccess }
        val numero = quien.numeros.firstNotNullOfOrNull { Telefono.internacional(it) }
        if (whats.isNotEmpty() && numero == null) return "El número de ${quien.nombre} no está completo en tus contactos. Agrégale la lada."
        val abre = whats.map { Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$numero?text=${Uri.encode(p.text)}")).setPackage(it) } +
            // sin WhatsApp (o si no quiso abrir): un SMS con el texto puesto
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(numero?.let { "+$it" } ?: quien.numeros[0]))).putExtra("sms_body", p.text)
        val abrio = abre.any { i -> runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
        return if (abrio) "" else "No encontré WhatsApp ni una app de mensajes."
    }

    /** Todos los números, con el predeterminado, el principal y el celular primero (el mismo orden que al llamar). */
    private fun contactos(ctx: Context): List<Contacto> {
        val out = mutableListOf<Contacto>()
        val tel = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        ctx.contentResolver.query(
            tel, arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null,
            "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC, ${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC, " +
                "CASE WHEN ${ContactsContract.CommonDataKinds.Phone.TYPE} = ${ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE} THEN 0 ELSE 1 END",
        )?.use { c -> while (c.moveToNext()) out.add(Contacto(c.getLong(0), c.getString(1) ?: continue, c.getString(2) ?: continue)) }
        return out
    }
}
