@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.valid7996.narcicgeteway.ui.servers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.*
import dev.valid7996.narcicgeteway.domain.config.LanternLocationStore
import dev.valid7996.narcicgeteway.domain.config.LanternProfile

@Composable
fun LanternSheet(
    initial: LanternProfile? = null,
    initialName: String = "",
    onDismiss: () -> Unit,
    onSave: (String, LanternProfile) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var serverTag by remember { mutableStateOf(initial?.serverTag ?: "") }
    var smartRouting by remember { mutableStateOf(initial?.smartRouting ?: false) }
    var blockAds by remember { mutableStateOf(initial?.blockAds ?: false) }
    var country by remember { mutableStateOf(initial?.country ?: "") }
    val locations by LanternLocationStore.locations.collectAsState()

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 5.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color.White.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.2f)),
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(Res.string.lantern_add_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = if (isDark) Color.White else Color(0xFF0F172A),
                modifier = Modifier.padding(vertical = 4.dp),
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(Res.string.manual_remark)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            // Location picker: Auto (empty tag, the core chooses) first, then
            // every location the core reported after its last connect. The
            // choice is saved in the profile and applied on the next connect;
            // if the picked server disappears from Lantern's config the core
            // session falls back to auto instead of failing.
            Text(
                stringResource(Res.string.lantern_location_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (isDark) Color.White else Color(0xFF0F172A),
            )
            LocationRow(
                label = stringResource(Res.string.lantern_location_auto),
                selected = serverTag.isBlank(),
                isDark = isDark,
            ) {
                serverTag = ""
                country = ""
            }
            locations.forEach { location ->
                LocationRow(
                    label = location.label,
                    selected = serverTag == location.tag,
                    isDark = isDark,
                ) {
                    serverTag = location.tag
                    country = location.countryCode.ifBlank { location.country }
                }
            }
            if (locations.isEmpty()) {
                Text(
                    stringResource(Res.string.lantern_location_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isDark) Color.White.copy(alpha = 0.6f) else Color(0xFF475569),
                )
            }
            // Manual tag stays as an escape hatch (and shows the picked tag).
            OutlinedTextField(
                value = serverTag,
                onValueChange = { serverTag = it },
                label = { Text(stringResource(Res.string.lantern_server_tag)) },
                supportingText = { Text(stringResource(Res.string.lantern_server_tag_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            SettingToggleRow(
                title = stringResource(Res.string.lantern_smart_routing_title),
                summary = stringResource(Res.string.lantern_smart_routing_summary),
                checked = smartRouting,
                onCheckedChange = { smartRouting = it },
            )
            SettingToggleRow(
                title = stringResource(Res.string.lantern_block_ads_title),
                summary = stringResource(Res.string.lantern_block_ads_summary),
                checked = blockAds,
                onCheckedChange = { blockAds = it },
            )

            Button(
                onClick = {
                    onSave(
                        name.trim(),
                        LanternProfile(
                            serverTag = serverTag.trim(),
                            country = country,
                            smartRouting = smartRouting,
                            blockAds = blockAds,
                        ),
                    )
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF007AFF),
                    contentColor = Color.White,
                ),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text(stringResource(Res.string.action_save), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun LocationRow(
    label: String,
    selected: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) Color(0xFF007AFF).copy(alpha = if (isDark) 0.22f else 0.12f)
                else Color.Transparent,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (isDark) Color.White else Color(0xFF0F172A),
        )
    }
}
