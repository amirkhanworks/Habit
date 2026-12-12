package com.amirfatima.habit.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amirfatima.habit.AppStore
import com.amirfatima.habit.PersonData
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Days of a period that count: from start to end, but never past today. */
private fun countedDays(start: LocalDate, end: LocalDate, today: LocalDate): List<LocalDate> {
    val last = minOf(end, today)
    if (last.isBefore(start)) return emptyList()
    return generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
}


@Composable
fun ProgressScreen(
    store: AppStore,
    tab: Int,
    onTab: (Int) -> Unit,
    onOpenDay: (LocalDate) -> Unit,
) {
    val p = LocalPalette.current
    val today = store.today
    var mode by rememberSaveable { mutableStateOf(0) } // 0 = week, 1 = month
    // How many weeks / months back from the current one.
    var offset by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(tab) { if (tab == 1) store.syncNow() }

    val data: PersonData? = if (tab == 0) store.my else store.partner
    val start: LocalDate
    val end: LocalDate
    val title: String
    if (mode == 0) {
        start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(offset.toLong())
        end = start.plusDays(6)
        title = when (offset) {
            0 -> "This week"
            1 -> "Last week"
            else -> start.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())) + " – " +
                end.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
        }
    } else {
        val ym = YearMonth.from(today).minusMonths(offset.toLong())
        start = ym.atDay(1)
        end = ym.atEndOfMonth()
        title = ym.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
    }

    LazyColumn(
        Modifier.fillMaxSize().background(p.bg).statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
    ) {
        item {
            Spacer(Modifier.height(48.dp))
            Text("Progress", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = p.label)
            Spacer(Modifier.height(16.dp))
            Segmented(listOf(store.myName, store.partnerName), tab, onTab)
            Spacer(Modifier.height(10.dp))
            // Switching Week/Month goes back to the current period. (Done here, not in an effect, so turning
            // the phone doesn't also jump back.)
            Segmented(listOf("Week", "Month"), mode, { if (it != mode) { mode = it; offset = 0 } })
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { offset++ }, enabled = offset < 104) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous", tint = p.accent)
                }
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.label,
                    textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                IconButton(onClick = { offset-- }, enabled = offset > 0) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next",
                        tint = if (offset > 0) p.accent else p.fill)
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (data == null) {
            item {
                Card {
                    Text(
                        if (store.syncEnabled) "Waiting for ${store.partnerName}'s data." else "Connect with ${store.partnerName} in Settings → Sharing to see their progress.",
                        color = p.secondary, fontSize = 15.sp, modifier = Modifier.padding(20.dp),
                    )
                }
            }
            return@LazyColumn
        }

        val days = countedDays(start, end, today)
        item {
            PeriodSummary(data, days)
            Spacer(Modifier.height(16.dp))
        }
        item {
            if (mode == 0) WeekBars(data, start, today, onOpenDay) else MonthCalendar(data, start, end, today, onOpenDay)
            Spacer(Modifier.height(4.dp))
        }
        item {
            SectionHeader("Habits")
            HabitBreakdown(data, days)
        }
    }
}

@Composable
private fun PeriodSummary(data: PersonData, days: List<LocalDate>) {
    val p = LocalPalette.current
    val possible = days.sumOf { data.totalOn(it) }
    val ticks = days.sumOf { data.doneCount(it) }
    val pct = if (possible == 0) 0 else Math.round(ticks * 100f / possible)
    val perfect = days.count { data.totalOn(it) > 0 && data.doneCount(it) == data.totalOn(it) }
    Card {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                ProgressRing(pct / 100f, p.green, 72.dp, 9.dp)
                Text("$pct%", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.label)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("$pct% complete", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.label)
                Text("$ticks of $possible ticks", fontSize = 15.sp, color = p.secondary)
                Text(
                    if (perfect == 1) "1 perfect day" else "$perfect perfect days",
                    fontSize = 15.sp, color = p.secondary,
                )
            }
        }
    }
}

