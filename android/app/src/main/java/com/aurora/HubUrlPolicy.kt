package com.aurora

import java.net.URI

/**
 * La contraseña del hub viaja en cada petición. Sin cifrado (http) solo se acepta dentro de una red privada o de
 * Tailscale (que cifra por su cuenta); hacia internet pública exige https. Sin Android para poder probarla.
 */
object HubUrlPolicy {
    /** null si la dirección es aceptable; si no, el motivo en palabras para el usuario. */
    fun problem(url: String): String? {
        val u = try { URI(url.trim()) } catch (e: Exception) { return "La dirección no es válida." }
        val host = u.host?.removePrefix("[")?.removeSuffix("]") ?: return "La dirección no es válida."
        return when (u.scheme?.lowercase()) {
            "https" -> null
            "http" -> if (isPrivate(host)) null else
                "Por seguridad, sin cifrado (http) solo se permiten redes privadas o Tailscale. Usa https o el nombre de Tailscale."
            else -> "La dirección debe empezar con http:// o https://"
        }
    }

    fun isPrivate(host: String): Boolean {
        val h = host.lowercase()
        if (h == "localhost" || h == "::1") return true
        if (h.startsWith("fd") && h.contains(':') || h.startsWith("fe80:")) return true     // IPv6 privada / Tailscale
        if (listOf(".ts.net", ".local", ".lan", ".internal", ".home.arpa").any { h.endsWith(it) }) return true
        val ip = h.split('.').map { it.toIntOrNull() }
        if (ip.size == 4 && ip.all { it != null && it in 0..255 }) {
            val (a, b) = ip[0]!! to ip[1]!!
            return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) ||
                (a == 100 && b in 64..127) || (a == 169 && b == 254)
        }
        return !h.contains('.') && !h.contains(':')       // nombre corto de Tailscale (MagicDNS): «desktop-kjg0e0q»
    }
}
