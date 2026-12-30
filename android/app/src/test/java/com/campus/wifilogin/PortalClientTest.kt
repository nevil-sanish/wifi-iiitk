package com.campus.wifilogin

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URL
import java.net.URLDecoder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Runs the real HTTP code against a small fake FortiGate. */
class PortalClientTest {
    private lateinit var server: HttpServer
    private lateinit var base: String
    private var online = false
    private var redirectByHeader = false
    private var sendKeepalive = true
    private var dropPostReply = false
    private var posted: Map<String, String>? = null
    private val magic = "0a1b2c3d4e5f6071"

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        base = "http://127.0.0.1:${server.address.port}"
        server.createContext("/generate_204") { exchange ->
            when {
                online -> exchange.reply(204, "")
                redirectByHeader -> {
                    exchange.responseHeaders.add("Location", "$base/hop/fgtauth?$magic")
                    exchange.reply(303, "")
                }
                else -> exchange.reply(200, script("$base/hop/fgtauth?$magic"))
            }
        }
        server.createContext("/hop/fgtauth") { it.reply(200, script("$base/fgtauth?$magic")) }
        server.createContext("/fgtauth") {
            it.reply(200, """<form action="/" method="post"><input type="hidden" name="magic" value="$magic"></form>""")
        }
        server.createContext("/") { exchange ->
            val fields = exchange.requestBody.readBytes().decodeToString().split("&").filter { "=" in it }
                .associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8") }
            posted = fields
            val accepted = fields["password"] == PASSWORD && fields["magic"] == magic
            if (accepted) online = true
            when {
                dropPostReply -> exchange.close()
                accepted && sendKeepalive -> exchange.reply(200, script("$base/keepalive?0f0e0d0c"))
                accepted -> exchange.reply(200, "ok")
                else -> exchange.reply(200, "Firewall authentication failed. Please try again.")
            }
        }
        server.start()
    }

    @After fun stop() = server.stop(0)

    private fun client(trusted: Boolean = true) =
        PortalClient(HttpTransport(URL::openConnection), { trusted }, listOf("$base/generate_204"))

    private fun login(password: String = PASSWORD, client: PortalClient = client()) =
        client.login(client.probe() as Probe.Captive, "student", password)

    @Test fun `already online`() {
        online = true
        assertEquals(Probe.Online, client().probe())
    }

    @Test fun `finds portal in page body`() =
        assertEquals("$base/hop/fgtauth?$magic", (client().probe() as Probe.Captive).portalUrl)

    @Test fun `finds portal in redirect header`() {
        redirectByHeader = true
        assertEquals("$base/hop/fgtauth?$magic", (client().probe() as Probe.Captive).portalUrl)
    }

    @Test fun `logs in and escapes special characters`() {
        assertEquals(LoginResult.LoggedIn("$base/keepalive?0f0e0d0c"), login())
        assertEquals(PASSWORD, posted?.get("password"))
        assertEquals("$base/generate_204", posted?.get("4Tredir"))
        assertEquals(Probe.Online, client().probe())
    }

    @Test fun `login without keepalive page still counts when internet opens`() {
        sendKeepalive = false
        assertEquals(LoginResult.LoggedIn(null), login())
    }

    @Test fun `login survives a dropped reply`() {
        dropPostReply = true
        assertEquals(LoginResult.LoggedIn(null), login())
    }

    @Test fun `wrong password is rejected`() = assertEquals(LoginResult.Rejected, login("nope"))

    @Test fun `password is never sent to an untrusted page`() {
        assertEquals(LoginResult.Untrusted, login(client = client(trusted = false)))
        assertEquals(null, posted)
    }

    @Test fun `no answer means unreachable`() {
        val client = client()
        server.stop(0)
        assertEquals(Probe.Unreachable, client.probe())
    }

    @Test fun `only college names and https are trusted`() {
        assertTrue(PortalTrust.isCollegeName("*.iiitkottayam.ac.in"))
        assertTrue(PortalTrust.isCollegeName("iiitkottayam.ac.in"))
        assertFalse(PortalTrust.isCollegeName("eviliiitkottayam.ac.in"))
        assertFalse(PortalTrust.isCollegeName("iiitkottayam.ac.in.evil.com"))
        assertFalse(PortalTrust.maySendPassword(URL("http://10.0.0.1:1000/fgtauth?1")))
    }

    private fun script(url: String) = """<html><script>window.location="$url";</script></html>"""

    private fun HttpExchange.reply(code: Int, body: String) {
        val bytes = body.toByteArray()
        sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) responseBody.write(bytes)
        close()
    }

    private companion object { const val PASSWORD = "p&ss=w%rd +é" }
}
