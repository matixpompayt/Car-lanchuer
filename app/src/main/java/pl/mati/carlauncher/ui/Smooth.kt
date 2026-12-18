package pl.mati.carlauncher.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue

/**
 * Płynne przejście między odczytami z OBD (prędkość, obroty): odczyty przychodzą co kilkaset ms
 * (linia K wolniej), a liczba „dojeżdża” do nowej wartości zamiast skakać.
 */
@Composable
fun smoothInt(v: Int?, ms: Int = 450): Int? {
    val a by animateIntAsState(v ?: 0, tween(ms, easing = LinearEasing), label = "smooth")
    return if (v == null) null else a
}
