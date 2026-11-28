package dev.dache.plugin.api

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

object ManifestJson {
    /** The newest manifest schema version this build understands. Version 2 added `alerts`. */
    const val CURRENT_VERSION = 2

    /** The oldest version still read; plugins installed before a version bump keep working. */
    const val MIN_VERSION = 1

    /** The first version that may declare `alerts`. */
    const val ALERTS_VERSION = 2

    /** Strict: unknown keys are errors, so a typo in a manifest fails loudly instead of being ignored. */
    val json =
        Json {
            ignoreUnknownKeys = false
            classDiscriminator = "type"
            prettyPrint = true
            encodeDefaults = false
        }

    /** @throws SerializationException when [text] is not a structurally valid manifest. */
    fun decode(text: String): PluginManifest = json.decodeFromString(PluginManifest.serializer(), text)

    fun encode(manifest: PluginManifest): String = json.encodeToString(PluginManifest.serializer(), manifest)
}
