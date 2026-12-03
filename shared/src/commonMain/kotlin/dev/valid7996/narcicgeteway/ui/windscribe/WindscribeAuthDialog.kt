package dev.valid7996.narcicgeteway.ui.windscribe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime

@Composable
fun WindscribeAuthDialogHost(
    repository: ConfigRepository? = null,
    onAuthCompleteAndConnect: () -> Unit,
) {
    var activePrompt by remember { mutableStateOf<WindscribeRuntime.AuthPromptRequest?>(null) }

    LaunchedEffect(Unit) {
        WindscribeRuntime.authPrompts.collect { req ->
            activePrompt = req
        }
    }

    val prompt = activePrompt ?: return
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val surfaceColor = if (isDark) Color(0xFF151822) else Color(0xFFFDFDFE)
    val cardColor = if (isDark) Color(0xFF1E2231) else Color(0xFFF2F4F8)

    AlertDialog(
        onDismissRequest = { activePrompt = null },
        shape = RoundedCornerShape(18.dp),
        containerColor = surfaceColor,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "اتصال با حساب Windscribe",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = prompt.reason ?: "برای اتصال به ${prompt.serverName} وارد حساب Windscribe شوید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WindscribeManagementPanel(
                    cardColor = cardColor,
                    repository = repository,
                    showConnectionOptionsExpanded = false,
                    onAuthenticated = {
                        val shouldConnect = prompt.autoConnectAfterAuth
                        activePrompt = null
                        if (shouldConnect) onAuthCompleteAndConnect()
                    },
                )
            }
        },
        confirmButton = {
            if (WindscribeRuntime.hasUsableAccount()) {
                TextButton(
                    onClick = {
                        val shouldConnect = prompt.autoConnectAfterAuth
                        activePrompt = null
                        if (shouldConnect) onAuthCompleteAndConnect()
                    },
                ) {
                    Text("اتصال با حساب فعلی", fontWeight = FontWeight.SemiBold, color = WINDSCRIBE_ACCENT)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { activePrompt = null }) {
                Text("بستن")
            }
        },
    )
}
