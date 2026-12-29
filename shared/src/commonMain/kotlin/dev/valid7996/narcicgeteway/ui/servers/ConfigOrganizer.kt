package dev.valid7996.narcicgeteway.ui.servers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.action_cancel
import dev.valid7996.narcicgeteway.shared.resources.action_save
import dev.valid7996.narcicgeteway.shared.resources.ic_check
import dev.valid7996.narcicgeteway.shared.resources.ic_close
import dev.valid7996.narcicgeteway.shared.resources.ic_edit
import dev.valid7996.narcicgeteway.ui.components.NrgChip
import dev.valid7996.narcicgeteway.ui.components.NrgIconTile
import dev.valid7996.narcicgeteway.ui.components.NrgInsetDivider
import dev.valid7996.narcicgeteway.ui.components.NrgIcons
import dev.valid7996.narcicgeteway.ui.theme.NrgSheetShape
import dev.valid7996.narcicgeteway.ui.components.nrgPressScale
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.NrgTileShape
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// ──────────────────────────────────────────────────────────────────────────────────────
//  Favorites + manual groups for configs (4.4.0)
//
//  Stored as one JSON blob under the existing engine-UI preference slot, exactly like
//  `EngineAutoStore`, so no domain or repository change is needed. A profile id maps to at most
//  one manual group; favorites are an independent set.
// ──────────────────────────────────────────────────────────────────────────────────────

@Serializable
internal data class PersistedOrganizer(
    val favorites: List<String> = emptyList(),
    val groups: List<String> = emptyList(),
    val assignment: Map<String, String> = emptyMap(),
)

internal data class ConfigOrganizerState(
    val favorites: Set<String> = emptySet(),
    val groups: List<String> = emptyList(),
    val assignment: Map<String, String> = emptyMap(),
) {
    fun isFavorite(id: String): Boolean = id in favorites
    fun groupName(id: String): String? = assignment[id]?.takeIf { it in groups }
    fun membersOf(group: String): List<String> = assignment.filterValues { it == group }.keys.toList()
}

internal object ConfigOrganizerStore {
    private const val PREF_KEY = "config_organizer_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun load(repository: ConfigRepository): ConfigOrganizerState {
        val raw = repository.getEngineUiPref(PREF_KEY) ?: return ConfigOrganizerState()
        val decoded = runCatching { json.decodeFromString(PersistedOrganizer.serializer(), raw) }.getOrNull()
            ?: return ConfigOrganizerState()
        val groups = decoded.groups.distinct()
        return ConfigOrganizerState(
            favorites = decoded.favorites.toSet(),
            groups = groups,
            assignment = decoded.assignment.filterValues { it in groups },
        )
    }

    fun save(repository: ConfigRepository, state: ConfigOrganizerState) {
        val payload = PersistedOrganizer(
            favorites = state.favorites.toList(),
            groups = state.groups,
            assignment = state.assignment,
        )
        repository.putEngineUiPref(PREF_KEY, json.encodeToString(payload))
    }
}

/** Observable organizer handle shared by the servers list and every card. */
internal class ConfigOrganizer(
    initial: ConfigOrganizerState,
    private val commit: (ConfigOrganizerState) -> Unit,
) {
    var state by mutableStateOf(initial)
        private set

    private fun update(transform: (ConfigOrganizerState) -> ConfigOrganizerState) {
        val next = transform(state)
        state = next
        commit(next)
    }

    fun toggleFavorite(id: String) = update { s ->
        s.copy(favorites = if (id in s.favorites) s.favorites - id else s.favorites + id)
    }

    fun isFavorite(id: String): Boolean = state.isFavorite(id)
    fun groupName(id: String): String? = state.groupName(id)

    fun createGroup(name: String): String? {
        val clean = name.trim().replace(Regex("""\s+"""), " ")
        if (clean.isEmpty() || clean in state.groups) return null
        update { it.copy(groups = it.groups + clean) }
        return clean
    }

    fun renameGroup(old: String, newName: String): Boolean {
        val clean = newName.trim().replace(Regex("""\s+"""), " ")
        if (clean.isEmpty() || (clean != old && clean in state.groups) || old !in state.groups) return false
        update { s ->
            s.copy(
                groups = s.groups.map { if (it == old) clean else it },
                assignment = s.assignment.mapValues { (_, g) -> if (g == old) clean else g },
            )
        }
        return true
    }

    fun deleteGroup(name: String) = update { s ->
        s.copy(groups = s.groups - name, assignment = s.assignment.filterValues { it != name })
    }

    fun moveGroup(name: String, delta: Int) = update { s ->
        val list = s.groups.toMutableList()
        val i = list.indexOf(name)
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i >= 0 && i != j) {
            list.removeAt(i)
            list.add(j, name)
        }
        s.copy(groups = list)
    }

    fun assign(id: String, group: String?) = update { s ->
        val next = s.assignment.toMutableMap()
        if (group == null || group !in s.groups) next.remove(id) else next[id] = group
        s.copy(assignment = next)
    }
}

