package pl.mati.carlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mati.carlauncher.data.Gear

/** Tekst podpowiedzi: „↑ 4” / „↓ 2” albo pusty. */
fun Gear.State.hintText(): String = when {
    hint > 0 && target != null -> "↑ $target"
    hint < 0 && target != null -> "↓ $target"
    else -> ""
}

/** Wskaźnik biegu jak w nowych autach: duża cyfra w ramce, obok strzałka zalecanej zmiany biegu. */
@Composable
fun GearBadge(size: Dp = 76.dp, modifier: Modifier = Modifier) {
    val st by Gear.state.collectAsState()
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(size * 0.24f)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(size * 0.14f)) {
        Box(
            Modifier.size(size).clip(shape).background(CarColors.Card2).border(2.dp, if (st.gear == "R") CarColors.Orange else accent.copy(alpha = 0.7f), shape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                st.gear,
                fontFamily = Condensed,
                fontSize = (size.value * 0.62f).sp,
                lineHeight = (size.value * 0.62f).sp,
                color = when (st.gear) {
                    "R" -> CarColors.Orange
                    "N", "–" -> CarColors.Muted
                    else -> CarColors.Text
                },
            )
        }
        if (st.hint != 0 && st.target != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    if (st.hint > 0) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                    if (st.hint > 0) "Zmień na wyższy bieg" else "Zmień na niższy bieg",
                    tint = if (st.hint > 0) CarColors.Green else CarColors.Orange,
                    modifier = Modifier.size(size * 0.42f),
                )
                Text("${st.target}", fontFamily = Condensed, fontSize = (size.value * 0.36f).sp, color = CarColors.Text)
            }
        }
    }
}
