package com.alybassem.call

import android.app.Application
import com.alybassem.call.connect.NearbyConnectionManager
import com.alybassem.call.data.CallDatabase

class CallApplication : Application() {
    val nearby by lazy { NearbyConnectionManager(this) }
    val database by lazy { CallDatabase.get(this) }
}
