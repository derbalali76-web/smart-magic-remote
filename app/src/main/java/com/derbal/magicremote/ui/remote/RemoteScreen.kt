package com.derbal.magicremote.ui.remote

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.derbal.magicremote.RemoteViewModel
import com.derbal.magicremote.data.ControlMode
import com.derbal.magicremote.hid.ConsumerKey
import com.derbal.magicremote.hid.HidStatus
import com.derbal.magicremote.hid.KeyboardKey
import com.derbal.magicremote.ui.theme.RemoteColors

@Composable
fun RemoteScreen(vm: RemoteViewModel, onOpenConnect: () -> Unit, onOpenSettings: () -> Unit) {
    val status by vm.hid.status.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val frozen by vm.frozen.collectAsStateWithLifecycle()

    DisposableEffect(Unit) {
        vm.setRemoteVisible(true)
        onDispose { vm.setRemoteVisible(false) }
    }

    Column(
        Modifier.fillMaxSize().background(RemoteColors.Background).padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // ---- top bar: connection chip + settings
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ConnectionChip(status, Modifier.weight(1f), onOpenConnect)
            IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, "الإعدادات", tint = RemoteColors.Icon) }
        }

        Spacer(Modifier.height(18.dp))

        // ---- Back / Home / Voice
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            RoundKey(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") { down -> vm.consumer(ConsumerKey.AC_BACK, down) }
            RoundKey(Icons.Filled.Home, "الرئيسية") { down -> vm.consumer(ConsumerKey.AC_HOME, down) }
            RoundKey(Icons.Filled.Mic, "مساعد صوتي") { down -> if (down) vm.voice() }
        }

        Spacer(Modifier.weight(1f))

        DirectionPad(vm, mode, frozen)

        Spacer(Modifier.height(10.dp))
        Text(
            if (mode == ControlMode.AIR_MOUSE) "وضع الماوس الهوائي — حرّك الهاتف، اضغط الدائرة للنقر"
            else "وضع الأسهم — اضغط مطولاً على الدائرة للماوس الهوائي",
            fontSize = 13.sp, color = Color(0xFF666666)
        )

        if (mode == ControlMode.AIR_MOUSE) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(if (frozen) Icons.Filled.Lock else Icons.Filled.LockOpen,
                    if (frozen) "المؤشر مثبّت" else "تثبيت المؤشر", active = frozen) { vm.toggleFreeze() }
                Pill(Icons.Filled.CenterFocusStrong, "معايرة") { vm.calibrate() }
                Pill(Icons.Filled.Gamepad, "رجوع للأسهم") { vm.setMode(ControlMode.DPAD) }
            }
        }

        Spacer(Modifier.weight(1f))

        // ---- volume rocker
        Row(
            Modifier.clip(RoundedCornerShape(32.dp)).background(Color.White).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HoldIcon(Icons.AutoMirrored.Filled.VolumeDown, "خفض الصوت") { d -> vm.consumer(ConsumerKey.VOLUME_DOWN, d) }
            Spacer(Modifier.width(12.dp))
            HoldIcon(Icons.AutoMirrored.Filled.VolumeOff, "كتم") { d -> vm.consumer(ConsumerKey.MUTE, d) }
            Spacer(Modifier.width(12.dp))
            HoldIcon(Icons.AutoMirrored.Filled.VolumeUp, "رفع الصوت") { d -> vm.consumer(ConsumerKey.VOLUME_UP, d) }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DirectionPad(vm: RemoteViewModel, mode: ControlMode, frozen: Boolean) {
    val haptic = LocalHapticFeedback.current
    val ring by animateColorAsState(if (mode == ControlMode.AIR_MOUSE) RemoteColors.PadRingActive else RemoteColors.PadRing, label = "ring")
    val center by animateColorAsState(if (mode == ControlMode.AIR_MOUSE) RemoteColors.CenterMouse else RemoteColors.Center, label = "center")

    // Arrows must not be mirrored by the Arabic RTL layout.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.size(290.dp).clip(CircleShape).background(ring), contentAlignment = Alignment.Center) {
            Arrow(Icons.Filled.KeyboardArrowUp, "أعلى", Modifier.align(Alignment.TopCenter)) { d -> vm.dpad(KeyboardKey.UP, d) }
            Arrow(Icons.Filled.KeyboardArrowDown, "أسفل", Modifier.align(Alignment.BottomCenter)) { d -> vm.dpad(KeyboardKey.DOWN, d) }
            Arrow(Icons.Filled.KeyboardArrowLeft, "يسار", Modifier.align(Alignment.CenterStart)) { d -> vm.dpad(KeyboardKey.LEFT, d) }
            Arrow(Icons.Filled.KeyboardArrowRight, "يمين", Modifier.align(Alignment.CenterEnd)) { d -> vm.dpad(KeyboardKey.RIGHT, d) }

            Box(
                Modifier.size(118.dp).clip(CircleShape).background(center)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = { vm.centerPressed(); tryAwaitRelease() },
                            onTap = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); vm.centerTap() },
                            onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.toggleMode() }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (mode == ControlMode.AIR_MOUSE) {
                    Icon(if (frozen) Icons.Filled.Lock else Icons.Filled.Mouse, null, tint = Color.White, modifier = Modifier.size(34.dp))
                } else {
                    Text("OK", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            }
        }
    }
}

