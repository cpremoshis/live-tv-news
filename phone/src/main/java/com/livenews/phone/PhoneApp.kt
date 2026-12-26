package com.livenews.phone

import android.app.Application

class PhoneApp : Application() {
    /** Created on first use, so it starts on the main thread from the activity or service. */
    val session: LiveSession by lazy { LiveSession(this) }
}

val android.content.Context.liveSession: LiveSession
    get() = (applicationContext as PhoneApp).session
