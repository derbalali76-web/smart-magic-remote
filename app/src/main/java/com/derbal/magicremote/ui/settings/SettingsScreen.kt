package com.derbal.magicremote.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.derbal.magicremote.RemoteViewModel
import com.derbal.magicremote.data.ControlMode
import com.derbal.magicremote.ui.theme.RemoteColors
import java.util.Locale

@Composable
fun SettingsScreen(vm: RemoteViewModel, onBack: () -> Unit, onOpenConnect: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var gyroTest by remember { mutableStateOf(false) }

    DisposableEffect(gyroTest) {
        vm.setGyroTestActive(gyroTest)
        onDispose { vm.setGyroTestActive(false) }
    }

    Column(
        Modifier.fillMaxSize().background(RemoteColors.Background).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
            Text("الإعدادات", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        Section("الماوس الهوائي (الجيروسكوب)") {
            LabeledSlider("الحساسية", s.sensitivity, 0.2f..3f) { v -> vm.updateSettings { it.copy(sensitivity = v) } }
            LabeledSlider("تسارع المؤشر (سرعة الحركات السريعة)", s.acceleration, 0f..2f) { v -> vm.updateSettings { it.copy(acceleration = v) } }
            LabeledSlider("المنطقة الميتة (درجة/ثانية)", s.deadZone, 0f..6f) { v -> vm.updateSettings { it.copy(deadZone = v) } }
            LabeledSlider("النعومة (منع الاهتزاز)", s.smoothing, 0f..1f) { v -> vm.updateSettings { it.copy(smoothing = v) } }
            SwitchRow("عكس الاتجاه الأفقي", s.invertX) { v -> vm.updateSettings { it.copy(invertX = v) } }
            SwitchRow("عكس الاتجاه العمودي", s.invertY) { v -> vm.updateSettings { it.copy(invertY = v) } }
        }

        Section("معايرة المستشعرات") {
            Text("ضع الهاتف على طاولة دون لمسه ثم اضغط معايرة (1.5 ثانية). تزيل المعايرة انجراف المؤشر البطيء.", fontSize = 13.sp)
            Button(onClick = { vm.calibrate() }) { Text("معايرة الجيروسكوب") }
        }

        Section("اختبار الجيروسكوب") {
            SwitchRow("تشغيل الاختبار", gyroTest) { gyroTest = it }
            if (gyroTest) GyroTest(vm)
        }

        Section("الوضع الافتراضي عند الفتح") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = s.defaultMode == ControlMode.DPAD,
                    onClick = { vm.updateSettings { it.copy(defaultMode = ControlMode.DPAD) } }, label = { Text("الأسهم") })
                FilterChip(selected = s.defaultMode == ControlMode.AIR_MOUSE,
                    onClick = { vm.updateSettings { it.copy(defaultMode = ControlMode.AIR_MOUSE) } }, label = { Text("الماوس الهوائي") })
            }
        }

        Section("زر المساعد الصوتي") {
            SwitchRow("إرسال \"بحث\" بدل \"أمر صوتي\"", s.voiceUsesSearch) { v -> vm.updateSettings { it.copy(voiceUsesSearch = v) } }
            Text("فعّل هذا الخيار إذا لم يستجب التلفاز لزر المساعد الصوتي.", fontSize = 12.sp, color = Color.Gray)
        }

        Section("الاتصال") {
            OutlinedButton(onClick = onOpenConnect) { Text("إدارة الاتصال واختباره") }
        }

        Text("إعدادات يد التحكم للألعاب تُضاف في المرحلة الثانية.", fontSize = 12.sp, color = Color.Gray)
    }
}

@Composable
private fun GyroTest(vm: RemoteViewModel) {
    val sample by vm.engine.sample.collectAsStateWithLifecycle()
    val p by vm.testPointer.collectAsStateWithLifecycle()
    if (!vm.engine.hasGyroscope) { Text("لا يوجد جيروسكوب في هذا الهاتف", color = RemoteColors.Error); return }
    val smp = sample
    Text(
        if (smp == null) "بانتظار المستشعر…"
        else String.format(Locale.US, "التردد: %d هرتز\nانعراج: %+.1f°/ث   ميل: %+.1f°/ث\nخام: x=%+.3f y=%+.3f z=%+.3f",
            smp.rateHz, smp.yawDps, smp.pitchDps, smp.wx, smp.wy, smp.wz),
        fontSize = 12.sp
    )
    Text("النقطة الزرقاء تحاكي حركة المؤشر محلياً (دون تلفاز):", fontSize = 12.sp)
    Canvas(Modifier.fillMaxWidth().height(200.dp).background(Color.White)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        drawLine(Color(0xFFDDDDDD), Offset(0f, c.y), Offset(size.width, c.y))
        drawLine(Color(0xFFDDDDDD), Offset(c.x, 0f), Offset(c.x, size.height))
        drawCircle(RemoteColors.Accent, radius = 12f, center = Offset(c.x + p.first / 150f * c.x, c.y + p.second / 150f * c.y))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    var local by remember(value) { mutableStateOf(value) }
    Column {
        Row {
            Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(String.format(Locale.US, "%.2f", local), fontSize = 13.sp, color = Color.Gray)
        }
        Slider(value = local, onValueChange = { local = it }, onValueChangeFinished = { onChange(local) }, valueRange = range)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
