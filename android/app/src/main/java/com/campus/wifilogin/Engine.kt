package com.campus.wifilogin

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

enum class State { NO_WIFI, CHECKING, ONLINE, NEEDS_LOGIN, REJECTED, STOPPED, UNTRUSTED, OTHER_PORTAL, NO_INTERNET }

data class Link(val signalDbm: Int, val frequencyMhz: Int, val speedMbps: Int) {
    val slowBand get() = frequencyMhz in 2400..2500
    val weak get() = signalDbm < -70
}

/** Watches the Wi-Fi connection and signs in when the campus login page appears. */
class Engine(private val context: Context, private val store: Store) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "campuswifi:check")
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val checkQueued = AtomicBoolean()
    private val listeners = mutableSetOf<() -> Unit>()

    @Volatile private var network: Network? = null
    @Volatile private var session: Session? = null
    @Volatile private var androidVerdict: Pair<Boolean, Boolean>? = null
    @Volatile private var checkedAt = 0L

    /** When to wake the phone for the next check, or null to just wait for something to happen. */
    @Volatile var nextCheck: Long? = null
        private set
    @Volatile var state = State.NO_WIFI
        private set
    @Volatile var speed: String? = null
        private set

    fun start() {
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        connectivity.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                val isNew = this@Engine.network != network
                this@Engine.network = network
                if (isNew) {
                    androidVerdict = null
                    speed = null
                }
                check()
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                // Android tests the Wi-Fi itself; react when its opinion changes instead of asking all the time.
                val verdict = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) to
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (androidVerdict != null && verdict != androidVerdict) check()
                androidVerdict = verdict
            }

            override fun onLost(network: Network) {
                if (this@Engine.network != network) return
                this@Engine.network = null
                nextCheck = null
                show(State.NO_WIFI)
            }
        })
    }

    fun listen(listener: () -> Unit) { listeners += listener }
    fun unlisten(listener: () -> Unit) { listeners -= listener }

    /** For frequent triggers such as the screen turning on: skips if everything was fine a moment ago. */
    fun checkIfStale() {
        if (state != State.ONLINE || SystemClock.elapsedRealtime() - checkedAt > 60_000) check()
    }

    /** [manual] checks come from a button press: they clear the failure count and always try. */
    fun check(manual: Boolean = false) {
        if (!checkQueued.compareAndSet(false, true) && !manual) return
        if (manual) store.failures = 0
        // Taken before queueing: an alarm only keeps the phone awake until its receiver returns.
        wakeLock.acquire(90_000)
        worker.execute {
            checkQueued.set(false)
            try {
                runCheck(manual)
                checkedAt = SystemClock.elapsedRealtime()
                nextCheck = Schedule.next(state, session, checkedAt)
                changed()
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
            }
        }
    }

    private fun runCheck(manual: Boolean) {
        val network = network ?: return show(State.NO_WIFI)
        if (manual || state == State.NO_WIFI) show(State.CHECKING)
        // Until login, Android's default network is mobile data, so everything is tied to the Wi-Fi network.
        val client = PortalClient(HttpTransport(network::openConnection), PortalTrust::maySendPassword)

        var probe = client.probe()
        var tries = 1
        while (probe == Probe.Unreachable && tries++ < 4 && this.network == network) {
            Thread.sleep(2_000)
            probe = client.probe()
        }
        when (probe) {
            Probe.Online -> {
                store.failures = 0
                refreshSession(network)
                show(State.ONLINE)
            }
            Probe.Unreachable -> show(State.NO_INTERNET)
            Probe.OtherPortal -> show(State.OTHER_PORTAL)
            is Probe.Captive -> signIn(client, network, probe, manual)
        }
    }

    private fun signIn(client: PortalClient, network: Network, portal: Probe.Captive, manual: Boolean) {
        session = null
        val username = store.username
        val password = store.password()
        if (username == null || password == null || !(manual || store.autoLogin)) return show(State.NEEDS_LOGIN)
        if (store.failures >= MAX_FAILURES) return show(State.STOPPED)

        when (val result = client.login(portal, username, password)) {
            is LoginResult.LoggedIn -> {
                store.failures = 0
                session = result.keepaliveUrl?.let { openSession(network, it) }
                log(session?.let { "Signed in for ${it.lengthMs / 60_000} minutes" } ?: "Signed in")
                show(State.ONLINE)
                connectivity.reportNetworkConnectivity(network, true)
            }
            LoginResult.Rejected -> {
                store.failures += 1
                log("Login refused (${store.failures} of $MAX_FAILURES)")
                show(if (store.failures >= MAX_FAILURES) State.STOPPED else State.REJECTED)
            }
            LoginResult.Untrusted -> {
                log("Blocked: login page is not the college's")
                show(State.UNTRUSTED)
            }
            is LoginResult.NetworkError -> {
                log("Login page problem: ${result.message}")
                show(State.NO_INTERNET)
            }
        }
    }

    /** Opens the portal's "keep this window open" page, as a browser would, and reads its timer. */
    private fun openSession(network: Network, url: String): Session? {
        if (!PortalTrust.maySendPassword(URL(url))) return null
        val page = try { HttpTransport(network::openConnection).get(url).body } catch (_: IOException) { return null }
        return Schedule.sessionLength(page)?.let { Session(url, it, SystemClock.elapsedRealtime()) }
    }

    /** Opens that page again shortly before the time is up, which is how a browser stays signed in. */
    private fun refreshSession(network: Network) {
        val current = session ?: return
        if (SystemClock.elapsedRealtime() < current.refreshDue) return
        openSession(network, current.url)?.let { session = current.copy(refreshedAt = it.signedInAt) }
    }

    fun link(): Link? {
        val network = network ?: return null
        val info = connectivity.getNetworkCapabilities(network)?.transportInfo as? WifiInfo
            ?: @Suppress("DEPRECATION") wifi.connectionInfo
            ?: return null
        return Link(info.rssi, info.frequency, info.linkSpeed).takeIf { it.frequencyMhz > 0 }
    }

    fun testSpeed() {
        val network = network ?: return
        speed = "Testing…"
        changed()
        thread {
            speed = try { "%.0f Mbps download".format(measure(network)) } catch (_: IOException) { "Speed test failed" }
            changed()
        }
    }

    private fun measure(network: Network): Double {
        val connection = network.openConnection(URL(SPEED_URL)) as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            val buffer = ByteArray(64 * 1024)
            val started = System.nanoTime()
            var bytes = 0L
            connection.inputStream.use { input ->
                while (System.nanoTime() - started < 6_000_000_000) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    bytes += read
                }
            }
            return bytes * 8_000.0 / (System.nanoTime() - started)
        } finally {
            connection.disconnect()
        }
    }

    private fun show(new: State) {
        state = new
        changed()
    }

    private fun changed() { main.post { listeners.toList().forEach { it() } } }

    private fun log(message: String) {
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM, HH:mm"))
        store.history = (listOf("$time  $message") + store.history).take(20)
    }

    companion object {
        const val MAX_FAILURES = 3
        private const val SPEED_URL = "https://speed.cloudflare.com/__down?bytes=50000000"
    }
}