@Composable
internal fun rememberConfigOrganizer(repository: ConfigRepository): ConfigOrganizer {
    return remember(repository) {
        ConfigOrganizer(initial = ConfigOrganizerStore.load(repository)) { next ->
            ConfigOrganizerStore.save(repository, next)
        }
    }
}

/** Which slice of the servers list is shown. Persisted as a plain string key. */
internal sealed interface OrganizerFilter {
    data object All : OrganizerFilter
    data object Favorites : OrganizerFilter
    data class Group(val name: String) : OrganizerFilter

    fun key(): String = when (this) {
        All -> "all"
        Favorites -> "fav"
        is Group -> "g:$name"
    }

    companion object {
        fun fromKey(key: String?, groups: List<String>): OrganizerFilter = when {
            key == "fav" -> Favorites
            key != null && key.startsWith("g:") -> key.removePrefix("g:").takeIf { it in groups }?.let { Group(it) } ?: All
            else -> All
        }
    }
}

internal fun List<dev.valid7996.narcicgeteway.domain.config.VpnProfile>.applyOrganizerFilter(
    filter: OrganizerFilter,
    organizer: ConfigOrganizer,
): List<dev.valid7996.narcicgeteway.domain.config.VpnProfile> = when (filter) {
    OrganizerFilter.All -> this
    OrganizerFilter.Favorites -> filter { organizer.isFavorite(it.id) }
    is OrganizerFilter.Group -> filter { organizer.groupName(it.id) == filter.name }
}

/** Row of chips: ★ Favorites, each manual group, and a "+" to manage groups. */
@Composable
internal fun OrganizerFilterBar(
    organizer: ConfigOrganizer,
    filter: OrganizerFilter,
    totalCount: Int,
    onFilterChange: (OrganizerFilter) -> Unit,
    onManageGroups: () -> Unit,
    modifier: Modifier = Modifier,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    val state = organizer.state
    val favoriteCount = state.favorites.size
    val hasAnything = favoriteCount > 0 || state.groups.isNotEmpty()

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "org-fav") {
            NrgChip(
                label = tr("Favorites", "موردعلاقه‌ها", "المفضلة", "Favoritos", "Избранное", "收藏") + if (favoriteCount > 0) " · $favoriteCount" else "",
                selected = filter == OrganizerFilter.Favorites,
                onClick = { onFilterChange(if (filter == OrganizerFilter.Favorites) OrganizerFilter.All else OrganizerFilter.Favorites) },
                palette = palette,
                selectedBg = palette.favorite,
                leading = {
                    Icon(
                        imageVector = if (filter == OrganizerFilter.Favorites) NrgIcons.Star else NrgIcons.StarOutline,
                        contentDescription = null,
                        tint = if (filter == OrganizerFilter.Favorites) palette.onChipSelected else palette.favorite,
                        modifier = Modifier.size(14.dp),
                    )
                },
            )
        }
        items(state.groups, key = { "org-g-$it" }) { name ->
            val count = state.membersOf(name).size
            val selected = filter == OrganizerFilter.Group(name)
            NrgChip(
                label = name + if (count > 0) " · $count" else "",
                selected = selected,
                onClick = { onFilterChange(if (selected) OrganizerFilter.All else OrganizerFilter.Group(name)) },
                palette = palette,
                selectedBg = palette.group,
                leading = {
                    Icon(
                        imageVector = NrgIcons.Folder,
                        contentDescription = null,
                        tint = if (selected) Color.White else palette.group,
                        modifier = Modifier.size(14.dp),
                    )
                },
            )
        }
        item(key = "org-manage") {
            NrgChip(
                label = tr("Groups", "گروه‌ها", "المجموعات", "Grupos", "Группы", "分组"),
                selected = false,
                onClick = onManageGroups,
                palette = palette,
                leading = {
                    Icon(
                        imageVector = NrgIcons.FolderPlus,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                },
            )
        }
        if (hasAnything && filter != OrganizerFilter.All) {
            item(key = "org-clear") {
                NrgChip(
                    label = tr("Show all", "نمایش همه", "عرض الكل", "Mostrar todo", "Показать все", "显示全部"),
                    selected = false,
                    onClick = { onFilterChange(OrganizerFilter.All) },
                    palette = palette,
                )
            }
        }
    }
}

