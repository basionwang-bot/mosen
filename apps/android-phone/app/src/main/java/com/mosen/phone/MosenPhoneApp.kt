package com.mosen.phone

import android.app.Application

class MosenPhoneApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PhoneTerminalEngine.get(this)
    }
}
