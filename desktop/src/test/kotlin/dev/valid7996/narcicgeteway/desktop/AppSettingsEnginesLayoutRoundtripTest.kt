package dev.valid7996.narcicgeteway.desktop

import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.EnginesLayout
import dev.valid7996.narcicgeteway.domain.model.HomeTheme
import dev.valid7996.narcicgeteway.domain.model.SettingsTileLayout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppSettingsEnginesLayoutRoundtripTest {
    @Test
    fun enginesLayoutDefaultsToTwoColumnsAndAllSettingsFieldsRoundtrip() {
        assertEquals(EnginesLayout.TwoColumns, AppSettings().enginesLayout)

        val original = AppSettings(
            enginesLayout = EnginesLayout.SingleColumn,
            settingsTileLayout = SettingsTileLayout.HorizontalCards,
            homeTheme = HomeTheme.Lotus,
            doubleColumnDisplay = false,
            serverGridColumns = 2,
        )
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val encoded = json.encodeToString(AppSettings.serializer(), original)
        val encodedObject = Json.parseToJsonElement(encoded).jsonObject

        assertEquals(AppSettings.serializer().descriptor.elementsCount, encodedObject.size)
        assertTrue("enginesLayout" in encodedObject)
        assertEquals(original, json.decodeFromString(AppSettings.serializer(), encoded))
    }
}
