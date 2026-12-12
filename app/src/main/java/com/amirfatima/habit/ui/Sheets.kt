package com.amirfatima.habit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amirfatima.habit.Habit
import com.amirfatima.habit.HabitColors
import com.amirfatima.habit.HabitEmojis
import com.amirfatima.habit.PersonData
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditHabitSheet(
    habit: Habit?,
    onDismiss: () -> Unit,
    onSave: (Habit) -> Unit,
    onDelete: () -> Unit,
    onMove: ((Boolean) -> Unit)? = null,
) {
    val p = LocalPalette.current
    var name by remember { mutableStateOf(habit?.name ?: "") }
    var emoji by remember { mutableStateOf(habit?.emoji ?: "🎯") }
    var color by remember { mutableStateOf(habit?.color ?: 2) }
    var confirmDelete by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = p.bg,
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Text(
                if (habit == null) "New Habit" else "Edit Habit",
                fontSize = 22.sp, fontWeight = FontWeight.Bold, color = p.label,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmojiBadge(emoji, habitColor(color), 76.dp)
            }
            Spacer(Modifier.height(20.dp))
            Card {
                BasicTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 17.sp, color = p.label),
                    cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    decorationBox = { inner ->
                        if (name.isEmpty()) Text("Habit name", fontSize = 17.sp, color = p.secondary)
                        inner()
                    },
                )
            }
            SectionHeader("Colour")
            Card {
                FlowRow(
                    Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HabitColors.indices.forEach { i ->
                        val c = habitColor(i)
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .border(if (i == color) 3.dp else 0.dp, if (i == color) p.label.copy(alpha = 0.25f) else Color.Transparent, CircleShape)
                                .padding(if (i == color) 4.dp else 0.dp)
                                .clip(CircleShape)
                                .background(c)
                                .clickable { color = i },
                        )
                    }
                }
            }
            SectionHeader("Icon")
            Card {
                FlowRow(
                    Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HabitEmojis.forEach { e ->
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (e == emoji) habitColor(color).copy(alpha = 0.2f) else Color.Transparent)
                                .clickable { emoji = e },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 24.sp) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            PrimaryButton(
                if (habit == null) "Add Habit" else "Save",
                enabled = name.isNotBlank(),
                onClick = {
                    val n = name.trim()
                    onSave(habit?.copy(name = n, emoji = emoji, color = color) ?: Habit.new(n, emoji, color))
                },
            )
            if (habit != null) {
                if (onMove != null) {
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth()) {
                        SoftButton("Move up", p.accent, Modifier.weight(1f)) { onMove(true) }
                        Spacer(Modifier.width(12.dp))
                        SoftButton("Move down", p.accent, Modifier.weight(1f)) { onMove(false) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                SoftButton(if (confirmDelete) "Tap again to delete" else "Delete Habit", p.red, Modifier.fillMaxWidth()) {
                    if (confirmDelete) onDelete() else confirmDelete = true
                }
            }
        }
    }
}

@Composable
private fun SoftButton(text: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(p.card)
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = color, fontSize = 17.sp) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitDetailSheet(
    habit: Habit, data: PersonData, today: LocalDate, isMine: Boolean,
    onDismiss: () -> Unit, onEdit: () -> Unit,
) {
    val p = LocalPalette.current
    val color = habitColor(habit.color)
    val last30 = (0 until 30).count { data.isDone(habit.id, today.minusDays(it.toLong())) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = p.bg,
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EmojiBadge(habit.emoji, color, 64.dp)
            Spacer(Modifier.height(10.dp))
            Text(habit.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = p.label, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth()) {
                Stat("Current streak", "${data.streak(habit.id, today)}", "days", Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Stat("Best streak", "${data.bestStreak(habit.id)}", "days", Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Stat("Last 30 days", "${Math.round(last30 * 100f / 30)}%", "$last30 of 30", Modifier.weight(1f))
            }
            SectionHeaderFull("Last 5 weeks")
            Card {
                // 35 squares, oldest first, aligned so each row is Monday to Sunday.
                val end = today
                val start = end.minusDays(34L)
                val firstMonday = start.minusDays((start.dayOfWeek.value - 1).toLong())
                val days = generateSequence(firstMonday) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.toList()
                Column(Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                            Text(it, fontSize = 11.sp, color = p.secondary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    days.chunked(7).forEach { week ->
                        Row(Modifier.fillMaxWidth()) {
                            for (i in 0 until 7) {
                                val d = week.getOrNull(i)
                                Box(Modifier.weight(1f).padding(3.dp).aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(
                                    when {
                                        d == null -> Color.Transparent
                                        data.isDone(habit.id, d) -> color
                                        else -> p.fill
                                    },
                                ))
                            }
                        }
                    }
                }
            }
            if (isMine) {
                Spacer(Modifier.height(20.dp))
                PrimaryButton("Edit Habit", onEdit)
            }
        }
    }
}

@Composable
private fun SectionHeaderFull(text: String) {
    Box(Modifier.fillMaxWidth()) { SectionHeader(text) }
}

@Composable
private fun Stat(title: String, value: String, sub: String, modifier: Modifier) {
    val p = LocalPalette.current
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(p.card)
            .padding(12.dp),
    ) {
        Text(title, fontSize = 12.sp, color = p.secondary)
        Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = p.label)
        Text(sub, fontSize = 12.sp, color = p.secondary)
    }
}
