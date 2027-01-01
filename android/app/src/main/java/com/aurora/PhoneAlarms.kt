package com.aurora

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Los recordatorios del hub, puestos como alarmas en el teléfono: suenan aunque la PC esté apagada o sin red.
 * El hub dice qué viene; aquí se ponen, se quitan las que ya no van y se le avisa cuáles quedaron puestas
 * (para que no las mande además él).
 */
object PhoneAlarms {
    private const val KEY = "alarms"
    private const val SNOOZED = "snoozed"   // las pospuestas desde la notificación: el hub no las conoce
    private const val SONARON = "alarms_rang"   // 0.35.2: las que ya sonaron, para no avisarlas otra vez al encender el teléfono
    private const val SNOOZE_MINUTES = 10L
    private const val PERDIDA_HORAS = 24L       // más vieja que esto ya no se avisa de golpe: queda vencida en la Agenda
    private const val GRACIA_MINUTOS = 2L       // Android puede atrasar un poco una alarma: antes de esto no se da por perdida
    private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)
    private fun now() = LocalDateTime.now().format(ISO)

    private fun parse(array: JSONArray?): List<AlarmPlan.Item> = (0 until (array?.length() ?: 0)).mapNotNull { i ->
        val o = array!!.optJSONObject(i) ?: return@mapNotNull null
        if (!o.has("id") || !o.has("due")) null else AlarmPlan.Item(o.optInt("id"), o.optString("due"), o.optString("text"))
    }

    private fun saved(ctx: Context, key: String = KEY) = parse(runCatching { JSONArray(prefs(ctx).getString(key, "[]")) }.getOrNull())

    private fun store(ctx: Context, key: String, items: List<AlarmPlan.Item>): JSONArray {
        val json = JSONArray()
        items.forEach { json.put(JSONObject().put("id", it.id).put("due", it.due).put("text", it.text)) }
        prefs(ctx).edit().putString(key, json.toString()).apply()
        return json
    }

    /** Bloqueante: llamar fuera del hilo principal. */
    @Synchronized fun sync(ctx: Context) {
        val r = HubClient.call("GET", "/reminders/upcoming")
        if (!r.ok) return   // hub apagado o anterior: las alarmas puestas se quedan como están
        val wanted = parse(runCatching { JSONObject(r.body).optJSONArray("items") }.getOrNull() ?: return)
        val now = now()
        avisaPerdidas(ctx)   // antes de cambiar la lista guardada: después ya no se sabría cuáles eran
        AlarmPlan.toCancel(saved(ctx), wanted, now).forEach { cancel(ctx, it) }
        val set = AlarmPlan.toSet(wanted, now).filter { schedule(ctx, it) }
        val json = store(ctx, KEY, set)
        HubClient.call("POST", "/reminders/scheduled", JSONObject().put("items", json).toString())
    }

    /**
     * Sin conexión (0.24): las alarmas se acomodan con la agenda guardada en el teléfono (lo que cambiaste sin red).
     * No le avisa al hub; al volver la conexión, [sync] lo deja todo como diga el hub.
     */
    @Synchronized fun local(ctx: Context, wanted: List<AlarmPlan.Item>) {
        val now = now()
        AlarmPlan.toCancel(saved(ctx), wanted, now).forEach { cancel(ctx, it) }
        store(ctx, KEY, AlarmPlan.toSet(wanted, now).filter { schedule(ctx, it) })
    }

    /** Al reiniciar el teléfono Android borra las alarmas: se vuelven a poner desde lo guardado. */
    @Synchronized fun restore(ctx: Context) {
        avisaPerdidas(ctx)
        AlarmPlan.toSet(saved(ctx) + saved(ctx, SNOOZED), now()).forEach { schedule(ctx, it) }
    }

    private fun sonaron(ctx: Context) = prefs(ctx).getString(SONARON, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    /** Ya sonó (o ya se avisó tarde): se recuerdan las últimas. */
    @Synchronized fun sono(ctx: Context, key: String) {
        prefs(ctx).edit().putString(SONARON, (sonaron(ctx) - key + key).takeLast(200).joinToString("\n")).apply()
    }

    /** 0.35.2: lo que debía sonar con el teléfono apagado se avisa al encenderlo, diciendo de qué hora era. */
    private fun avisaPerdidas(ctx: Context) {
        val ahora = LocalDateTime.now()
        AlarmPlan.perdidas(saved(ctx) + saved(ctx, SNOOZED), sonaron(ctx).toSet(), ahora.minusHours(PERDIDA_HORAS).format(ISO),
            ahora.minusMinutes(GRACIA_MINUTOS).format(ISO)).forEach {
            sono(ctx, it.key)
            Notifier.reminder(ctx, Notifier.REMINDER_PREFIX + it.text, " (era a las ${it.due.substring(11, 16)} y no pudo sonar)")
        }
    }

    /** «En 10 minutos»: otra alarma en el propio teléfono, que suena aunque la PC esté apagada. */
    @Synchronized fun snooze(ctx: Context, text: String) {
        val item = AlarmPlan.Item(0, LocalDateTime.now().plusMinutes(SNOOZE_MINUTES).format(ISO), text)
        if (schedule(ctx, item)) store(ctx, SNOOZED, AlarmPlan.toSet(saved(ctx, SNOOZED), now()) + item)
    }

    private fun pending(ctx: Context, item: AlarmPlan.Item) = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, ReminderReceiver::class.java).setData(Uri.parse("aurora://reminder/${item.id}/${item.due}")).putExtra("text", item.text),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** 0.25: la alarma del aviso «a punto de sonar» ([SoonNotice]); misma clave «id/hora» que la del recordatorio. */
    private fun pendingSoon(ctx: Context, item: AlarmPlan.Item) = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, SoonReceiver::class.java).setData(Uri.parse("aurora://soon/${item.id}/${item.due}"))
            .putExtra(SoonReceiver.KEY, key(item)).putExtra(SoonReceiver.TEXT, item.text).putExtra(SoonReceiver.DUE, item.due),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** La clave que comparten el aviso «a punto de sonar» y el recordatorio (ver [ReminderReceiver]). */
    fun key(item: AlarmPlan.Item) = "${item.id}/${item.due}"

    private fun schedule(ctx: Context, item: AlarmPlan.Item): Boolean = runCatching {
        set(ctx, item.due, pending(ctx, item))
        AlarmPlan.soonAt(item, now())?.let { set(ctx, it, pendingSoon(ctx, item)) }
        true
    }.getOrDefault(false)

    private fun set(ctx: Context, due: String, intent: PendingIntent) {
        val at = LocalDateTime.parse(due).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val am = ctx.getSystemService(AlarmManager::class.java)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
    }

    private fun cancel(ctx: Context, item: AlarmPlan.Item) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.cancel(pending(ctx, item))
        am.cancel(pendingSoon(ctx, item))
        SoonNotice.clear(ctx, key(item))   // si ya se veía la cuenta atrás de uno que se borró o se movió
    }
}

/** Suena un recordatorio: aviso siempre; en voz alta solo si Aurora está en uso. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = Notifier.REMINDER_PREFIX + (intent.getStringExtra("text") ?: return)
        intent.data?.path?.removePrefix("/")?.let {   // «id/hora», la misma clave de PhoneAlarms.key
            SoonNotice.clear(context, it)
            PhoneAlarms.sono(context, it.replace('/', '@'))   // como AlarmPlan.Item.key
        }
        Notifier.reminder(context, text)
        Conversation.add(Conversation.Msg(false, text))
        AvisoEnVoz.di(context, text)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            PhoneAlarms.restore(context)
            AuroraListener.reconecta(context)
        }
    }
}
