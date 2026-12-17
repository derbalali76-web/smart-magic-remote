package com.derbal.magicremote.ui.connect

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.derbal.magicremote.RemoteViewModel
import com.derbal.magicremote.hid.HidStatus
import com.derbal.magicremote.ui.remote.ConnectionChip
import com.derbal.magicremote.ui.theme.RemoteColors

@Composable
fun ConnectScreen(vm: RemoteViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val status by vm.hid.status.collectAsStateWithLifecycle()
    val hosts by vm.hid.bondedHosts.collectAsStateWithLifecycle()

    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.startHid() }
    val discoverable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.hid.refreshBonded()
    }
    val advertisePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) discoverable.launch(discoverableIntent())
        else vm.showMessage("بدون إذن \"الأجهزة القريبة\" لا يمكن جعل الهاتف قابلاً للاكتشاف")
    }

    LaunchedEffect(Unit) { vm.hid.refreshBonded() }

    Column(Modifier.fillMaxSize().background(RemoteColors.Background).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
            Text("الاتصال بالتلفاز", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        ConnectionChip(status, Modifier.fillMaxWidth()) {}
        Spacer(Modifier.height(12.dp))

        when (status) {
            HidStatus.BluetoothOff -> Button(onClick = {
                enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }) { Text("تشغيل البلوتوث") }
            HidStatus.Unsupported -> InfoCard(
                "هاتفك لا يوفّر ملف Bluetooth HID Device",
                "بعض الشركات المصنعة تعطّل هذه الميزة في نظامها. بدونها لا يستطيع أي تطبيق أن يظهر للتلفاز كفأرة أو يد تحكم حقيقية عبر البلوتوث. الحل البديل (المرحلة الثالثة): تطبيق مستقبل على التلفاز عبر Wi-Fi، لكنه لا يستطيع إظهار مؤشر فأرة للنظام بدون خدمة إمكانية الوصول."
            )
            is HidStatus.RegistrationFailed -> InfoCard(
                "فشل تسجيل الهاتف كجهاز HID",
                (status as HidStatus.RegistrationFailed).reason +
                    "\nأغلق تطبيقات الريموت/الماوس الأخرى ثم أعد المحاولة."
            ) { Button(onClick = { vm.hid.stop(); vm.startHid() }) { Text("إعادة المحاولة") } }
            else -> {}
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("أول مرة فقط — الاقتران من التلفاز", fontWeight = FontWeight.Bold)
                Text("1) اضغط \"اجعل الهاتف قابلاً للاكتشاف\" أدناه.", fontSize = 13.sp)
                Text("2) على التلفاز: الإعدادات ← أجهزة التحكم عن بُعد والملحقات ← إضافة ملحق.", fontSize = 13.sp)
                Text("3) اختر اسم هاتفك من القائمة ووافق على الاقتران في الهاتف والتلفاز.", fontSize = 13.sp)
                Text("4) سيظهر التلفاز في القائمة أدناه متصلاً. في المرات التالية يتصل تلقائياً.", fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                Button(onClick = {
                    if (Build.VERSION.SDK_INT >= 31 && ContextCompat.checkSelfPermission(
                            ctx, Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED
                    ) advertisePerm.launch(Manifest.permission.BLUETOOTH_ADVERTISE)
                    else discoverable.launch(discoverableIntent())
                }) { Text("اجعل الهاتف قابلاً للاكتشاف (120 ثانية)") }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("الأجهزة المقترنة", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.hid.refreshBonded() }) { Icon(Icons.Filled.Refresh, "تحديث") }
        }

        val connectedAddr = (status as? HidStatus.Connected)?.host?.address
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(hosts, key = { it.address }) { h ->
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Tv, null)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(h.name, fontWeight = FontWeight.Medium)
                            Text(h.address, fontSize = 11.sp, color = Color.Gray)
                        }
                        if (h.address == connectedAddr) {
                            OutlinedButton(onClick = { vm.hid.disconnect() }) { Text("فصل") }
                        } else {
                            Button(onClick = { vm.hid.connect(h.address) },
                                enabled = status !is HidStatus.Connecting) { Text("اتصال") }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { vm.connectionTest() }, modifier = Modifier.fillMaxWidth()) {
            Text("اختبار الاتصال (هزّ مؤشر التلفاز)")
        }
    }
}

@Composable
private fun InfoCard(title: String, body: String, action: (@Composable () -> Unit)? = null) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF4E5)), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(body, fontSize = 13.sp)
            action?.invoke()
        }
    }
}

private fun discoverableIntent() = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
