package com.derbal.magicremote.hid

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor
import kotlin.math.max
import kotlin.math.min

/** Connection state of the phone acting as a Bluetooth HID device. */
sealed interface HidStatus {
    data object BluetoothOff : HidStatus
    data object NoPermission : HidStatus
    /** The phone's Bluetooth stack does not expose the HID Device profile (OEM limitation). */
    data object Unsupported : HidStatus
    data object Starting : HidStatus
    data class RegistrationFailed(val reason: String) : HidStatus
    /** Registered as HID device, waiting for a host (TV) to connect. */
    data object Ready : HidStatus
    data class Connecting(val host: HostInfo) : HidStatus
    data class Connected(val host: HostInfo) : HidStatus
}

data class HostInfo(val name: String, val address: String)

/**
 * Owns the BluetoothHidDevice proxy, registers the composite descriptor and sends reports.
 *
 * All reports go through one high-priority HandlerThread so ordering is preserved and the
 * UI thread is never blocked. Mouse motion is coalesced and rate-limited (~125 Hz) so the
 * Bluetooth queue never builds up latency.
 */
@SuppressLint("MissingPermission") // permissions are checked by the UI before start()/connect()
class BluetoothHidController(private val context: Context) {

    private val tag = "SMR-HID"
    private val btManager = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? = btManager?.adapter

    private val _status = MutableStateFlow<HidStatus>(HidStatus.Starting)
    val status: StateFlow<HidStatus> = _status.asStateFlow()

    private val _bondedHosts = MutableStateFlow<List<HostInfo>>(emptyList())
    val bondedHosts: StateFlow<List<HostInfo>> = _bondedHosts.asStateFlow()

    private val txThread = HandlerThread("smr-hid-tx", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
    private val tx = Handler(txThread.looper)
    private val txExecutor = Executor { tx.post(it) }
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var hid: BluetoothHidDevice? = null
    @Volatile private var host: BluetoothDevice? = null
    @Volatile private var registered = false
    private var proxyRequested = false

    // Last report per ID, needed to answer GET_REPORT from the host.
    private val lastReports = HashMap<Int, ByteArray>()

    // ---- mouse motion coalescing (accessed only on tx thread) ----
    private var pendDx = 0f
    private var pendDy = 0f
    private var pendWheel = 0
    private var mouseButtons = 0
    private var flushScheduled = false
    private var lastMouseSendMs = 0L
    private val minMouseIntervalMs = 8L

    // ---- keyboard state ----
    private val pressedKeys = LinkedHashSet<Int>()

    val isConnected: Boolean get() = host != null && _status.value is HidStatus.Connected

    fun isBluetoothEnabled(): Boolean = adapter?.isEnabled == true

    /** Acquire the HID Device profile proxy and register. Safe to call repeatedly. */
    fun start() {
        val a = adapter
        if (a == null) { _status.value = HidStatus.Unsupported; return }
        if (!a.isEnabled) { _status.value = HidStatus.BluetoothOff; return }
        refreshBonded()
        if (hid != null) { if (!registered) register(); return }
        if (proxyRequested) return
        _status.value = HidStatus.Starting
        val ok = try {
            a.getProfileProxy(context, serviceListener, BluetoothProfile.HID_DEVICE)
        } catch (se: SecurityException) {
            _status.value = HidStatus.NoPermission; return
        }
        proxyRequested = ok
        if (!ok) _status.value = HidStatus.Unsupported
    }

    fun markNoPermission() { _status.value = HidStatus.NoPermission }

    fun refreshBonded() {
        val a = adapter ?: return
        _bondedHosts.value = try {
            a.bondedDevices.orEmpty().map { HostInfo(it.name ?: it.address, it.address) }
                .sortedBy { it.name.lowercase() }
        } catch (se: SecurityException) { emptyList() }
    }

    fun connect(address: String) {
        val d = hid ?: return
        val a = adapter ?: return
        val dev = a.getRemoteDevice(address)
        _status.value = HidStatus.Connecting(dev.toHost())
        // Only one host at a time for this HID app.
        host?.let { if (it.address != address) d.disconnect(it) }
        if (!d.connect(dev)) {
            _status.value = if (registered) HidStatus.Ready else HidStatus.RegistrationFailed("connect() refused")
        }
    }

    fun disconnect() {
        val d = hid ?: return
        host?.let { d.disconnect(it) }
    }

    /** Release everything (call when the app is finishing). */
    fun stop() {
        tx.post { releaseAllInternal() }
        val d = hid
        if (d != null) {
            try { host?.let { d.disconnect(it) }; d.unregisterApp() } catch (_: Exception) {}
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, d)
        }
        hid = null; host = null; registered = false; proxyRequested = false
    }

