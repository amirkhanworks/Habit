package com.amirfatima.habit

import android.os.Bundle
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

class MainActivity : ComponentActivity() {
    private lateinit var store: AppStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = AppStore(applicationContext)
        setContent {
            HabitTheme {
                var settings by rememberSaveable { mutableStateOf(false) }
                when {
                    store.meKey == null -> Onboarding { store.chooseIdentity(it) }
                    settings -> {
                        BackHandler { settings = false }
                        SettingsScreen(store) { settings = false }
                    }
                    else -> TodayScreen(store) { settings = true }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        store.refreshToday()
        store.syncNow()
    }
}
