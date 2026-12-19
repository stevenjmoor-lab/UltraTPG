package ch.ultratpg.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.Station
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import ch.ultratpg.app.data.prefs.RecentSearch

/**
 * Recherche plein écran.
 * [addresses] = true pour chercher aussi des adresses / lieux (Maison, Travail…).
 * [onCurrentLocation] affiche une ligne « Ma position » si non null.
 */
@Composable
fun StationSearchDialog(
    title: String,
    addresses: Boolean = false,
    onCurrentLocation: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onPick: (Station) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Station>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf("") }
    val favorites by AppGraph.store.favorites.collectAsState(initial = emptyList())
    val recents by AppGraph.store.recentSearches.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    // On retient le choix (5 derniers) avant de le transmettre.
    val pick: (Station) -> Unit = { s ->
        if (addresses && s.lat != null && s.lon != null) {
            scope.launch { AppGraph.store.addRecentSearch(RecentSearch(s.name, s.lat, s.lon, s.id, s.isAddress)) }
        }
        onPick(s)
    }
    val focus = remember { FocusRequester() }

    LaunchedEffect(query) {
        error = null
        if (query.trim().length < 2) {
            results = emptyList(); loading = false; return@LaunchedEffect
        }
        delay(300) // on attend que tu aies fini de taper
        loading = true
        try {
            results = if (addresses) AppGraph.repository.searchAnyLocation(query.trim())
            else AppGraph.repository.searchStations(query.trim())
        } catch (e: Exception) {
            error = friendlyError(e)
        }
        searched = query.trim()
        loading = false
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            // Le focus se demande DANS la fenêtre du dialogue, une fois le champ affiché
            // (sinon : « FocusRequester is not initialized » → crash).
            LaunchedEffect(Unit) {
                delay(100)
                runCatching { focus.requestFocus() }
            }
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(title) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).focusRequester(focus),
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Effacer") }
                        },
                    )
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(Modifier.fillMaxSize()) {
                    if (onCurrentLocation != null) {
                        item {
                            PickRow(Icons.Filled.MyLocation, "Ma position actuelle", null) { onCurrentLocation() }
                            HorizontalDivider()
                        }
                    }
                    if (query.isBlank() && !addresses) {
                        items(favorites) { f ->
                            PickRow(Icons.Filled.Star, f.name, "Favori") { onPick(Station(f.id, f.name, f.lat, f.lon)) }
                        }
                    }
                    if (query.isBlank() && addresses && recents.isNotEmpty()) {
                        item {
                            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Recherches récentes", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(onClick = { scope.launch { AppGraph.store.clearRecentSearches() } }) { Text("Effacer") }
                            }
                        }
                        items(recents) { r ->
                            PickRow(Icons.Filled.History, r.name, if (r.isAddress) "Adresse" else "Arrêt") {
                                pick(Station(r.id, r.name, r.lat, r.lon, isAddress = r.isAddress))
                            }
                        }
                    }
                    error?.let { item { MessageBox(it, "Vérifie ta connexion et réessaie") } }
                    if (error == null && !loading && results.isEmpty() && searched.length >= 2 && searched == query.trim()) {
                        item { MessageBox("Aucun résultat pour « $searched »", "Essaie un nom d'arrêt, une rue ou un lieu", Icons.Filled.SearchOff) }
                    }
                    // Pas de clé : deux adresses peuvent avoir le même nom (sinon crash de la liste).
                    items(results) { s ->
                        PickRow(
                            when { s.isPlace -> Icons.Filled.Place; s.isAddress -> Icons.Filled.Home; else -> Icons.Filled.DirectionsBus },
                            s.name,
                            when { s.isPlace -> "Lieu"; s.isAddress -> "Adresse"; else -> "Arrêt" },
                        ) { pick(s) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, fontWeight = FontWeight.Medium)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