    // ------------------------------------------------------------------ registration

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            hid = proxy as BluetoothHidDevice
            register()
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            hid = null; host = null; registered = false; proxyRequested = false
            _status.value = HidStatus.Starting
        }
    }

    private fun register() {
        val d = hid ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Smart Magic Remote",
            "Air mouse, TV remote and gamepad",
            "Derbal",
            BluetoothHidDevice.SUBCLASS1_COMBO,
            HidDescriptor.DESCRIPTOR
        )
        // Low-latency QoS for the interrupt channel.
        val qos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
            800, 9, 0, 11250, BluetoothHidDeviceAppQosSettings.MAX
        )
        val ok = try {
            d.registerApp(sdp, null, qos, txExecutor, callback)
        } catch (se: SecurityException) {
            _status.value = HidStatus.NoPermission; return
        }
        if (!ok) {
            _status.value = HidStatus.RegistrationFailed(
                "registerApp() رفض — غالباً تطبيق آخر يستخدم وضع HID الآن (أغلقه) أو أن الهاتف لا يدعمه"
            )
        }
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@BluetoothHidController.registered = registered
            Log.i(tag, "appStatus registered=$registered plugged=${pluggedDevice?.address}")
            if (registered) {
                if (host == null) _status.value = HidStatus.Ready
                // Re-attach automatically to the last plugged host (if Android remembers one).
                if (pluggedDevice != null && host == null) {
                    _status.value = HidStatus.Connecting(pluggedDevice.toHost())
                    hid?.connect(pluggedDevice)
                }
            } else {
                host = null
                _status.value = HidStatus.RegistrationFailed("تم إلغاء تسجيل HID من النظام")
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            Log.i(tag, "conn ${device.address} state=$state")
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device
                    _status.value = HidStatus.Connected(device.toHost())
                    main.post { refreshBonded() }
                }
                BluetoothProfile.STATE_CONNECTING -> _status.value = HidStatus.Connecting(device.toHost())
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host == null || host?.address == device.address) {
                        host = null
                        releaseAllInternal(sendToHost = false)
                        _status.value = if (registered) HidStatus.Ready else HidStatus.Starting
                    }
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val d = hid ?: return
            val data = lastReports[id.toInt()] ?: ByteArray(reportSize(id.toInt()))
            if (type == BluetoothHidDevice.REPORT_TYPE_INPUT) {
                d.replyReport(device, type, id, data)
            } else {
                d.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ)
            }
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            // Keyboard LEDs etc. — not used, acknowledge.
            hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
        }
    }

    // ------------------------------------------------------------------ sending

    private fun sendNow(id: Int, data: ByteArray) {
        lastReports[id] = data
        val d = hid ?: return
        val h = host ?: return
        try { d.sendReport(h, id, data) } catch (e: Exception) { Log.w(tag, "sendReport failed", e) }
    }

    /** Relative pointer motion in HID units (≈ pixels before Android pointer speed). Thread-safe. */
    fun moveMouse(dx: Float, dy: Float) {
        tx.post {
            pendDx += dx; pendDy += dy
            scheduleMouseFlush()
        }
    }

    fun scroll(steps: Int) {
        tx.post { pendWheel += steps; scheduleMouseFlush() }
    }

    fun mouseButton(button: Int, down: Boolean) {
        tx.post {
            flushMouseInternal(force = true)
            mouseButtons = if (down) mouseButtons or button else mouseButtons and button.inv()
            sendMouseReport(0, 0, 0)
        }
    }

    fun click(button: Int = MouseButton.LEFT) {
        mouseButton(button, true)
        tx.postDelayed({ mouseButtons = mouseButtons and button.inv(); sendMouseReport(0, 0, 0) }, 30)
    }

    private fun scheduleMouseFlush() {
        if (flushScheduled) return
        val wait = minMouseIntervalMs - (SystemClock.uptimeMillis() - lastMouseSendMs)
        flushScheduled = true
        if (wait <= 0) tx.post { flushScheduled = false; flushMouseInternal(false) }
        else tx.postDelayed({ flushScheduled = false; flushMouseInternal(false) }, wait)
    }

    private fun flushMouseInternal(force: Boolean) {
        // Send integer part, keep sub-pixel remainder for smoothness.
        var ix = pendDx.toInt()
        var iy = pendDy.toInt()
        var w = pendWheel
        if (ix == 0 && iy == 0 && w == 0) return
        pendDx -= ix; pendDy -= iy; pendWheel = 0
        // Split large deltas into several int8 reports.
        while (ix != 0 || iy != 0 || w != 0) {
            val sx = clamp127(ix); val sy = clamp127(iy); val sw = clamp127(w)
            sendMouseReport(sx, sy, sw)
            ix -= sx; iy -= sy; w -= sw
        }
        lastMouseSendMs = SystemClock.uptimeMillis()
        if (!force && (pendDx.toInt() != 0 || pendDy.toInt() != 0)) scheduleMouseFlush()
    }

    private fun sendMouseReport(dx: Int, dy: Int, wheel: Int) {
        sendNow(HidDescriptor.ID_MOUSE, byteArrayOf(mouseButtons.toByte(), dx.toByte(), dy.toByte(), wheel.toByte()))
    }

    fun key(key: KeyboardKey, down: Boolean) {
        tx.post {
            if (down) pressedKeys.add(key.usage) else pressedKeys.remove(key.usage)
            val r = ByteArray(8)
            pressedKeys.take(6).forEachIndexed { i, u -> r[2 + i] = u.toByte() }
            sendNow(HidDescriptor.ID_KEYBOARD, r)
        }
    }

    fun tapKey(key: KeyboardKey) {
        key(key, true)
        tx.postDelayed({ key(key, false) }, 40)
    }

    fun consumer(key: ConsumerKey, down: Boolean) {
        tx.post {
            val u = if (down) key.usage else 0
            sendNow(HidDescriptor.ID_CONSUMER, byteArrayOf((u and 0xFF).toByte(), ((u shr 8) and 0xFF).toByte()))
        }
    }

    fun tapConsumer(key: ConsumerKey) {
        consumer(key, true)
        tx.postDelayed({ consumer(key, false) }, 40)
    }

    /** Gamepad state; used from phase 2. Values: sticks -1..1, triggers 0..1. */
    fun gamepad(buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, brake: Float, gas: Float) {
        val r = byteArrayOf(
            (buttons and 0xFF).toByte(), ((buttons shr 8) and 0xFF).toByte(),
            axis(lx), axis(ly), axis(rx), axis(ry),
            trig(brake), trig(gas)
        )
        tx.post { sendNow(HidDescriptor.ID_GAMEPAD, r) }
    }

    /** Release every pressed key/button (e.g. when leaving a screen). */
    fun releaseAll() { tx.post { releaseAllInternal() } }

    private fun releaseAllInternal(sendToHost: Boolean = true) {
        pendDx = 0f; pendDy = 0f; pendWheel = 0
        val hadKeys = pressedKeys.isNotEmpty(); pressedKeys.clear()
        val hadButtons = mouseButtons != 0; mouseButtons = 0
        if (!sendToHost) return
        if (hadKeys) sendNow(HidDescriptor.ID_KEYBOARD, ByteArray(8))
        if (hadButtons) sendMouseReport(0, 0, 0)
        sendNow(HidDescriptor.ID_CONSUMER, ByteArray(2))
    }

    private fun reportSize(id: Int) = when (id) {
        HidDescriptor.ID_MOUSE -> 4
        HidDescriptor.ID_KEYBOARD -> 8
        HidDescriptor.ID_CONSUMER -> 2
        HidDescriptor.ID_GAMEPAD -> 8
        else -> 1
    }

    private fun clamp127(v: Int) = max(-127, min(127, v))
    private fun axis(v: Float) = (v.coerceIn(-1f, 1f) * 127f).toInt().toByte()
    private fun trig(v: Float) = (v.coerceIn(0f, 1f) * 255f).toInt().toByte()

    private fun BluetoothDevice.toHost() = HostInfo(
        name = try { name ?: address } catch (_: SecurityException) { address },
        address = address
    )
}
