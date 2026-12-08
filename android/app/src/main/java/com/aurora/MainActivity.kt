package com.aurora

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.*
import org.json.JSONObject

/** Etapa 1: hablarle a Aurora por texto, configurar el hub y dar acceso a notificaciones. */
class MainActivity : Activity() {
    private fun field(hint: String, text: String = "") = EditText(this).apply {
        this.hint = hint
        setText(text)
        setSingleLine(true)
        imeOptions = EditorInfo.IME_ACTION_DONE
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HubClient.load(this)

        val output = TextView(this).apply { textSize = 18f; setTextIsSelectable(true); setPadding(0, 24, 0, 24) }
        val input = field("Escríbele a Aurora")
        val send = Button(this).apply { text = "Enviar" }

        val url = field("http://nombre-del-hub:8765", HubClient.base)
        val token = field("Contraseña del hub", HubClient.token)
        val save = Button(this).apply { text = "Guardar y probar conexión" }
        val access = Button(this).apply { text = "Dar acceso a notificaciones" }

        send.setOnClickListener {
            val text = input.text.toString().trim()
            if (text.isEmpty()) return@setOnClickListener
            output.text = "..."
            HubClient.post("/utterance", JSONObject().put("text", text).toString()) { body ->
                val reply = runCatching { JSONObject(body).getString("reply") }.getOrDefault(body)
                runOnUiThread { output.text = reply; input.setText("") }
            }
        }
        save.setOnClickListener {
            HubClient.save(this, url.text.toString().trim(), token.text.toString().trim())
            output.text = "Guardado. Probando..."
            HubClient.get("/docs") { body ->
                val ok = !body.startsWith("Sin conexión") && !body.startsWith("Error")
                runOnUiThread { output.text = if (ok) "Conectado al hub." else body }
            }
        }
        access.setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }

        fun label(t: String) = TextView(this).apply { text = t; textSize = 14f; setPadding(0, 32, 0, 0) }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 900)   // espacio extra abajo: se puede desplazar por encima del teclado
            listOf(
                label("Hablar con Aurora"), input, send, output,
                label("Conexión con el hub"), url, token, save,
                label("Notificaciones"), access,
            ).forEach { addView(it) }
        }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(col) })
    }
}
