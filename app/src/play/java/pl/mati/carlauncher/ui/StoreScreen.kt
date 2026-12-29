package pl.mati.carlauncher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/** Nie ma sklepu w wersji z Google Play – powrót na ekran główny. */
@Composable
fun StoreScreen() { LaunchedEffect(Unit) { UiState.go(Screen.HOME) } }
