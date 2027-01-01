package com.aurora

import java.net.URI

/**
 * La contraseña del hub viaja en cada petición. Sin cifrado (http) solo se acepta dentro de una red privada o de
 * Tailscale (que cifra por su cuenta); hacia internet pública exige https. Sin Android para poder probarla.
 */
object HubUrlPolicy {
    /** Completa lo que se suele omitir al escribirla: sin «http://» no conecta y una «/» final rompe las rutas. */
    fun normalize(url: String): String {
        val t = url.trim().trimEnd('/')
        return if (t.isEmpty() || "://" in t) t else "http://$t"
    }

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

    private fun isIpLiteral(h: String) = h.contains(':') || h.split('.').let { p -> p.size == 4 && p.all { it.toIntOrNull() != null } }

    /**
     * Un nombre «privado» (corto, .local, .lan…) lo resuelve el DNS de la red en que estés: en un Wi-Fi ajeno podría
     * apuntar a cualquier lado, también a otro aparato de esa red. 0.35.2: antes de mandar la contraseña sin cifrar, todas
     * sus direcciones deben ser de Tailscale; una de la casa solo vale escrita como IP (192.168…). null si se puede enviar; si no, el motivo. Si no se puede resolver, null: la conexión fallará sola.
     */
    fun resolvedProblem(url: String, resolve: (String) -> List<String>): String? {
        val u = try { URI(url.trim()) } catch (e: Exception) { return null }
        if (u.scheme?.lowercase() != "http") return null
        val host = u.host?.removePrefix("[")?.removeSuffix("]") ?: return null
        if (isIpLiteral(host) || host.lowercase() == "localhost") return null
        val addrs = try { resolve(host) } catch (e: Exception) { return null }
        if (addrs.isEmpty()) return null
        return if (addrs.all { isTailscale(it.substringBefore('%')) }) null else
            "En esta red «$host» no es tu PC de Tailscale. No envío la contraseña sin cifrar: activa Tailscale."
    }

    /** 100.64.0.0/10 y fd7a:115c:a1e0::/48, las direcciones que reparte Tailscale. */
    fun isTailscale(ip: String): Boolean {
        val p = ip.split('.').map { it.toIntOrNull() }
        if (p.size == 4) return p[0] == 100 && p[1] in 64..127
        return ip.lowercase().startsWith("fd7a:115c:a1e0:")
    }
}