/** Bottom sheet: pick / change / remove the manual group of one config, or create a new group. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupAssignSheet(
    profileId: String,
    profileName: String,
    organizer: ConfigOrganizer,
    onDismiss: () -> Unit,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    var newName by remember { mutableStateOf("") }
    val current = organizer.groupName(profileId)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.cardElevated,
        shape = NrgSheetShape,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
        ) {
            Text(
                text = tr("Add to group", "افزودن به گروه", "إضافة إلى مجموعة", "Añadir a grupo", "Добавить в группу", "添加到分组"),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
            )
            Text(
                text = profileName,
                fontSize = 12.5.sp,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(14.dp))

            GroupPickRow(
                label = tr("No group", "بدون گروه", "بدون مجموعة", "Sin grupo", "Без группы", "不分组"),
                selected = current == null,
                palette = palette,
                onClick = { organizer.assign(profileId, null); onDismiss() },
            )
            organizer.state.groups.forEach { name ->
                NrgInsetDivider(insetStart = 14.dp, insetEnd = 14.dp, palette = palette)
                GroupPickRow(
                    label = name,
                    selected = current == name,
                    palette = palette,
                    onClick = { organizer.assign(profileId, name); onDismiss() },
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            tr("New group name", "نام گروه جدید", "اسم مجموعة جديدة", "Nombre del grupo", "Имя группы", "新分组名称"),
                            color = palette.textTertiary,
                        )
                    },
                    shape = NrgTileShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.chipBg,
                        unfocusedContainerColor = palette.chipBg,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.hairline,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        cursorColor = palette.accent,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = CircleShape,
                    color = palette.accent,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = newName.isNotBlank()) {
                            val created = organizer.createGroup(newName)
                            if (created != null) {
                                organizer.assign(profileId, created)
                                newName = ""
                                onDismiss()
                            }
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = NrgIcons.FolderPlus,
                            contentDescription = null,
                            tint = palette.onAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.action_cancel), color = palette.textSecondary)
            }
        }
    }
}

@Composable
private fun GroupPickRow(
    label: String,
    selected: Boolean,
    palette: NaturalPalette,
    onClick: () -> Unit,
) {
    val interaction = androidx.compose.foundation.interaction.MutableInteractionSource()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .nrgPressScale(interaction, pressedScale = 0.985f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = palette.group,
                unselectedColor = palette.textTertiary,
            ),
        )
        Text(
            text = label,
            fontSize = 14.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) palette.textPrimary else palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(painterResource(Res.drawable.ic_check), contentDescription = null, tint = palette.group, modifier = Modifier.size(18.dp))
        }
    }
}

/** Bottom sheet: create / rename / reorder / delete manual groups. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OrganizerManageSheet(
    organizer: ConfigOrganizer,
    onDismiss: () -> Unit,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.cardElevated,
        shape = NrgSheetShape,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
        ) {
            Text(
                text = tr("Manual groups", "گروه‌های دستی", "المجموعات اليدوية", "Grupos manuales", "Ручные группы", "手动分组"),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
            )
            Text(
                text = tr(
                    "Group configs your way. Tap a group name on the Servers screen to filter by it.",
                    "کانفیگ‌ها را به دلخواه گروه کنید. برای فیلتر، نام گروه را در صفحه سرورها بزنید.",
                    "نظّم الإعدادات في مجموعاتك. اضغط اسم المجموعة في شاشة الخوادم للتصفية.",
                    "Agrupa configs a tu manera. Toca un grupo en Servidores para filtrar.",
                    "Распределяйте конфиги по своим группам. Нажмите группу на экране серверов для фильтра.",
                    "按自己的方式分组配置。在服务器页面点击分组名即可筛选。",
                ),
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = palette.textSecondary,
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )

            if (organizer.state.groups.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(NrgTileShape)
                        .background(palette.chipBg)
                        .padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tr("No groups yet — create the first one below.", "هنوز گروهی نساخته‌اید — اولین گروه را زیر بسازید.", "لا توجد مجموعات بعد — أنشئ الأولى أدناه.", "Aún no hay grupos; crea el primero abajo.", "Групп пока нет — создайте первую ниже.", "还没有分组，在下方创建第一个。"),
                        fontSize = 13.sp,
                        color = palette.textSecondary,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            organizer.state.groups.forEachIndexed { index, name ->
                val count = organizer.state.membersOf(name).size
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NrgIconTile(icon = NrgIcons.Folder, tint = palette.group, size = 34.dp, palette = palette)
                    Column(Modifier.weight(1f)) {
                        if (renaming == name) {
                            OutlinedTextField(
                                value = renameText,
                                onValueChange = { renameText = it },
                                singleLine = true,
                                shape = NrgTileShape,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = palette.chipBg,
                                    unfocusedContainerColor = palette.chipBg,
                                    focusedBorderColor = palette.accent,
                                    unfocusedBorderColor = palette.hairline,
                                    focusedTextColor = palette.textPrimary,
                                    unfocusedTextColor = palette.textPrimary,
                                    cursorColor = palette.accent,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(
                                text = name,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = tr("$count config(s)", "$count کانفیگ", "$count إعداد", "$count config(s)", "Конфигов: $count", "$count 个配置"),
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                            )
                        }
                    }
                    if (renaming == name) {
                        TextButton(onClick = {
                            organizer.renameGroup(name, renameText)
                            renaming = null
                        }) { Text(stringResource(Res.string.action_save), color = palette.accent) }
                        TextButton(onClick = { renaming = null }) {
                            Icon(painterResource(Res.drawable.ic_close), contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        TextButton(
                            onClick = { organizer.moveGroup(name, -1) },
                            enabled = index > 0,
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        ) {
                            Text("↑", color = if (index > 0) palette.textSecondary else palette.textTertiary, fontSize = 16.sp)
                        }
                        TextButton(
                            onClick = { organizer.moveGroup(name, 1) },
                            enabled = index < organizer.state.groups.lastIndex,
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        ) {
                            Text("↓", color = if (index < organizer.state.groups.lastIndex) palette.textSecondary else palette.textTertiary, fontSize = 16.sp)
                        }
                        TextButton(
                            onClick = { renameText = name; renaming = name },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        ) {
                            Icon(painterResource(Res.drawable.ic_edit), contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                        }
                        TextButton(
                            onClick = { organizer.deleteGroup(name) },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        ) {
                            Icon(painterResource(Res.drawable.ic_close), contentDescription = null, tint = palette.danger, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            tr("New group name", "نام گروه جدید", "اسم مجموعة جديدة", "Nombre del grupo", "Имя группы", "新分组名称"),
                            color = palette.textTertiary,
                        )
                    },
                    shape = NrgTileShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.chipBg,
                        unfocusedContainerColor = palette.chipBg,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.hairline,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        cursorColor = palette.accent,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = CircleShape,
                    color = palette.accent,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = newName.isNotBlank()) {
                            if (organizer.createGroup(newName) != null) newName = ""
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = NrgIcons.FolderPlus,
                            contentDescription = null,
                            tint = palette.onAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.action_cancel), color = palette.textSecondary)
            }
        }
    }
}
