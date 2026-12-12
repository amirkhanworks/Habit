package com.amirfatima.habit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amirfatima.habit.AppStore
import com.amirfatima.habit.Habit
import com.amirfatima.habit.PersonData
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun TodayScreen(
    store: AppStore,
    tab: Int, // 0 = me, 1 = partner
    onTab: (Int) -> Unit,
    selectedDate: LocalDate,
    onDate: (LocalDate) -> Unit,
    onSettings: () -> Unit,
) {
    val p = LocalPalette.current
    val today = store.today
    var lastToday by rememberSaveable { mutableStateOf(today.toString()) }
    LaunchedEffect(today) {
        // After midnight: follow "today" if it was selected, and never point at a future day.
        if (selectedDate.toString() == lastToday || selectedDate.isAfter(today)) onDate(today)
        lastToday = today.toString()
    }
    var editing by remember { mutableStateOf<Habit?>(null) }
    var adding by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Habit?>(null) }
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(tab) { if (tab == 1) store.syncNow() }
    // Roll "today" over at midnight even if the app stays open.
    LaunchedEffect(Unit) {
        while (true) {
            val now = java.time.LocalDateTime.now()
            val next = now.toLocalDate().plusDays(1).atStartOfDay()
            kotlinx.coroutines.delay(java.time.Duration.between(now, next).toMillis() + 1000)
            store.refreshToday()
        }
    }

    val isMine = tab == 0
    val data: PersonData? = if (isMine) store.my else store.partner

    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    selectedDate.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())).uppercase(),
                    color = p.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (isMine) {
                    IconButton(onClick = { adding = true }) { Icon(Icons.Rounded.Add, "Add habit", tint = p.accent) }
                } else if (store.syncEnabled) {
                    IconButton(onClick = { store.syncNow() }) { Icon(Icons.Rounded.Refresh, "Refresh", tint = p.accent) }
                }
                IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings", tint = p.accent) }
            }
            Text(
                when {
                    selectedDate == today -> "Today"
                    selectedDate == today.minusDays(1) -> "Yesterday"
                    else -> selectedDate.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
                },
                fontSize = 34.sp, fontWeight = FontWeight.Bold, color = p.label,
            )
            if (selectedDate != today) {
                Text(
                    "Back to Today", color = p.accent, fontSize = 15.sp,
                    modifier = Modifier.clickable { onDate(today) }.padding(vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Segmented(listOf(store.myName, store.partnerName), tab, onTab)
            Spacer(Modifier.height(16.dp))
        }

        item {
            WeekStrip(today, selectedDate, data, onDate)
            Spacer(Modifier.height(16.dp))
        }

        if (data == null) {
            item { PartnerEmpty(store) }
        } else {
            item {
                Summary(data, selectedDate, if (isMine) "You" else store.partnerName)
                Spacer(Modifier.height(16.dp))
            }
            item {
                if (data.habits.isEmpty()) {
                    Card {
                        Text(
                            if (isMine) "No habits yet. Tap + to add one." else "${store.partnerName} hasn't added any habits.",
                            color = p.secondary, modifier = Modifier.padding(20.dp),
                        )
                    }
                } else {
                    Card {
                        data.habits.forEachIndexed { i, h ->
                            if (i > 0) Separator(indent = 68.dp)
                            HabitRow(
                                h, data, selectedDate, today, isMine,
                                onToggle = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    store.toggle(h.id, selectedDate)
                                },
                                onOpen = { detail = h },
                            )
                        }
                    }
                }
            }
            if (!isMine && store.syncEnabled) {
                item {
                    Text(store.syncStatus, color = p.secondary, fontSize = 12.sp,
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }

    if (adding) EditHabitSheet(null, onDismiss = { adding = false }, onSave = { store.saveHabit(it); adding = false }, onDelete = {})
    editing?.let { h ->
        EditHabitSheet(
            h,
            onDismiss = { editing = null },
            onSave = { store.saveHabit(it); editing = null },
            onDelete = { store.deleteHabit(h.id); editing = null },
            onMove = { up -> store.moveHabit(h.id, up) },
        )
    }
    detail?.let { h ->
        val d = if (isMine) store.my else store.partner
        if (d != null) {
            HabitDetailSheet(h, d, today, isMine, onDismiss = { detail = null }, onEdit = { detail = null; editing = h })
        }
    }
}

@Composable
private fun WeekStrip(today: LocalDate, selected: LocalDate, data: PersonData?, onSelect: (LocalDate) -> Unit) {
    val p = LocalPalette.current
    // Normally the last 7 days; for an older day picked from the calendar, the 7 days around it.
    val end = if (selected.isBefore(today.minusDays(6))) minOf(selected.plusDays(3), today) else today
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for (i in 6 downTo 0) {
            val d = end.minusDays(i.toLong())
            val sel = d == selected
            val total = data?.habits?.size ?: 0
            val prog = if (total == 0) 0f else data!!.doneCount(d).toFloat() / total
            Column(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (sel) p.card else Color.Transparent)
                    .clickable { onSelect(d) }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    d.format(DateTimeFormatter.ofPattern("EEEEE", Locale.getDefault())),
                    fontSize = 12.sp, color = p.secondary, fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                Box(contentAlignment = Alignment.Center) {
                    ProgressRing(prog, p.green, 34.dp, 3.5.dp)
                    Text(
                        d.dayOfMonth.toString(), fontSize = 13.sp,
                        fontWeight = if (sel || d == today) FontWeight.Bold else FontWeight.Normal,
                        color = if (d == today) p.accent else p.label,
                    )
                }
            }
        }
    }
}

@Composable
private fun Summary(data: PersonData, date: LocalDate, who: String) {
    val p = LocalPalette.current
    val total = data.habits.size
    val done = data.doneCount(date)
    val msg = when {
        total == 0 -> "Add a habit to get started."
        done == total -> "All done. Beautiful day!"
        done == 0 -> "A fresh start. One at a time."
        done * 2 >= total -> "More than halfway there."
        else -> "Good start. Keep going."
    }
    Card {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                ProgressRing(if (total == 0) 0f else done.toFloat() / total, p.green, 64.dp, 8.dp)
                Text("${if (total == 0) 0 else Math.round(done * 100f / total)}%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.label)
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text("$done of $total done", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.label)
                Text(msg, fontSize = 15.sp, color = p.secondary)
            }
        }
    }
}

