package dev.byteghst.tally

import android.app.Application

class TallyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
    }
}
