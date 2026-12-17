package com.derbal.magicremote

import android.app.Application
import com.derbal.magicremote.data.SettingsRepository
import com.derbal.magicremote.hid.BluetoothHidController
import com.derbal.magicremote.motion.AirMouseEngine

/** Simple service locator: one HID connection and one sensor engine for the whole app. */
class MagicRemoteApp : Application() {
    val hid: BluetoothHidController by lazy { BluetoothHidController(this) }
    val airMouse: AirMouseEngine by lazy { AirMouseEngine(this) }
    val settings: SettingsRepository by lazy { SettingsRepository(this) }
}
