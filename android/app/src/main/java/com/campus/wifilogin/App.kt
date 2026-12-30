package com.campus.wifilogin

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class App : Application() {
    lateinit var store: Store
        private set
    lateinit var engine: Engine
        private set

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        engine = Engine(this, store)
        engine.start()
    }
}

val Context.app get() = applicationContext as App

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (context.app.store.autoLogin) LoginService.start(context)
    }
}
