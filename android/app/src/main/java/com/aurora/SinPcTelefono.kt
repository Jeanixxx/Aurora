package com.aurora

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 0.35: las manos de [SinPc] en el teléfono. Una sola para el chat, el coche y los botones: la pregunta «¿Llamo a…?» es la misma. No usar en el hilo principal. */
object SinPcTelefono {
    private var una: SinPc? = null
    @Synchronized private fun de(ctx: Context) = una ?: SinPc(Real(ctx.applicationContext)).also { una = it }

    /** Antes de mandar algo al hub: null si le toca a él. */
    fun antes(ctx: Context, texto: String): SinPc.Respuesta? = de(ctx).antes(texto, HubClient.viva.caida)

    /** El hub contestó [r]: si el pedido no alcanzó a llegarle, lo que se pueda hacer aquí. */
    fun despues(ctx: Context, texto: String, r: Resp): SinPc.Respuesta? = if (r.code == 0 && r.noLlego) de(ctx).responde(texto) else null

    /** Como si lo hubiera contestado el hub. */
    fun json(r: SinPc.Respuesta): JSONObject = JSONObject().put("reply", r.texto).put("awaiting", r.pregunta).put("confirm", r.pregunta)

    private class Real(private val ctx: Context) : SinPc.Manos {
        override fun musica(accion: String): Pair<Boolean, String> {
            val listo = CountDownLatch(1)
            var r: Pair<Boolean, String> = false to "el reproductor no contestó"
            MusicaTelefono.boton(ctx, accion) { r = it; listo.countDown() }
            listo.await(20, TimeUnit.SECONDS)
            return r
        }

        override fun volumen(subir: Boolean): Boolean? = runCatching {
            val am = ctx.getSystemService(AudioManager::class.java)
            val antes = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            repeat(2) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (subir) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI) }
            val ahora = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (ahora != antes) true else if (ahora == (if (subir) am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) else 0)) false else null
        }.getOrNull()

        override fun linterna(prende: Boolean): Boolean = runCatching {
            val cm = ctx.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            cm.setTorchMode(id, prende)   // no necesita el permiso de la cámara
        }.isSuccess

        override fun contacto(quien: String) = PhoneActions.contacto(ctx, quien)
        override fun llama(quien: String) = PhoneActions.call(ctx, quien)

        /** El mismo camino que agregar en la Agenda sin conexión: se ve al instante y va en la fila de /sync. */
        override fun anota(texto: String, tarea: Boolean): Boolean {
            val listo = CountDownLatch(1)
            var bien = false
            Handler(Looper.getMainLooper()).post {
                bien = runCatching {
                    AgendaStore.load(ctx)
                    AgendaStore.act(Change("add", if (tarea) Change.TASK else Change.NOTE, AgendaStore.newTmpId(), mapOf("text" to texto)))
                }.isSuccess
                listo.countDown()
            }
            listo.await(5, TimeUnit.SECONDS)
            return bien
        }
    }
}
