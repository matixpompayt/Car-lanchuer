package pl.mati.caros.emulator

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Stół montażowy: średnio szare tło, na którym widać czarne ramki urządzeń i jasne, i ciemne ekrany.
 * Kolor akcentu ten sam, co w CAR OS. Pomarańczowy tylko tam, gdzie coś psujesz albo zatrzymujesz.
 */
object C {
    val Bench = Color(0xFF34383E); val Panel = Color(0xFF25282D); val Raised = Color(0xFF3D4249); val Edge = Color(0xFF50565F)
    val Ink = Color(0xFFF3F4F1); val Dim = Color(0xFFB4BAC2); val Accent = Color(0xFF35D0EE); val OnAccent = Color(0xFF05262D); val Hot = Color(0xFFFF8A66)
}

val Barlow = FontFamily(Font(R.font.barlow_regular), Font(R.font.barlow_medium, FontWeight.Medium), Font(R.font.barlow_semibold, FontWeight.SemiBold))
val Narrow = FontFamily(Font(R.font.barlow_sc_semibold, FontWeight.SemiBold))

@Composable
fun T(t: String, size: Int = 15, color: Color = C.Ink, w: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) =
    Text(t, modifier, color, size.sp, fontFamily = Barlow, fontWeight = w, lineHeight = (size * 1.32f).sp, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)

/** Liczby: wąska odmiana, cyfry równej szerokości, żeby nic nie skakało w czasie jazdy. */
@Composable
fun Num(t: String, size: Int, color: Color = C.Ink, modifier: Modifier = Modifier) =
    Text(t, modifier, maxLines = 1, softWrap = false, style = TextStyle(color, size.sp, FontWeight.SemiBold, fontFamily = Narrow, fontFeatureSettings = "tnum"))

@Composable
fun Glyph(@DrawableRes id: Int, color: Color = C.Ink, size: Dp = 22.dp) = Icon(painterResource(id), null, Modifier.size(size), color)

/** Sama ikona; [name] czyta czytnik ekranu. */
@Composable
fun IconBtn(@DrawableRes id: Int, name: String, size: Dp = 40.dp, color: Color = C.Ink, on: Boolean = true, click: () -> Unit) =
    Box(Modifier.size(size).clip(CircleShape).clickable(enabled = on, onClickLabel = name, role = Role.Button, onClick = click).alpha(if (on) 1f else .4f), Alignment.Center) {
        Icon(painterResource(id), name, Modifier.size(size * .54f), color)
    }

enum class Look { MAIN, PLAIN, HOT }

@Composable
fun Btn(t: String, look: Look = Look.PLAIN, icon: Int? = null, modifier: Modifier = Modifier, on: Boolean = true, click: () -> Unit) {
    val bg = when (look) { Look.MAIN -> C.Accent; Look.HOT -> C.Hot; Look.PLAIN -> C.Raised }
    val fg = if (look == Look.PLAIN) C.Ink else C.OnAccent
    Row(
        modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(bg).clickable(enabled = on, role = Role.Button, onClick = click).alpha(if (on) 1f else .5f).padding(horizontal = 16.dp, vertical = 10.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, fg, 20.dp)
        T(t, 15, fg, FontWeight.Medium, align = TextAlign.Center)
    }
}

@Composable
fun SwitchRow(t: String, on: Boolean, about: String? = null, hot: Boolean = false, set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Switch) { set(!on) }.padding(vertical = 7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(t, 15); if (about != null) T(about, 13, C.Dim) }
        Switch(
            on, null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = C.OnAccent, checkedTrackColor = if (hot) C.Hot else C.Accent,
                uncheckedThumbColor = C.Dim, uncheckedTrackColor = C.Bench, uncheckedBorderColor = C.Edge,
            ),
        )
    }

@Composable
fun Slide(t: String, value: String, v: Float, r: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) = Column {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { T(t, 15); Num(value, 18) }
    Slider(v.coerceIn(r.start, r.endInclusive), set, valueRange = r, colors = SliderDefaults.colors(thumbColor = C.Ink, activeTrackColor = C.Accent, inactiveTrackColor = C.Raised))
}

@Composable
fun <X> Choice(all: List<Pair<X, String>>, now: X, modifier: Modifier = Modifier, set: (X) -> Unit) =
    Row(modifier.clip(RoundedCornerShape(10.dp)).background(C.Bench).padding(3.dp)) {
        all.forEach { (k, n) ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (k == now) C.Raised else Color.Transparent).clickable(role = Role.RadioButton) { set(k) }.padding(vertical = 8.dp, horizontal = 6.dp), Alignment.Center) {
                T(n, 14, if (k == now) C.Ink else C.Dim, FontWeight.Medium, lines = 1)
            }
        }
    }

/** Czy pisze się teraz w polu samego emulatora, a nie na ekranie radia albo telefonu. */
val ownField = mutableStateOf(false)

@Composable
fun Field(hint: String, v: String, done: () -> Unit = {}, last: Boolean = false, set: (String) -> Unit) {
    val f = LocalFocusManager.current
    BasicTextField(
        v, set, Modifier.fillMaxWidth().onFocusChanged { ownField.value = it.isFocused }, singleLine = true,
        textStyle = TextStyle(C.Ink, 15.sp, fontFamily = Barlow), cursorBrush = SolidColor(C.Accent),
        keyboardOptions = KeyboardOptions(imeAction = if (last) ImeAction.Go else ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { f.moveFocus(androidx.compose.ui.focus.FocusDirection.Next) }, onGo = { f.clearFocus(); done() }),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.Bench).padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (v.isEmpty()) T(hint, 15, C.Dim, lines = 1)
                inner()
            }
        },
    )
}

@Composable
fun Head(t: String) = T(t, 17, w = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))

@Composable
fun Rule() = Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(C.Raised))

@Composable
fun quiet() = remember { MutableInteractionSource() }
