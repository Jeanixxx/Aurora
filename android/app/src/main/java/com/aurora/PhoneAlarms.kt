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
    private const val SNOOZE_MINUTES = 10L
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
        AlarmPlan.toSet(saved(ctx) + saved(ctx, SNOOZED), now()).forEach { schedule(ctx, it) }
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

    private fun schedule(ctx: Context, item: AlarmPlan.Item): Boolean = runCatching {
        val at = LocalDateTime.parse(item.due).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val am = ctx.getSystemService(AlarmManager::class.java)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(ctx, item))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(ctx, item))
        true
    }.getOrDefault(false)

    private fun cancel(ctx: Context, item: AlarmPlan.Item) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, item))
    }
}

/** Suena un recordatorio: aviso siempre; en voz alta solo si Aurora está en uso. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = Notifier.REMINDER_PREFIX + (intent.getStringExtra("text") ?: return)
        Notifier.reminder(context, text)
        Conversation.add(Conversation.Msg(false, text))
        if (CarVoiceService.running || MainActivity.visible) {
            AuroraVoice.init(context.applicationContext)
            AuroraVoice.say(text)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) PhoneAlarms.restore(context)
    }
}
