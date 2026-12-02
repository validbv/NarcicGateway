package dev.valid7996.narcicgeteway.ui.navigation

import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ic_nav_home
import dev.valid7996.narcicgeteway.shared.resources.ic_nav_home_filled
import dev.valid7996.narcicgeteway.shared.resources.ic_nav_servers
import dev.valid7996.narcicgeteway.shared.resources.ic_nav_servers_filled
import dev.valid7996.narcicgeteway.shared.resources.ic_settings
import dev.valid7996.narcicgeteway.shared.resources.nav_home
import dev.valid7996.narcicgeteway.shared.resources.nav_servers
import dev.valid7996.narcicgeteway.shared.resources.nav_settings
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

enum class TopDestination(
    val labelRes: StringResource,
    val icon: DrawableResource,
    val selectedIcon: DrawableResource = icon,
) {
    Home(Res.string.nav_home, Res.drawable.ic_nav_home, Res.drawable.ic_nav_home_filled),
    Servers(Res.string.nav_servers, Res.drawable.ic_nav_servers, Res.drawable.ic_nav_servers_filled),
    Settings(Res.string.nav_settings, Res.drawable.ic_settings, Res.drawable.ic_settings),
}
