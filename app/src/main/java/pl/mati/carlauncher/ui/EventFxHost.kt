package pl.mati.carlauncher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color

// Eventy w CAR OS: kolory, pora dnia, krople na ekranie
@Composable internal fun evIsDay(): Boolean = pl.mati.carlauncher.data.WeatherRepository.isDay.collectAsState().value
internal fun evDrops() = Sky.showPreview(Sky.Fx.RAIN)
@Composable internal fun EvPanel(): Color = CarColors.Panel.copy(alpha = 0.97f)
@Composable internal fun EvText(): Color = CarColors.Text
@Composable internal fun EvMuted(): Color = CarColors.Muted
