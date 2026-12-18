package ch.ultratpg.app.ui.ticket

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Numéro TPG des billets par SMS (tpg.ch/sms). */
const val TICKET_SMS_NUMBER = "788"
private const val TARIFS_URL = "https://www.tpg.ch/fr/sms"

/** Un billet qu'on commande en envoyant [code] au 788. */
data class SmsTicket(val code: String, val title: String, val detail: String)

/** Codes publiés par les TPG (tpg.ch/sms). Les prix ne sont pas recopiés : ils changent, voir tpg.ch. */
val TICKET_GROUPS = listOf(
    "Billet 60 minutes · Tout Genève (zone 10)" to listOf(
        SmsTicket("tpg1", "Plein tarif", "Valable 60 minutes"),
        SmsTicket("tpg2", "Enfant 6–15 ans", "Demi-tarif, valable 60 minutes"),
        SmsTicket("tpg3", "Tarif réduit AVS / AI", "Valable 60 minutes"),
    ),
    "Carte journalière · Tout Genève (zone 10)" to listOf(
        SmsTicket("cj1", "Plein tarif", "Valable toute la journée"),
        SmsTicket("cj2", "Enfant 6–15 ans", "Valable toute la journée"),
        SmsTicket("cj3", "Tarif réduit AVS / AI", "Valable toute la journée"),
    ),
)

/**
 * Ouvre l'appli SMS avec le message prêt (« tpg1 » au 788). L'app n'envoie JAMAIS
 * le SMS elle-même : c'est toi qui appuies sur Envoyer (pas de permission SMS).
 */
fun openTicketSms(ctx: Context, code: String) {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$TICKET_SMS_NUMBER"))
        .putExtra("sms_body", code)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try { ctx.startActivity(intent) } catch (_: ActivityNotFoundException) { }
    ctx.getSharedPreferences("ticket", Context.MODE_PRIVATE).edit().putString("last", code).apply()
}

private fun lastTicket(ctx: Context): SmsTicket? {
    val code = ctx.getSharedPreferences("ticket", Context.MODE_PRIVATE).getString("last", null) ?: return null
    return TICKET_GROUPS.flatMap { it.second }.firstOrNull { it.code == code }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TicketScreen() {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf<SmsTicket?>(null) }
    var last by remember { mutableStateOf(lastTicket(context)) }

    confirm?.let { t ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            icon = { Icon(Icons.Filled.ConfirmationNumber, null) },
            title = { Text("${t.title} · « ${t.code} »") },
            text = {
                Text(
                    "Ton appli SMS va s'ouvrir avec « ${t.code} » prêt à envoyer au $TICKET_SMS_NUMBER.\n\n" +
                        "Le billet est facturé sur ta facture mobile dès que tu envoies le SMS. " +
                        "Tu le reçois par SMS en retour : attends-le avant de monter et montre-le au contrôle."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    openTicketSms(context, t.code)
                    last = t
                    confirm = null
                }) { Text("Ouvrir les SMS") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Annuler") } },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Ticket", fontWeight = FontWeight.Bold) }) },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "Billet par SMS : choisis ton billet, ton appli SMS s'ouvre avec le code prêt pour le $TICKET_SMS_NUMBER. " +
                                "Il est payé sur ta facture mobile et arrive par SMS en retour.",
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
            last?.let { t ->
                item { Section("Ton dernier billet") }
                item {
                    Card(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) { TicketRow(t, highlight = true) { confirm = t } }
                }
            }
            TICKET_GROUPS.forEach { (title, tickets) ->
                item { Section(title) }
                item {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                        tickets.forEachIndexed { i, t ->
                            if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp))
                            TicketRow(t) { confirm = t }
                        }
                    }
                }
            }
            item {
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TARIFS_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    },
                    modifier = Modifier.padding(8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Prix, autres zones et opérateurs compatibles sur tpg.ch")
                }
            }
            item {
                Text(
                    "Gebus n'est pas une app officielle des TPG : l'achat se fait directement auprès des TPG, par ton SMS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun TicketRow(t: SmsTicket, highlight: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Filled.ConfirmationNumber, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(t.title, fontWeight = FontWeight.SemiBold)
            Text(t.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            Text(t.code, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        }
        Icon(Icons.AutoMirrored.Filled.Send, if (highlight) "Racheter" else "Acheter", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
