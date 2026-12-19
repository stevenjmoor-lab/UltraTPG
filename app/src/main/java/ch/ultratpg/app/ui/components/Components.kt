package ch.ultratpg.app.ui.components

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.ultratpg.app.data.Departure
import ch.ultratpg.app.data.Line
import ch.ultratpg.app.data.Mode
import ch.ultratpg.app.data.TimeUtils
import ch.ultratpg.app.ui.theme.Cancelled
import ch.ultratpg.app.ui.theme.Late
import ch.ultratpg.app.ui.theme.LineColors
import ch.ultratpg.app.ui.theme.OnTime
import kotlinx.coroutines.delay
import java.time.Instant

/** Couleurs officielles TPG ; sinon orange TPG (bus/tram) ou gris (trains, autres réseaux). */
fun lineColors(line: Line): LineColors.Colors =
    LineColors.of(line.label) ?: if (line.mode == Mode.TRAIN) LineColors.OTHER else LineColors.TPG_ORANGE

fun lineColor(line: Line): Color = Color(lineColors(line).bg)

/** Couleur du texte sur la pastille (certaines lignes TPG ont un fond clair). */
fun lineTextColor(line: Line): Color = Color(lineColors(line).fg)

fun modeIcon(mode: Mode): ImageVector = when (mode) {
    Mode.TRAM -> Icons.Filled.Tram
    Mode.TRAIN -> Icons.Filled.Train
    Mode.BOAT -> Icons.Filled.DirectionsBoat
    else -> Icons.Filled.DirectionsBus
}

@Composable
fun LineBadge(line: Line, modifier: Modifier = Modifier, big: Boolean = false) {
    val shape = if (line.mode == Mode.TRAM || line.mode == Mode.TRAIN) RoundedCornerShape(4.dp) else RoundedCornerShape(50)
    Box(
        modifier
            .widthIn(min = if (big) 52.dp else 42.dp)
            .background(lineColor(line), shape)
            .padding(horizontal = 8.dp, vertical = if (big) 6.dp else 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            line.label,
            color = lineTextColor(line),
            fontWeight = FontWeight.Bold,
            fontSize = if (big) 18.sp else 14.sp,
            maxLines = 1,
        )
    }
}

/** Retard : "+3'" en orange, "à l'heure" en vert, rien si pas de temps réel. */
@Composable
fun DelayLabel(delayMin: Int?, cancelled: Boolean = false) {
    when {
        cancelled -> Text("Supprimé", color = Cancelled, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        delayMin == null -> Text("horaire", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        delayMin > 0 -> Text("+$delayMin'", color = Late, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        delayMin < 0 -> Text("$delayMin'", color = OnTime, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        else -> Text("à l'heure", color = OnTime, fontSize = 12.sp)
    }
}

/** Petit point qui pulse pour indiquer que c'est du temps réel. */
@Composable
fun LiveDot(modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).background(OnTime, CircleShape))
}

/** Renvoie l'heure actuelle, rafraîchie toutes les [periodMs] (pour les "dans 3 min"). */
@Composable
fun rememberNow(periodMs: Long = 15_000): Instant {
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(periodMs) {
        while (true) {
            delay(periodMs)
            now = Instant.now()
        }
    }
    return now
}

@Composable
fun DepartureRow(dep: Departure, now: Instant, onClick: (() -> Unit)?, showStation: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineBadge(dep.line)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                dep.destination,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (dep.cancelled) TextDecoration.LineThrough else null,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    TimeUtils.hhmm(dep.scheduled) + (dep.platform?.let { " · quai $it" } ?: "") +
                        (if (showStation) " · ${dep.stationName}" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(6.dp))
                DelayLabel(dep.delayMin, dep.cancelled)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (dep.hasRealtime && !dep.cancelled) {
                    LiveDot()
                    Spacer(Modifier.width(4.dp))
                }
                if (dep.cancelled) Text("—", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Cancelled)
                else Countdown(dep.expected, now)
            }
        }
    }
}

@Composable
fun CenteredLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun MessageBox(
    title: String,
    subtitle: String? = null,
    icon: ImageVector = Icons.Filled.CloudOff,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** Minutes avant le départ ; une icône de bus quand il part maintenant (comme les écrans TPG). */
@Composable
fun Countdown(instant: java.time.Instant, now: java.time.Instant) {
    if (TimeUtils.minutesUntil(instant, now) <= 0) {
        Icon(Icons.Filled.DirectionsBus, "Maintenant", Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
    } else {
        Text(TimeUtils.countdown(instant, now), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

fun friendlyError(e: Throwable): String = when (e) {
    is java.net.UnknownHostException, is java.net.ConnectException -> "Pas de connexion internet"
    is java.net.SocketTimeoutException -> "Le serveur met trop de temps à répondre"
    is retrofit2.HttpException -> if (e.code() == 429) "Trop de requêtes, réessaie dans un instant" else "Erreur du serveur (${e.code()})"
    else -> "Une erreur est survenue"
}

/** Bandeau « hors ligne » : on montre les derniers départs enregistrés sur le téléphone. */
@Composable
fun OfflineBanner(since: Instant, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.CloudOff, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.width(8.dp))
        Text(
            "Hors ligne · départs enregistrés à ${TimeUtils.hhmm(since)} (retards pas à jour)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}
