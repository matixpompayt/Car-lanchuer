package pl.mati.carlauncher.ui

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import pl.mati.carlauncher.R

/**
 * Własna czcionka całego CAR OS. Czcionka ustawiona w systemie (np. motyw Xiaomi) bywa bez polskich liter:
 * „ś”, „ć”, „ę” wskakiwały wtedy z innej, niżej i cieńsze. Roboto, licencja OFL (assets/font_roboto_OFL.txt).
 */
val AppFont = FontFamily(
    Font(R.font.roboto_400, FontWeight.Normal),
    Font(R.font.roboto_500, FontWeight.Medium),
    Font(R.font.roboto_600, FontWeight.SemiBold),
    Font(R.font.roboto_700, FontWeight.Bold),
)

/** Wąska odmiana – motywy Sport i Retro. */
val AppFontCondensed = FontFamily(
    Font(R.font.roboto_condensed_400, FontWeight.Normal),
    Font(R.font.roboto_condensed_700, FontWeight.Bold),
)