@Composable
private fun WeekBars(data: PersonData, monday: LocalDate, today: LocalDate, onOpenDay: (LocalDate) -> Unit) {
    val p = LocalPalette.current
    Card {
        Row(
            Modifier.fillMaxWidth().height(190.dp).padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            for (i in 0 until 7) {
                val d = monday.plusDays(i.toLong())
                val future = d.isAfter(today)
                val r = if (future) 0f else data.ratio(d)
                val h by animateFloatAsState(r, label = "bar")
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !future) { onOpenDay(d) }
                        .semantics { contentDescription = "${d.dayOfWeek} ${Math.round(r * 100)}%" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (future) "" else "${Math.round(r * 100)}%",
                        fontSize = 11.sp, color = p.secondary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.weight(1f).width(22.dp).clip(RoundedCornerShape(6.dp)).background(p.fill),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        if (h > 0f) Box(Modifier.fillMaxWidth().fillMaxHeight(h).clip(RoundedCornerShape(6.dp)).background(if (r >= 1f) p.green else p.accent))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        d.format(DateTimeFormatter.ofPattern("EEEEE", Locale.getDefault())),
                        fontSize = 12.sp, fontWeight = if (d == today) FontWeight.Bold else FontWeight.Medium,
                        color = if (d == today) p.accent else if (future) p.fill else p.secondary,
                    )
                    Text(d.dayOfMonth.toString(), fontSize = 11.sp, color = if (future) p.fill else p.secondary)
                }
            }
        }
    }
}

@Composable
private fun MonthCalendar(
    data: PersonData, first: LocalDate, last: LocalDate, today: LocalDate, onOpenDay: (LocalDate) -> Unit,
) {
    val p = LocalPalette.current
    val lead = first.dayOfWeek.value - 1 // Monday first
    val cells: List<LocalDate?> = List(lead) { null } + generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
    Card {
        Column(Modifier.padding(10.dp)) {
            Row(Modifier.fillMaxWidth()) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                    Text(it, fontSize = 12.sp, color = p.secondary, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(6.dp))
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    for (i in 0 until 7) {
                        val d = week.getOrNull(i)
                        Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                            if (d != null) {
                                val future = d.isAfter(today)
                                val r = if (future) 0f else data.ratio(d)
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (d == today) p.accent.copy(alpha = 0.10f) else Color.Transparent)
                                        .clickable(enabled = !future) { onOpenDay(d) }
                                        .semantics { contentDescription = "Day ${d.dayOfMonth}" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (!future) ProgressRing(r, if (r >= 1f) p.green else p.accent, 34.dp, 3.5.dp)
                                    Text(
                                        d.dayOfMonth.toString(), fontSize = 13.sp,
                                        fontWeight = if (d == today) FontWeight.Bold else FontWeight.Normal,
                                        color = when {
                                            future -> p.fill
                                            d == today -> p.accent
                                            else -> p.label
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Tap a day to see or change it.", fontSize = 12.sp, color = p.secondary,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun HabitBreakdown(data: PersonData, days: List<LocalDate>) {
    val p = LocalPalette.current
    Card {
        if (data.habits.isEmpty()) {
            Text("No habits yet.", color = p.secondary, modifier = Modifier.padding(16.dp))
        }
        data.habits.forEachIndexed { i, h ->
            if (i > 0) Separator(indent = 64.dp)
            val due = days.filter { h.dueOn(it) }
            val n = due.count { data.isDone(h.id, it) }
            val r = if (due.isEmpty()) 0f else n.toFloat() / due.size
            val w by animateFloatAsState(r, label = "habitbar")
            val color = habitColor(h.color)
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                EmojiBadge(h.emoji, color, 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(h.name, fontSize = 16.sp, color = p.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("$n of ${due.size} days", fontSize = 13.sp, color = p.secondary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.fill)) {
                        if (w > 0f) Box(Modifier.fillMaxWidth(w).height(6.dp).clip(RoundedCornerShape(3.dp)).background(color))
                    }
                }
            }
        }
    }
}
