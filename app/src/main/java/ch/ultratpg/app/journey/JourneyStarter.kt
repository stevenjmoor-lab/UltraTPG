package ch.ultratpg.app.journey

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ch.ultratpg.app.location.LocationHelper

/** Lance le suivi d'un trajet ; demande d'abord l'autorisation des notifications si besoin. */
@Composable
fun rememberJourneyStarter(): (Journey) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<Journey?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        pending?.let { j ->
            JourneyService.start(ctx, j)
            started(ctx, ok)
        }
        pending = null
    }
    return { j ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !LocationHelper.hasNotifications(ctx)) {
            pending = j
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            JourneyService.start(ctx, j)
            started(ctx, true)
        }
    }
}

private fun started(ctx: android.content.Context, notifications: Boolean) {
    Toast.makeText(
        ctx,
        if (notifications) "Trajet suivi : regarde tes notifications 🔔" else "Active les notifications de Gebus pour l'alerte de descente",
        Toast.LENGTH_LONG,
    ).show()
}
