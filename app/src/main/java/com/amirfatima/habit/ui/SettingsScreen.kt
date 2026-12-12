package com.amirfatima.habit.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amirfatima.habit.AppStore
import com.amirfatima.habit.BuildConfig
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(store: AppStore, onBack: () -> Unit) {
    val p = LocalPalette.current
    var name by remember { mutableStateOf(store.myName) }
    // If the name box is left empty, keep the name you had (the box no longer shows a half-deleted name).
    val nameOnOpen = remember { store.myName }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (name.isBlank()) store.rename(nameOnOpen) } }
    var notifBlocked by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmSwitch by remember { mutableStateOf(false) }
    var joinCode by remember { mutableStateOf("") }
    var joinError by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        store.setReminder(granted)
        notifBlocked = !granted
    }
    val notificationsOff = !androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()

    Column(
        Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(
            Modifier
                .padding(top = 12.dp)
                .clickable(onClick = onBack),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, null, tint = p.accent, modifier = Modifier.padding(end = 2.dp))
            Text("Today", color = p.accent, fontSize = 17.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text("Settings", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = p.label)

        SectionHeader("Your name")
        Card {
            BasicTextField(
                value = name,
                onValueChange = { name = it.take(24); if (name.isNotBlank()) store.rename(name) },
                singleLine = true,
                textStyle = TextStyle(fontSize = 17.sp, color = p.label),
                cursorBrush = SolidColor(p.accent),
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
        Footnote("Shown to ${store.partnerName} when sharing is on.")

        SectionHeader("This phone")
        Card {
            Text(
                if (confirmSwitch) "Tap again to switch to ${store.partnerName}" else "Switch to ${store.partnerName}",
                fontSize = 17.sp, color = if (confirmSwitch) p.red else p.accent,
                modifier = Modifier.fillMaxWidth().clickable {
                    if (confirmSwitch) {
                        store.switchIdentity(); name = store.myName; confirmSwitch = false
                    } else confirmSwitch = true
                }.padding(16.dp),
            )
        }
        Footnote("Only if you picked the wrong name at setup. The habits and ticks on this phone stay as they are.")

        SectionHeader("Reminder")
        Card {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Daily reminder", fontSize = 17.sp, color = p.label, modifier = Modifier.weight(1f))
                Switch(
                    checked = store.reminderOn,
                    onCheckedChange = { on ->
                        if (on && Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else store.setReminder(on)
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = p.green, checkedThumbColor = androidx.compose.ui.graphics.Color.White),
                )
            }
            if (store.reminderOn) {
                Separator()
                Row(
                    Modifier.fillMaxWidth().clickable { pickTime = true }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Time", fontSize = 17.sp, color = p.label, modifier = Modifier.weight(1f))
                    Text(
                        LocalTime.of(store.reminderHour, store.reminderMinute).format(DateTimeFormatter.ofPattern("h:mm a")),
                        fontSize = 17.sp, color = p.secondary,
                    )
                }
            }
        }
        Footnote(
            if (notifBlocked || (store.reminderOn && notificationsOff))
                "Notifications are turned off for Famir Habits. Turn them on in your phone's Settings → Apps → Famir Habits → Notifications."
            else "Only sent if you still have habits left that day.",
        )

        SectionHeader("Sharing with ${store.partnerName}")
        if (!store.syncAvailable) {
            Card { Text("Sharing isn't available in this build.", fontSize = 17.sp, color = p.secondary, modifier = Modifier.padding(16.dp)) }
        } else if (!store.syncEnabled) {
            Card {
                Text(
                    "Create a sharing code", fontSize = 17.sp, color = p.accent,
                    modifier = Modifier.fillMaxWidth().clickable { store.createHousehold() }.padding(16.dp),
                )
                Separator()
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = joinCode,
                        onValueChange = { joinCode = it.take(300); joinError = false },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 17.sp, color = p.label),
                        cursorBrush = SolidColor(p.accent),
                        modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                        decorationBox = { inner ->
                            if (joinCode.isEmpty()) Text("Or paste ${store.partnerName}'s code", fontSize = 17.sp, color = p.secondary)
                            inner()
                        },
                    )
                    Text(
                        "Join", fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                        color = if (joinCode.isBlank()) p.secondary else p.accent,
                        modifier = Modifier.clickable(enabled = joinCode.isNotBlank()) {
                            joinError = !store.joinHousehold(joinCode)
                        }.padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
                    )
                }
            }
            Footnote(
                if (joinError) "No sharing code found. It looks like abcd-efgh-jkmn-pqrs-tuvw. You can paste the whole message."
                else "One of you creates a code and sends it to the other, who pastes it here. You only do this once.",
            )
        } else {
            Card {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Status", fontSize = 17.sp, color = p.label, modifier = Modifier.weight(1f))
                    Text(if (store.syncing) "Syncing…" else store.syncStatus, fontSize = 15.sp, color = p.secondary, textAlign = TextAlign.End)
                }
                Separator()
                Text(
                    "Sync now", fontSize = 17.sp, color = p.accent,
                    modifier = Modifier.fillMaxWidth().clickable { store.syncNow() }.padding(16.dp),
                )
                Separator()
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Sharing code", fontSize = 17.sp, color = p.label)
                        Text(store.household, fontSize = 15.sp, color = p.secondary)
                    }
                    Text(
                        "Send", fontSize = 17.sp, color = p.accent,
                        modifier = Modifier.clickable {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(
                                Intent.EXTRA_TEXT,
                                "My Famir Habits sharing code: ${store.household}\nOpen Famir Habits > Settings > paste it under Sharing.",
                            )
                            context.startActivity(Intent.createChooser(send, "Send sharing code"))
                        }.padding(start = 12.dp),
                    )
                }
            }
            if (store.nameConflict) {
                Spacer(Modifier.height(12.dp))
                Card {
                    Text(
                        "This is ${store.myName}'s phone", fontSize = 17.sp, color = p.accent,
                        modifier = Modifier.fillMaxWidth().clickable { store.useThisPhoneForMe() }.padding(16.dp),
                    )
                }
            }
            Footnote(
                if (store.nameConflict) "Another phone is also set up as ${store.myName}. On the wrong phone, use \"Switch to ${store.partnerName}\" above. If this is the right phone (for example after a reinstall), tap \"This is ${store.myName}'s phone\". Ticks from both phones are kept."
                else "Keep this code between the two of you. Anyone with it can see your habits.",
            )
            Spacer(Modifier.height(12.dp))
            Card {
                Text(
                    if (confirmLeave) "Tap again to stop sharing" else "Stop sharing",
                    fontSize = 17.sp, color = p.red,
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (confirmLeave) { store.leaveHousehold(); confirmLeave = false } else confirmLeave = true
                    }.padding(16.dp),
                )
            }
        }

        SectionHeader("About")
        Card {
            Row(Modifier.padding(16.dp)) {
                Text("Version", fontSize = 17.sp, color = p.label, modifier = Modifier.weight(1f))
                Text(BuildConfig.VERSION_NAME, fontSize = 17.sp, color = p.secondary)
            }
        }
        Spacer(Modifier.height(40.dp))
    }

    if (pickTime) {
        val state = rememberTimePickerState(store.reminderHour, store.reminderMinute, is24Hour = false)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = { store.setReminder(true, state.hour, state.minute); pickTime = false }) { Text("Done") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
}

@Composable
private fun Footnote(text: String) {
    Text(text, fontSize = 13.sp, color = LocalPalette.current.secondary, modifier = Modifier.padding(start = 16.dp, top = 6.dp, end = 16.dp))
}