@Composable
private fun HabitRow(
    h: Habit, data: PersonData, date: LocalDate, today: LocalDate, isMine: Boolean,
    onToggle: () -> Unit, onOpen: () -> Unit,
) {
    val p = LocalPalette.current
    val color = habitColor(h.color)
    val streak = data.streak(h.id, today)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EmojiBadge(h.emoji, color)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(h.name, fontSize = 17.sp, color = p.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (streak > 0) "🔥 $streak day streak" else "No streak yet",
                fontSize = 13.sp, color = p.secondary,
            )
        }
        CheckCircle(data.isDone(h.id, date), color, enabled = isMine, label = h.name, onClick = onToggle)
    }
}

@Composable
private fun PartnerEmpty(store: AppStore) {
    val p = LocalPalette.current
    Card {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(p.fill),
                contentAlignment = Alignment.Center,
            ) { Text("🤝", fontSize = 28.sp) }
            Spacer(Modifier.height(12.dp))
            Text(
                when {
                    store.syncEnabled -> "Waiting for ${store.partnerName}"
                    store.syncAvailable -> "Connect with ${store.partnerName}"
                    else -> "Sharing isn't switched on yet"
                },
                fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.label,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    store.syncEnabled -> "${store.partnerName}'s progress will appear here once they join with the same sharing code. If you each created your own code, one of you should stop sharing and paste the other's."
                    store.syncAvailable -> "Go to Settings, then Sharing. One of you creates a code and the other pastes it."
                    else -> "Once sync is set up, you'll see ${store.partnerName}'s habits and progress here."
                },
                fontSize = 15.sp, color = p.secondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}
