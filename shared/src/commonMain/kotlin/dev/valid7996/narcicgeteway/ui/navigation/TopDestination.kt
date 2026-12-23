package dev.valid7996.narcicgeteway.ui.navigation

import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt_outline
import dev.valid7996.narcicgeteway.shared.resources.ic_nav_home
import dev.valid7996.narcicgeteway.shared.resources.ic_nav_home_filled
import dev.valid7996.narcicgeteway.shared.resources.ic_nav_servers
import dev.valid7996.narcicgeteway.shared.resources.ic_nav_servers_filled
import dev.valid7996.narcicgeteway.shared.resources.ic_settings
import dev.valid7996.narcicgeteway.shared.resources.nav_engines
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
    Engines(Res.string.nav_engines, Res.drawable.ic_bolt_outline, Res.drawable.ic_bolt),
    Settings(Res.string.nav_settings, Res.drawable.ic_settings, Res.drawable.ic_settings),
}
