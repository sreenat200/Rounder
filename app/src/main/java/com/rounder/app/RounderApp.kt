package com.rounder.app

import android.app.Application
import android.os.Build

class RounderApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // The engine is the slowest part of a cold start, so begin before the first screen exists.
        // Its helper processes come through here as well and must not start another one.
        if (Build.VERSION.SDK_INT >= 28 && getProcessName() == packageName) Engine.get(this).warmUp()
    }
}
