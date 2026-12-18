package ch.ultratpg.app.ui.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import ch.ultratpg.app.AppGraph
import ch.ultratpg.app.data.Departure
import ch.ultratpg.app.data.Line
import ch.ultratpg.app.data.Mode
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.ui.components.CenteredLoading
import ch.ultratpg.app.ui.components.LineBadge
import ch.ultratpg.app.ui.components.MessageBox
import ch.ultratpg.app.ui.components.friendlyError
import ch.ultratpg.app.ui.components.rememberNow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TimetableState(
    val date: LocalDate = LocalDate.now(TimeUtils.ZONE),
    val loading: Boolean = true,
    val departures: List<Departure> = emptyList(),
    val error: String? = null,
)

class TimetableViewModel(private val stationId: String, private val line: String) : ViewModel() {
    private val _state = MutableStateFlow(TimetableState())
    val state: StateFlow<TimetableState> = _state
    private var job: Job? = null

    init { load(_state.value.date) }

    fun load(date: LocalDate, force: Boolean = false) {
        job?.cancel()
        _state.value = TimetableState(date = date, loading = true)
        job = viewModelScope.launch {
            try {
                val deps = AppGraph.repository.timetable(stationId, line, date, force)
                _state.value = TimetableState(date, loading = false, departures = deps)
            } catch (e: Exception) {
                _state.value = TimetableState(date, loading = false, error = friendlyError(e))
            }
        }
    }
}

/** Une heure de la fiche : "07" → passages (minute + lettre de variante éventuelle). */
data class HourRow(val hour: Int, val items: List<Pair<Departure, String?>>)

/**
 * Regroupe par heure. Les heures après minuit restent à la fin (journée de service).
 * [letters] : destination → lettre, quand plusieurs destinations sont affichées ensemble.
 */
fun groupByHour(deps: List<Departure>, letters: Map<String, String>): List<HourRow> =
    deps.sortedBy { it.scheduled }
        .groupBy { it.scheduled.atZone(TimeUtils.ZONE).hour }
        .entries
        .sortedBy { (h, list) -> list.first().scheduled }
        .map { (h, list) -> HourRow(h, list.map { it to letters[it.destination] }) }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TimetableScreen(
    stationId: String,
    stationName: String,
    line: String,
    mode: String?,
    initialDestination: String?,
    onBack: () -> Unit,
) {
    val vm: TimetableViewModel = viewModel(key = "tt-$stationId-$line") { TimetableViewModel(stationId, line) }
    val state by vm.state.collectAsStateWithLifecycle()
    val now = rememberNow(60_000)
    val today = remember(now) { LocalDate.now(TimeUtils.ZONE) }
    val lineObj = Line(line, runCatching { Mode.valueOf(mode ?: "") }.getOrDefault(Mode.BUS))
    var destFilter by remember { mutableStateOf(initialDestination) }
    var pickDate by remember { mutableStateOf(false) }

    val destinations = remember(state.departures) {
        state.departures.groupingBy { it.destination }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
    // Si la destination demandée n'existe pas ce jour-là, on montre tout.
    val effectiveFilter = destFilter?.takeIf { it in destinations }
    val shown = state.departures.filter { effectiveFilter == null || it.destination == effectiveFilter }
    val letters = remember(destinations, effectiveFilter) {
        if (effectiveFilter != null || destinations.size <= 1) emptyMap()
        else destinations.drop(1).mapIndexed { i, d -> d to ('a' + i).toString() }.toMap()
    }
    val rows = remember(shown, letters) { groupByHour(shown, letters) }
    val next: Departure? = if (state.date == today) shown.firstOrNull { it.scheduled >= now.minusSeconds(30) } else null

    val listState = rememberLazyListState()
    LaunchedEffect(rows, next) {
        if (next != null) {
            val h = next.scheduled.atZone(TimeUtils.ZONE).hour
            val idx = rows.indexOfFirst { it.hour == h }
            if (idx > 0) listState.scrollToItem(idx - 1)
        }
    }

    if (pickDate) {
        val dp = rememberDatePickerState(
            initialSelectedDateMillis = state.date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickDate = false
                    dp.selectedDateMillis?.let { vm.load(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Annuler") } },
        ) { DatePicker(dp) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LineBadge(lineObj)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Fiche horaire", style = MaterialTheme.typography.titleMedium)
                            Text(stationName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(state.date == today, onClick = { vm.load(today) }, label = { Text("Aujourd'hui") })
                FilterChip(state.date == today.plusDays(1), onClick = { vm.load(today.plusDays(1)) }, label = { Text("Demain") })
                val other = state.date != today && state.date != today.plusDays(1)
                FilterChip(
                    other,
                    onClick = { pickDate = true },
                    leadingIcon = { Icon(Icons.Filled.CalendarMonth, null) },
                    label = { Text(if (other) DAY.format(state.date) else "Autre jour") },
                )
            }
            if (destinations.size > 1) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(effectiveFilter == null, onClick = { destFilter = null }, label = { Text("Toutes") })
                    destinations.forEach { d ->
                        FilterChip(effectiveFilter == d, onClick = { destFilter = d }, label = { Text("→ $d", maxLines = 1) })
                    }
                }
            }
            when {
                state.loading -> CenteredLoading()
                state.error != null -> MessageBox(state.error!!, actionLabel = "Réessayer", onAction = { vm.load(state.date, true) })
                rows.isEmpty() -> MessageBox("Aucun passage ce jour-là", icon = Icons.Filled.EventBusy)
                else -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    if (letters.isNotEmpty()) {
                        item {
                            Column(Modifier.padding(16.dp, 8.dp)) {
                                Text("Sans lettre : → ${destinations.first()}", style = MaterialTheme.typography.bodySmall)
                                letters.forEach { (d, l) -> Text("$l : → $d", style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                    items(rows) { row ->
                        HourLine(row, next, isToday = state.date == today, now = now)
                        HorizontalDivider()
                    }
                    item {
                        Text(
                            "${shown.size} passages · horaires théoriques",
                            Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HourLine(row: HourRow, next: Departure?, isToday: Boolean, now: Instant) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(
            "%02d".format(row.hour),
            Modifier.width(40.dp).padding(top = 4.dp),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            row.items.forEach { (dep, letter) ->
                val isNext = dep === next
                val past = isToday && dep.scheduled < now.minusSeconds(30)
                val text = "%02d".format(dep.scheduled.atZone(TimeUtils.ZONE).minute) + (letter ?: "")
                Text(
                    text,
                    Modifier
                        .then(if (isNext) Modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp)) else Modifier)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 16.sp,
                    fontWeight = if (isNext) FontWeight.Bold else FontWeight.Normal,
                    color = when {
                        isNext -> MaterialTheme.colorScheme.onPrimary
                        past -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
