package com.aurora

import java.net.HttpURLConnection
import java.net.URL

object HubClient {
    var base = "http://hub.local:8765"
    var token = ""  // mismo valor que AURORA_TOKEN del hub

    fun post(path: String, json: String) = Thread {
        runCatching {
            (URL(base + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $token")
                outputStream.use { it.write(json.toByteArray()) }
                responseCode
            }.disconnect()
        }
    }.start()
}
