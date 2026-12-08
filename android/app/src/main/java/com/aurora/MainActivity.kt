package com.aurora

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import org.json.JSONObject

/** Etapa 1: configurar el hub, dar acceso a notificaciones y hablarle por texto. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HubClient.load(this)

        val url = EditText(this).apply { hint = "http://IP-del-hub:8765"; setText(HubClient.base) }
        val token = EditText(this).apply { hint = "Contraseña del hub (AURORA_TOKEN)"; setText(HubClient.token) }
        val save = Button(this).apply { text = "Guardar" }
        val access = Button(this).apply { text = "Dar acceso a notificaciones" }
        val input = EditText(this).apply { hint = "Escríbele a Aurora" }
        val send = Button(this).apply { text = "Enviar" }
        val output = TextView(this).apply { textSize = 16f }

        save.setOnClickListener {
            HubClient.save(this, url.text.toString().trim(), token.text.toString().trim())
            output.text = "Guardado."
        }
        access.setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        send.setOnClickListener {
            val text = input.text.toString().trim()
            if (text.isEmpty()) return@setOnClickListener
            output.text = "..."
            HubClient.post("/utterance", JSONObject().put("text", text).toString()) { body ->
                val reply = runCatching { JSONObject(body).getString("reply") }.getOrDefault(body)
                runOnUiThread { output.text = reply; input.setText("") }
            }
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            listOf(url, token, save, access, input, send, output).forEach { addView(it) }
        }
        setContentView(ScrollView(this).apply { addView(col) })
    }
}
