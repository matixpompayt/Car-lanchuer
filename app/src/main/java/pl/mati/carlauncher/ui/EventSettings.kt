package pl.mati.carlauncher.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mati.carlauncher.data.Events
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PL_DATE = DateTimeFormatter.ofPattern("d MMMM", Locale("pl"))

/** Opis terminu eventu: „trwa dziś”, „14 lutego · za 61 dni”, wyzwalacz… */
fun eventWhen(d: Events.Def): String {
    if (Events.isOn(d)) return "Trwa dziś"
    if (d.isTrigger) return d.desc ?: "Sam się włącza"
    val n = Events.next(d) ?: return when (d.date) {
        "birthday", "nameday", "car-birthday", "car-bought" -> "Ustaw datę w „Twoje daty”"
        else -> d.desc ?: "—"
    }
    val days = Events.daysTo(d) ?: 0
    val len = if (d.days > 1) " (${d.days} dni)" else ""
    return n.format(PL_DATE) + len + " · " + when (days) { 0L -> "dziś"; 1L -> "jutro"; else -> "za $days dni" }
}

/** Ustawienia → Wygląd → Eventy. */
fun LazyListScope.eventSettingsItems() {
    item { SectionLabel("Eventy") }
    item {
        val on by Events.enabledAll.collectAsState()
        SettingRow(
            "Eventy",
            "Święta, rocznice i niespodzianki: spadające serduszka, pisanki, dynie, kolor akcentu, lampki, życzenia. Wyłączenie gasi też zimę i Nowy Rok",
            onClick = { Events.setEnabledAll(!on) },
        ) { CarSwitch(on) }
    }
    item {
        val on by Events.enabledAll.collectAsState()
        val acc by Events.accentOn.collectAsState()
        if (on) SettingRow("Kolor akcentu eventu", "Na czas eventu cały interfejs w jego kolorze (np. różowy w Walentynki)", onClick = { Events.setAccentOn(!acc) }) { CarSwitch(acc) }
    }
    item {
        val src by Events.source.collectAsState()
        var msg by remember { mutableStateOf("") }
        SettingRow("Plik eventów", "Źródło: $src – nowe eventy przychodzą same raz dziennie" + if (msg.isNotEmpty()) " · $msg" else "", onClick = null) {
            SecondaryButton("Odśwież", { msg = "pobieram…"; Events.refresh { ok -> msg = if (ok) "pobrano" else "brak połączenia" } }, height = 52.dp)
        }
    }
    item {
        Text("Twoje daty", fontSize = 20.sp, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
    }
    for ((key, title, hint) in listOf(
        Triple("ev_birthday", "Twoje urodziny", "DD.MM albo DD.MM.RRRR"),
        Triple("ev_nameday", "Twoje imieniny", "DD.MM"),
        Triple("ev_car_birth", "Pierwsza rejestracja auta", "DD.MM.RRRR – urodziny auta"),
        Triple("ev_car_bought", "Zakup auta", "DD.MM.RRRR – rocznica"),
    )) {
        item(key = key) {
            var text by remember { mutableStateOf(Events.showInput(Events.personalGet(key))) }
            var bad by remember { mutableStateOf(false) }
            SettingRow(title, if (bad) "Zły format – $hint" else hint, onClick = null) {
                CarTextField(
                    text,
                    { v ->
                        text = v.filter { it.isDigit() || it == '.' }.take(10)
                        val parsed = Events.parseInput(text)
                        bad = parsed == null
                        if (parsed != null) Events.personalSet(key, parsed.ifEmpty { null })
                    },
                    "np. 21.09",
                    Modifier.width(240.dp),
                    keyboardType = KeyboardType.Number,
                )
            }
        }
    }
    item { Text("Wszystkie eventy", fontSize = 20.sp, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) }
    item {
        val all by Events.all.collectAsState()
        val off by Events.off.collectAsState()
        val on by Events.enabledAll.collectAsState()
        @Suppress("UNUSED_VARIABLE") val act by Events.active.collectAsState()
        val sorted = all.sortedWith(compareBy({ !Events.isOn(it) }, { it.isTrigger }, { Events.daysTo(it) ?: 9999L }))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (d in sorted) {
                val en = d.id !in off
                SettingRow("${d.emoji}  ${d.name}", eventWhen(d), onClick = { Events.setEnabled(d.id, !en) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SecondaryButton("Podgląd", {
                            when (d.special) {
                                "newyear" -> pl.mati.carlauncher.data.Winter.showFireworks()
                                "winter" -> { pl.mati.carlauncher.data.Winter.sleighNow.value++; UiState.go(Screen.HOME) }
                                else -> Events.preview(d.id)
                            }
                        }, height = 48.dp)
                        CarSwitch(en && on)
                    }
                }
            }
        }
    }
}
