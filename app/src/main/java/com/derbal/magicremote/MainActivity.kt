package com.derbal.magicremote

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.derbal.magicremote.ui.connect.ConnectScreen
import com.derbal.magicremote.ui.remote.RemoteScreen
import com.derbal.magicremote.ui.settings.SettingsScreen
import com.derbal.magicremote.ui.theme.MagicRemoteTheme

class MainActivity : ComponentActivity() {
    private val vm: RemoteViewModel by viewModels()

    private val btPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startHid() else vm.hid.markNoPermission()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The phone is used as a remote: don't let the screen sleep while the app is open.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ensureBluetoothPermissionThenStart()
        setContent { MagicRemoteTheme { Box(Modifier.fillMaxSize().safeDrawingPadding()) { AppNav(vm) } } }
    }

    override fun onResume() {
        super.onResume()
        if (hasConnectPermission()) vm.startHid()
    }

    private fun hasConnectPermission() = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun ensureBluetoothPermissionThenStart() {
        if (hasConnectPermission()) vm.startHid()
        else btPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
    }

    override fun onDestroy() {
        // Release the HID registration only when the user really leaves the app.
        if (isFinishing) (application as MagicRemoteApp).hid.stop()
        super.onDestroy()
    }
}

@Composable
private fun AppNav(vm: RemoteViewModel) {
    val nav = rememberNavController()
    val ctx = LocalContext.current
    val msg by vm.message.collectAsStateWithLifecycle()
    LaunchedEffect(msg) {
        msg?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); vm.consumeMessage() }
    }
    NavHost(navController = nav, startDestination = "remote") {
        composable("remote") {
            RemoteScreen(vm, onOpenConnect = { nav.navigate("connect") }, onOpenSettings = { nav.navigate("settings") })
        }
        composable("connect") { ConnectScreen(vm, onBack = { nav.popBackStack() }) }
        composable("settings") {
            SettingsScreen(vm, onBack = { nav.popBackStack() }, onOpenConnect = { nav.navigate("connect") })
        }
    }
}
