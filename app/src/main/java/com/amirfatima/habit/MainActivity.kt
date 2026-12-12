package com.amirfatima.habit

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.amirfatima.habit.ui.HabitTheme
import com.amirfatima.habit.ui.Onboarding
import com.amirfatima.habit.ui.SettingsScreen
import com.amirfatima.habit.ui.TodayScreen
import com.amirfatima.habit.ui.ProgressScreen
import com.amirfatima.habit.ui.TabBar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private lateinit var store: AppStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = AppStore.get(applicationContext)
        setContent {
            HabitTheme {
                var settings by rememberSaveable { mutableStateOf(false) }
                when {
                    store.meKey == null -> Onboarding { store.chooseIdentity(it) }
                    settings -> {
                        BackHandler { settings = false }
                        SettingsScreen(store) { settings = false }
                    }
                    else -> {
                        // Nudges and cheers arrive as notifications, so ask once when sharing is on.
                        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                        LaunchedEffect(store.syncEnabled) {
                            val prefs = getSharedPreferences(AppStore.PREFS, MODE_PRIVATE)
                            if (store.syncEnabled && Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("asked_notif", false) &&
                                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                prefs.edit().putBoolean("asked_notif", true).apply()
                                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        var screen by rememberSaveable { mutableStateOf(0) } // 0 = Today, 1 = Progress
                        var person by rememberSaveable { mutableStateOf(0) } // 0 = me, 1 = partner
                        var date by rememberSaveable { mutableStateOf(store.today.toString()) }
                        if (screen == 1) BackHandler { screen = 0 }
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                if (screen == 0) {
                                    TodayScreen(
                                        store, person, { person = it }, LocalDate.parse(date), { date = it.toString() },
                                        onSettings = { settings = true },
                                    )
                                } else {
                                    ProgressScreen(store, person, { person = it }) { d -> date = d.toString(); screen = 0 }
                                }
                            }
                            TabBar(screen) { screen = it }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        store.refreshToday()
        store.syncNow()
        // Some phones (Xiaomi, Oppo, Vivo...) drop alarms when the app is swiped away or after a restart
        // without auto-start. Re-arming on every open keeps the daily reminder alive.
        runCatching { Reminder.schedule(applicationContext) }
    }
}
