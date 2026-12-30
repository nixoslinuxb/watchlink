package com.yhcramo.watchlink

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yhcramo.watchlink.data.CallBridge
import com.yhcramo.watchlink.data.CallMonitorService
import com.yhcramo.watchlink.data.HealthStore
import com.yhcramo.watchlink.data.PhoneRinger
import com.yhcramo.watchlink.data.RouteStore
import com.yhcramo.watchlink.data.WatchNotificationListener
import com.yhcramo.watchlink.data.WatchRepository
import com.yhcramo.watchlink.ui.GlassNavBar
import com.yhcramo.watchlink.ui.GlassNavItem
import com.yhcramo.watchlink.ui.HealthScreen
import com.yhcramo.watchlink.ui.LiquidRoot
import com.yhcramo.watchlink.ui.RouteMapActivity
import com.yhcramo.watchlink.ui.SportsScreen
import com.yhcramo.watchlink.ui.WatchLinkScreen
import com.yhcramo.watchlink.ui.WatchLinkViewModel
import com.yhcramo.watchlink.ui.theme.WatchLinkTheme

class MainActivity : ComponentActivity() {

    private val viewModel: WatchLinkViewModel by viewModels()
    private val notificationAccess = mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.BLUETOOTH_SCAN] == true &&
            grants[Manifest.permission.BLUETOOTH_CONNECT] == true
        viewModel.onPermissionsResult(granted)
        CallBridge.ensureStarted(this)
        CallBridge.registerIfPermitted()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Must run before super.onCreate so the splash icon is installed.
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        // Keeps the call bridge alive so the watch sees incoming calls.
        CallMonitorService.start(this)
        CallBridge.ensureStarted(this)
        RouteStore.attach(this)
        HealthStore.attach(this)
        notificationAccess.value = WatchNotificationListener.isEnabled(this)

        if (WatchRepository.hasBluetoothPermissions(this)) {
            viewModel.onPermissionsResult(true)
            val callPermissions = CALL_PERMISSIONS.filter {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }
            if (callPermissions.isNotEmpty()) {
                permissionLauncher.launch(callPermissions.toTypedArray())
            }
        } else {
            permissionLauncher.launch(REQUIRED_PERMISSIONS)
        }

        setContent {
            WatchLinkTheme {
                val status by viewModel.status.collectAsStateWithLifecycle()
                val log by viewModel.log.collectAsStateWithLifecycle()
                val permissionGranted by viewModel.permissionsGranted.collectAsStateWithLifecycle()
                val notificationLive by androidx.compose.runtime.produceState(
                    initialValue = WatchNotificationListener.connected,
                ) {
                    while (true) {
                        value = WatchNotificationListener.connected
                        kotlinx.coroutines.delay(2000L)
                    }
                }
                val days by HealthStore.days.collectAsStateWithLifecycle()
                val stepGoal by HealthStore.stepGoal.collectAsStateWithLifecycle()
                val routeSessions by RouteStore.sessions.collectAsStateWithLifecycle()
                var tab by rememberSaveable {
                    mutableIntStateOf(intent.getIntExtra(EXTRA_TAB, 0).coerceIn(0, 2))
                }
                LiquidRoot {
                    Box(modifier = Modifier.fillMaxSize()) {
                        when (tab) {
                            0 -> HealthScreen(
                                days = days,
                                stepGoal = stepGoal,
                                connected = status.wearNodeConnected || status.aclConnected,
                                onSetGoal = HealthStore::setStepGoal,
                            )

                            1 -> SportsScreen(
                                sessions = routeSessions,
                                connected = status.wearNodeConnected || status.aclConnected,
                                onOpenMap = { sessionId ->
                                    val intent = Intent(
                                        this@MainActivity,
                                        RouteMapActivity::class.java,
                                    )
                                    if (sessionId != null) {
                                        intent.putExtra(RouteMapActivity.EXTRA_SESSION_ID, sessionId)
                                    }
                                    startActivity(intent)
                                },
                            )

                            else -> WatchLinkScreen(
                                status = status,
                                log = log,
                                permissionsGranted = permissionGranted,
                                onRefresh = viewModel::refresh,
                                onPing = viewModel::ping,
                                onRequestPermissions = {
                                    permissionLauncher.launch(REQUIRED_PERMISSIONS)
                                },
                                onOpenBluetoothSettings = {
                                    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                                },
                                notificationAccess = notificationAccess.value,
                                notificationLive = notificationLive,
                                onOpenNotificationSettings = {
                                    startActivity(
                                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                                    )
                                },
                                onOpenAutostart = { openAutostartSettings() },
                                onRingWatch = viewModel::ringWatch,
                                onRingPhone = { PhoneRinger.start(this@MainActivity) },
                                onChangeWatchFace = viewModel::setWatchFace,
                            )
                        }
                    }

                    GlassNavBar(
                        items = listOf(
                            GlassNavItem(R.drawable.ic_heart, "Health"),
                            GlassNavItem(R.drawable.ic_run, "Workouts"),
                            GlassNavItem(R.drawable.ic_watch, "Device"),
                        ),
                        selected = tab,
                        onSelect = { tab = it },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 22.dp)
                            .padding(bottom = 12.dp),
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        notificationAccess.value = WatchNotificationListener.isEnabled(this)
        WatchNotificationListener.ensureBound(this)
    }

    /** On MIUI the notification listener needs the Autostart permission to bind. */
    private fun openAutostartSettings() {
        val intents = listOf(
            Intent("miui.intent.action.OP_AUTO_START").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(android.net.Uri.parse("package:$packageName"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        for (intent in intents) {
            if (runCatching { startActivity(intent); true }.getOrDefault(false)) return
        }
    }

    private companion object {
        /** Optional launch extra used by tooling/tests to open a specific tab. */
        const val EXTRA_TAB = "tab"

        val CALL_PERMISSIONS = arrayOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.POST_NOTIFICATIONS,
        )

        val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.POST_NOTIFICATIONS,
        )
    }
}
