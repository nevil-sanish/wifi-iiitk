package com.campus.wifilogin

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

/** Keeps the app alive so it can sign in again when a session ends, even with the screen off. */
class LoginService : Service() {
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val alarms by lazy { getSystemService(AlarmManager::class.java) }
    private val tick by lazy {
        PendingIntent.getBroadcast(this, 0, Intent(ACTION_TICK).setPackage(packageName), PendingIntent.FLAG_IMMUTABLE)
    }
    private var shown: State? = null
    private val onChange = ::refresh
    private var scheduled: Long? = null
    private val main = Handler(Looper.getMainLooper())
    // Costs no wake-ups: this clock stands still while the phone sleeps.
    private val whileInUse = object : Runnable {
        override fun run() {
            if (getSystemService(PowerManager::class.java).isInteractive) app.engine.checkIfStale()
            main.postDelayed(this, IN_USE_CHECK)
        }
    }

    private val wakeups = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ACTION_TICK) app.engine.check() else app.engine.checkIfStale()
        }
    }

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(STATUS, getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW))
        notifications.createNotificationChannel(
            NotificationChannel(PROBLEMS, getString(R.string.channel_problems), NotificationManager.IMPORTANCE_HIGH))
        startForeground(STATUS_ID, statusNotification())
        val filter = IntentFilter(ACTION_TICK).apply { addAction(Intent.ACTION_SCREEN_ON) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(wakeups, filter, RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(wakeups, filter)
        app.engine.listen(onChange)
        app.engine.check()
        main.postDelayed(whileInUse, IN_USE_CHECK)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        alarms.cancel(tick)
        main.removeCallbacks(whileInUse)
        unregisterReceiver(wakeups)
        app.engine.unlisten(onChange)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    private fun schedule() {
        val next = app.engine.nextCheck
        if (next == scheduled) return
        scheduled = next
        val clock = AlarmManager.ELAPSED_REALTIME_WAKEUP
        when {
            next == null -> alarms.cancel(tick)
            // Allowed without a permission once "Allow background use" is on.
            Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(clock, next, tick)
            else -> alarms.setAndAllowWhileIdle(clock, next, tick)
        }
    }

    private fun refresh() {
        schedule()
        val state = app.engine.state
        if (state == shown) return
        shown = state
        notifications.notify(STATUS_ID, statusNotification())
        if (state == State.STOPPED || state == State.UNTRUSTED) {
            notifications.notify(PROBLEM_ID, notification(PROBLEMS, state).setAutoCancel(true).build())
        } else if (state == State.ONLINE) {
            notifications.cancel(PROBLEM_ID)
        }
    }

    private fun statusNotification() = notification(STATUS, app.engine.state).setOngoing(true).build()

    private fun notification(channel: String, state: State) = Notification.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_wifi)
        .setContentTitle(getString(state.title))
        .setContentText(getString(state.detail))
        .setStyle(Notification.BigTextStyle().bigText(getString(state.detail)))
        .setContentIntent(PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))

    companion object {
        private const val ACTION_TICK = "com.campus.wifilogin.TICK"
        private const val IN_USE_CHECK = 5 * 60_000L
        private const val STATUS = "status"
        private const val PROBLEMS = "problems"
        private const val STATUS_ID = 1
        private const val PROBLEM_ID = 2

        fun start(context: Context) { context.startForegroundService(Intent(context, LoginService::class.java)) }
        fun stop(context: Context) { context.stopService(Intent(context, LoginService::class.java)) }
    }
}
