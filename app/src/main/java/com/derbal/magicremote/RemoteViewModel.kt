package com.derbal.magicremote

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.derbal.magicremote.data.ControlMode
import com.derbal.magicremote.data.RemoteSettings
import com.derbal.magicremote.hid.ConsumerKey
import com.derbal.magicremote.hid.HidStatus
import com.derbal.magicremote.hid.KeyboardKey
import com.derbal.magicremote.motion.CalibrationResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RemoteViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MagicRemoteApp
    val hid = app.hid
    val engine = app.airMouse
    private val repo = app.settings

    val settings: StateFlow<RemoteSettings> =
        repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, RemoteSettings())

    private val _mode = MutableStateFlow(ControlMode.DPAD)
    val mode: StateFlow<ControlMode> = _mode.asStateFlow()

    private val _frozen = MutableStateFlow(false)
    val frozen: StateFlow<Boolean> = _frozen.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Local preview pointer for the gyro test (no TV needed). */
    private val _testPointer = MutableStateFlow(0f to 0f)
    val testPointer: StateFlow<Pair<Float, Float>> = _testPointer.asStateFlow()

    @Volatile private var remoteVisible = false
    @Volatile private var gyroTestActive = false
    @Volatile private var clickGuardUntil = 0L
    private var autoReconnectAllowed = true

    init {
        engine.onMotion = { dx, dy ->
            if (gyroTestActive) {
                val (x, y) = _testPointer.value
                _testPointer.value = (x + dx * 0.25f).coerceIn(-150f, 150f) to (y + dy * 0.25f).coerceIn(-150f, 150f)
            }
            if (remoteVisible && _mode.value == ControlMode.AIR_MOUSE &&
                System.currentTimeMillis() > clickGuardUntil
            ) hid.moveMouse(dx, dy)
        }
        viewModelScope.launch {
            val s = repo.settings.first()
            _mode.value = s.defaultMode
            engine.setBias(s.biasX, s.biasY, s.biasZ)
            updateSensors()
        }
        viewModelScope.launch { settings.collect { engine.params = it.airMouseParams() } }
        // Remember last TV; reconnect to it automatically when HID becomes ready.
        viewModelScope.launch {
            hid.status.collect { st ->
                when (st) {
                    is HidStatus.Connected -> repo.update { it.copy(lastHost = st.host.address) }
                    is HidStatus.Ready -> {
                        if (autoReconnectAllowed) {
                            autoReconnectAllowed = false
                            repo.settings.first().lastHost?.let { hid.connect(it) }
                        }
                        Unit
                    }
                    else -> {}
                }
            }
        }
    }

    fun startHid() = hid.start()

    // ---------------------------------------------------------------- screen lifecycle

    fun setRemoteVisible(visible: Boolean) {
        remoteVisible = visible
        if (!visible) hid.releaseAll()
        updateSensors()
    }

    fun setGyroTestActive(active: Boolean) {
        gyroTestActive = active
        _testPointer.value = 0f to 0f
        updateSensors()
    }

    private fun updateSensors() {
        val need = gyroTestActive || (remoteVisible && _mode.value == ControlMode.AIR_MOUSE)
        if (need) engine.start() else engine.stop()
    }

    // ---------------------------------------------------------------- center button

    fun centerTap() {
        if (_mode.value == ControlMode.AIR_MOUSE) {
            // Suppress tiny hand motion caused by the tap itself.
            clickGuardUntil = System.currentTimeMillis() + 120
            hid.click()
        } else hid.tapKey(KeyboardKey.ENTER)
    }

    fun centerPressed() {
        if (_mode.value == ControlMode.AIR_MOUSE) clickGuardUntil = System.currentTimeMillis() + 400
    }

    fun toggleMode() {
        setMode(if (_mode.value == ControlMode.DPAD) ControlMode.AIR_MOUSE else ControlMode.DPAD)
    }

    fun setMode(m: ControlMode) {
        if (m == ControlMode.AIR_MOUSE && !engine.hasGyroscope) {
            _message.value = "هذا الهاتف لا يحتوي على جيروسكوب — وضع الماوس الهوائي غير متاح"
            return
        }
        _mode.value = m
        if (m == ControlMode.DPAD) { _frozen.value = false; engine.frozen = false }
        updateSensors()
    }

    fun toggleFreeze() {
        val f = !_frozen.value
        _frozen.value = f
        engine.frozen = f
    }

    // ---------------------------------------------------------------- keys

    fun dpad(key: KeyboardKey, down: Boolean) = hid.key(key, down)
    fun consumer(key: ConsumerKey, down: Boolean) = hid.consumer(key, down)

    fun voice() {
        hid.tapConsumer(if (settings.value.voiceUsesSearch) ConsumerKey.AC_SEARCH else ConsumerKey.VOICE_COMMAND)
    }

    /** Visible "wiggle" of the TV pointer: proves the mouse channel works end-to-end. */
    fun connectionTest() {
        if (!hid.isConnected) { _message.value = "غير متصل بالتلفاز"; return }
        viewModelScope.launch {
            repeat(3) {
                repeat(10) { hid.moveMouse(12f, 0f); delay(10) }
                repeat(10) { hid.moveMouse(-12f, 0f); delay(10) }
            }
            _message.value = "أُرسلت حركة اختبار: يجب أن يظهر المؤشر ويهتز أفقياً على التلفاز"
        }
    }

    // ---------------------------------------------------------------- calibration

    fun calibrate() {
        val wasRunning = gyroTestActive || (remoteVisible && _mode.value == ControlMode.AIR_MOUSE)
        if (!wasRunning) engine.start()
        _message.value = "ضع الهاتف على سطح ثابت… جاري المعايرة"
        engine.calibrate(1500) { result ->
            viewModelScope.launch {
                when (result) {
                    CalibrationResult.OK -> {
                        val b = engine.bias()
                        repo.update { it.copy(biasX = b[0], biasY = b[1], biasZ = b[2]) }
                        _message.value = "تمت المعايرة بنجاح"
                    }
                    CalibrationResult.MOVED -> _message.value = "تحرك الهاتف أثناء المعايرة — أعد المحاولة والهاتف ثابت"
                    CalibrationResult.NO_SENSOR -> _message.value = "لا يوجد جيروسكوب"
                }
                if (!wasRunning) updateSensors()
            }
        }
    }

    fun updateSettings(transform: (RemoteSettings) -> RemoteSettings) {
        viewModelScope.launch { repo.update(transform) }
    }

    fun consumeMessage() { _message.value = null }
    fun showMessage(m: String) { _message.value = m }
}