/** Sends press on finger-down and release on finger-up (so the TV can auto-repeat). */
private fun Modifier.holdGesture(onChange: (Boolean) -> Unit): Modifier = pointerInput(Unit) {
    detectTapGestures(onPress = {
        onChange(true)
        try { tryAwaitRelease() } finally { onChange(false) }
    })
}

@Composable
private fun Arrow(icon: ImageVector, desc: String, modifier: Modifier, onChange: (Boolean) -> Unit) {
    Box(
        modifier.padding(4.dp).size(76.dp).clip(CircleShape).holdGesture(onChange),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = RemoteColors.Icon, modifier = Modifier.size(44.dp)) }
}

@Composable
private fun RoundKey(icon: ImageVector, desc: String, onChange: (Boolean) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(62.dp).clip(CircleShape).background(RemoteColors.ButtonBg).holdGesture(onChange),
            contentAlignment = Alignment.Center
        ) { Icon(icon, desc, tint = RemoteColors.Icon, modifier = Modifier.size(28.dp)) }
        Spacer(Modifier.height(4.dp))
        Text(desc, fontSize = 11.sp, color = Color(0xFF777777))
    }
}

@Composable
private fun HoldIcon(icon: ImageVector, desc: String, onChange: (Boolean) -> Unit) {
    Box(
        Modifier.size(64.dp).clip(CircleShape).background(RemoteColors.Background).holdGesture(onChange),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = RemoteColors.Icon, modifier = Modifier.size(28.dp)) }
}

@Composable
private fun Pill(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(20.dp))
            .background(if (active) RemoteColors.Accent else Color.White)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val c = if (active) Color.White else RemoteColors.Icon
        Icon(icon, null, tint = c, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = c, fontSize = 12.sp)
    }
}

@Composable
fun ConnectionChip(status: HidStatus, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val (text, color) = when (status) {
        is HidStatus.Connected -> "متصل: ${status.host.name}" to RemoteColors.Ok
        is HidStatus.Connecting -> "جاري الاتصال بـ ${status.host.name}…" to RemoteColors.Warn
        HidStatus.Ready -> "جاهز — اضغط للاتصال بالتلفاز" to RemoteColors.Warn
        HidStatus.Starting -> "جاري تهيئة البلوتوث…" to RemoteColors.Warn
        HidStatus.BluetoothOff -> "البلوتوث مطفأ" to RemoteColors.Error
        HidStatus.NoPermission -> "يلزم إذن البلوتوث" to RemoteColors.Error
        HidStatus.Unsupported -> "الهاتف لا يدعم وضع HID" to RemoteColors.Error
        is HidStatus.RegistrationFailed -> "فشل تسجيل HID" to RemoteColors.Error
    }
    Surface(modifier = modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick), color = Color.White) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(8.dp))
            Text(text, fontSize = 13.sp, maxLines = 1)
        }
    }
}
