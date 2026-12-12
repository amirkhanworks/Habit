package com.amirfatima.habit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amirfatima.habit.AppStore

@Composable
fun Onboarding(onChoose: (String) -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier
            .fillMaxSize()
            .background(p.bg)
            .systemBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(84.dp).clip(RoundedCornerShape(22.dp)).background(p.green),
            contentAlignment = Alignment.Center,
        ) { Text("✓", color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(24.dp))
        Text("Welcome", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = p.label)
        Spacer(Modifier.height(8.dp))
        Text(
            "Small habits, every day, together.\nWho is using this phone?",
            fontSize = 17.sp, color = p.secondary, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        AppStore.PEOPLE.forEachIndexed { i, (key, name) ->
            if (i > 0) Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.card)
                    .clickable { onChoose(key) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(if (i == 0) p.accent else Color(0xFFFF2D55)),
                    contentAlignment = Alignment.Center,
                ) { Text(name.take(1), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.width(14.dp))
                Text(name, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = p.label, modifier = Modifier.weight(1f))
                Text("›", fontSize = 24.sp, color = p.secondary)
            }
        }
    }
}
