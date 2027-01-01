package dev.valid7996.narcicgeteway.domain.config

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Decoy222 must reach the core's own dialer. A fragment dialerProxy in front
 * of it, or a finalmask fragment splitting the ClientHello above it, makes
 * the decoy inert, so generated configs drop only those fragment pieces for
 * Decoy222 profiles. The saved profile itself is left untouched.
 */
internal object Decoy222Config {
    fun isDecoy222(dialMode: String?): Boolean =
        dialMode
            ?.split(';')
            ?.any { it.trim().startsWith("Decoy222.") }
            ?: false

    fun withoutFragmentMasks(mask: JsonObject?): JsonObject? {
        if (mask == null) return null
        val tcp = mask["tcp"] as? JsonArray ?: return mask
        val kept = tcp.filterNot { element ->
            val type = ((element as? JsonObject)?.get("type") as? JsonPrimitive)?.contentOrNull
            type.equals("fragment", ignoreCase = true)
        }
        if (kept.size == tcp.size) return mask
        val out = mask.toMutableMap()
        if (kept.isEmpty()) out.remove("tcp") else out["tcp"] = JsonArray(kept)
        return JsonObject(out).takeIf { it.isNotEmpty() }
    }
}
