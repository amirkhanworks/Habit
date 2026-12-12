package com.amirfatima.habit.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amirfatima.habit.HabitColors

fun habitColor(i: Int) = Color(HabitColors[i.mod(HabitColors.size)])

/** Rounded white card, like an iOS inset grouped list. */
@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.card),
    ) { Column { content() } }
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text.uppercase(),
        color = LocalPalette.current.secondary,
        fontSize = 13.sp,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 6.dp),
    )
}

@Composable
fun Separator(indent: Dp = 16.dp) {
    Box(
        Modifier
            .padding(start = indent)
            .fillMaxWidth()
            .height(0.5.dp)
            .background(LocalPalette.current.separator),
    )
}

@Composable
fun ProgressRing(progress: Float, color: Color, size: Dp, stroke: Dp, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), spring(stiffness = 120f), label = "ring")
    Canvas(modifier.size(size)) {
        val s = stroke.toPx()
        val arc = Size(this.size.width - s, this.size.height - s)
        val tl = Offset(s / 2, s / 2)
        drawArc(p.fill, 0f, 360f, false, tl, arc, style = Stroke(s))
        if (animated > 0f) drawArc(color, -90f, 360f * animated, false, tl, arc, style = Stroke(s, cap = StrokeCap.Round))
    }
}

/** Big round tick-box. Fills with the habit colour when done. */
@Composable
fun CheckCircle(done: Boolean, color: Color, enabled: Boolean, label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    val fill by animateColorAsState(if (done) color else Color.Transparent, label = "fill")
    val scale by animateFloatAsState(if (done) 1f else 0.92f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "scale")
    Box(
        Modifier
            .size(44.dp)
            .toggleable(
                value = done,
                enabled = enabled,
                role = Role.Checkbox,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onValueChange = { onClick() },
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .scale(scale)
                .size(30.dp)
                .clip(CircleShape)
                .background(fill)
                .border(2.dp, if (done) color else p.ring, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

/** Tap-to-add button for count habits: a ring that fills toward the goal, then turns into a tick. */
@Composable
fun CountCircle(count: Int, target: Int, color: Color, enabled: Boolean, label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    val done = count >= target
    Box(
        Modifier
            .size(44.dp)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = "$label, $count of $target" },
        contentAlignment = Alignment.Center,
    ) {
        if (done) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(color),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
        } else {
            ProgressRing(count.toFloat() / target, color, 32.dp, 3.dp)
            Text(if (count == 0) "+" else "$count", fontSize = if (count == 0) 18.sp else 13.sp,
                fontWeight = FontWeight.SemiBold, color = if (count == 0) p.ring else p.label)
        }
    }
}

@Composable
fun EmojiBadge(emoji: String, color: Color, size: Dp = 40.dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.3f))
            .background(color.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) { Text(emoji, fontSize = (size.value * 0.5f).sp) }
}

/** iOS-style segmented control. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(p.fill)
            .padding(2.dp),
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (sel) p.segment else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = p.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalPalette.current
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) p.accent else p.fill)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 15.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) Color.White else p.secondary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
}
