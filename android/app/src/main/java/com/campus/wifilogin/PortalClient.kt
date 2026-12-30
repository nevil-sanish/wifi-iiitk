package com.campus.wifilogin

import java.io.IOException
import java.net.URL
import javax.net.ssl.SSLException

class Response(val code: Int, val location: String?, val body: String) {
    val text get() = "${location.orEmpty()}\n$body"
}

interface Transport {
    @Throws(IOException::class) fun get(url: String): Response
    @Throws(IOException::class) fun post(url: String, fields: Map<String, String>): Response
}

sealed interface Probe {
    data object Online : Probe
    data class Captive(val portalUrl: String, val probeUrl: String) : Probe
    data object OtherPortal : Probe
    data object Unreachable : Probe
}

sealed interface LoginResult {
    data class LoggedIn(val keepaliveUrl: String?) : LoginResult
    data object Rejected : LoginResult
    data object Untrusted : LoginResult
    data class NetworkError(val message: String) : LoginResult
}

/** Speaks the FortiGate captive-portal login used on the campus Wi-Fi. */
class PortalClient(
    private val http: Transport,
    private val maySendPassword: (URL) -> Boolean,
    private val probes: List<String> = PROBES,
) {
    fun probe(): Probe {
        var answered = false
        for (url in probes) {
            val response = try { http.get(url) } catch (_: IOException) { continue }
            answered = true
            PORTAL.find(response.text)?.let { return Probe.Captive(it.value, url) }
            if (response.code == 204 || response.body.contains("neverssl", ignoreCase = true)) return Probe.Online
        }
        return if (answered) Probe.OtherPortal else Probe.Unreachable
    }

    fun login(portal: Probe.Captive, username: String, password: String): LoginResult {
        val (formUrl, form) = try {
            openForm(portal.portalUrl)
        } catch (_: SSLException) {
            return LoginResult.Untrusted
        } catch (e: IOException) {
            return LoginResult.NetworkError(e.message ?: "The login page did not answer")
        } ?: return LoginResult.NetworkError("The login page looks different than expected")

        if (!maySendPassword(formUrl)) return LoginResult.Untrusted

        val magic = MAGIC.find(form)?.groupValues?.get(1) ?: formUrl.query
        val reply = try {
            http.post(
                URL(formUrl, "/").toString(),
                linkedMapOf(
                    "4Tredir" to portal.probeUrl,
                    "magic" to magic,
                    "username" to username,
                    "password" to password,
                ),
            )
        } catch (_: SSLException) {
            return LoginResult.Untrusted
        } catch (e: IOException) {
            // The portal may cut the connection while it opens the firewall.
            return if (probe() == Probe.Online) LoginResult.LoggedIn(null)
            else LoginResult.NetworkError(e.message ?: "The login page did not answer")
        }

        val keepalive = KEEPALIVE.find(reply.text)?.value
        return when {
            keepalive != null -> LoginResult.LoggedIn(keepalive)
            probe() == Probe.Online -> LoginResult.LoggedIn(null)
            else -> LoginResult.Rejected
        }
    }

    /** The portal sends http:// links that only bounce to the https:// form, so follow a few hops. */
    private fun openForm(start: String): Pair<URL, String>? {
        var url = start
        repeat(MAX_HOPS) {
            val response = http.get(url)
            if (MAGIC.containsMatchIn(response.body)) return URL(url) to response.body
            url = PORTAL.find(response.text)?.value ?: return null
        }
        return null
    }

    companion object {
        val PROBES = listOf("http://connectivitycheck.gstatic.com/generate_204", "http://neverssl.com/")
        private const val MAX_HOPS = 4
        private val PORTAL = Regex("""https?://[^"'\s<>]+/fgtauth\?[0-9a-fA-F]+""")
        private val KEEPALIVE = Regex("""https?://[^"'\s<>]+/keepalive\?[0-9a-fA-F]+""")
        private val MAGIC = Regex("""name="magic"\s+value="([0-9a-fA-F]+)"""")
    }
}
