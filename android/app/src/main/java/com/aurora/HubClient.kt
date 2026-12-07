package com.aurora

import java.net.HttpURLConnection
import java.net.URL

object HubClient {
    var base = "http://hub.local:8765"

    fun post(path: String, json: String) = Thread {
        runCatching {
            (URL(base + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(json.toByteArray()) }
                responseCode
            }.disconnect()
        }
    }.start()
}
