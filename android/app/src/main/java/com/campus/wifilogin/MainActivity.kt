package com.campus.wifilogin

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val onChange = ::render
    private val signalRefresh = object : Runnable {
        override fun run() {
            render()
            main.postDelayed(this, 3_000)
        }
    }
    private var editing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.main)
        val page = findViewById<View>(R.id.page)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            page.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        editing = !app.store.hasLogin

        findViewById<Button>(R.id.save).setOnClickListener { save() }
        findViewById<Button>(R.id.sign_in).setOnClickListener { app.engine.check(manual = true) }
        findViewById<Button>(R.id.change).setOnClickListener { editing = true; render() }
        findViewById<Button>(R.id.forget).setOnClickListener {
            LoginService.stop(this)
            app.store.forgetLogin()
            editing = true
            render()
        }
        findViewById<Button>(R.id.speed_test).setOnClickListener { app.engine.testSpeed() }
        findViewById<Button>(R.id.wifi_settings).setOnClickListener {
            startActivity(Intent(Settings.Panel.ACTION_WIFI))
        }
        findViewById<Button>(R.id.battery).setOnClickListener { askForBackground() }
        findViewById<Switch>(R.id.auto).setOnClickListener {
            app.store.autoLogin = (it as Switch).isChecked
            if (app.store.autoLogin) LoginService.start(this) else LoginService.stop(this)
        }
    }

    override fun onStart() {
        super.onStart()
        if (app.store.autoLogin) LoginService.start(this)
        app.engine.listen(onChange)
        app.engine.check()
        signalRefresh.run()
    }

    override fun onStop() {
        app.engine.unlisten(onChange)
        main.removeCallbacks(signalRefresh)
        super.onStop()
    }

    private fun save() {
        val username = findViewById<EditText>(R.id.username)
        val password = findViewById<EditText>(R.id.password)
        if (username.text.isBlank()) { username.error = getString(R.string.required); return }
        if (password.text.isEmpty()) { password.error = getString(R.string.required); return }
        app.store.saveLogin(username.text.toString().trim(), password.text.toString())
        password.text.clear()
        editing = false
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        if (app.store.autoLogin) LoginService.start(this)
        app.engine.check(manual = true)
        render()
    }

    private fun runsInBackground() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    @SuppressLint("BatteryLife")
    private fun askForBackground() = startActivity(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))

    private fun render() {
        val state = app.engine.state
        val hasLogin = app.store.hasLogin
        text(R.id.status, getString(state.title)).setTextColor(getColor(when (state) {
            State.ONLINE -> R.color.good
            State.REJECTED, State.STOPPED, State.UNTRUSTED -> R.color.bad
            else -> R.color.text
        }))
        text(R.id.status_detail, getString(state.detail))
        show(R.id.sign_in, hasLogin && !editing && state != State.NO_WIFI && state != State.ONLINE)
        findViewById<Button>(R.id.sign_in).isEnabled = state != State.CHECKING

        show(R.id.login_form, editing)
        show(R.id.login_saved, !editing)
        text(R.id.saved_name, getString(R.string.signed_in_as, app.store.username.orEmpty()))
        findViewById<Switch>(R.id.auto).isChecked = app.store.autoLogin
        show(R.id.battery_card, hasLogin && app.store.autoLogin && !runsInBackground())

        val link = app.engine.link()
        show(R.id.link_card, link != null)
        if (link != null) {
            text(R.id.link, getString(R.string.link,
                if (link.slowBand) "2.4 GHz" else if (link.frequencyMhz > 5900) "6 GHz" else "5 GHz",
                link.signalDbm, link.speedMbps))
            text(R.id.link_hint, getString(when {
                link.slowBand -> R.string.hint_slow_band
                link.weak -> R.string.hint_weak
                else -> R.string.hint_good
            }))
            text(R.id.speed_result, app.engine.speed.orEmpty())
            show(R.id.speed_result, app.engine.speed != null)
        }
        val history = app.store.history
        show(R.id.history_card, history.isNotEmpty())
        text(R.id.history, history.joinToString("\n"))
    }

    private fun text(id: Int, value: String) = findViewById<TextView>(id).also { if (it.text.toString() != value) it.text = value }
    private fun show(id: Int, visible: Boolean) { findViewById<View>(id).visibility = if (visible) View.VISIBLE else View.GONE }
}
