package dev.dache.app.desktop

import dev.dache.core.alerts.AlertSettings
import dev.dache.core.alerts.ProfileAlertState
import dev.dache.core.alerts.ProfileAlertStore
import dev.dache.core.alerts.alertStatesSerializer
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The headless check's alert state. Settings come from the app's store, which only the app writes; what each
 * profile's checks found lives in its own file, which only the check writes, so the two processes never write the
 * same DataStore. Builds before states were kept per profile wrote one reported key per line; such a file is
 * [legacyReported], until the first check writes its states over it.
 */
class HeadlessAlertStore(
    private val settings: ProfileAlertStore,
    private val file: File,
) : ProfileAlertStore {
    override fun alertSettings(profileId: String): Flow<AlertSettings> = settings.alertSettings(profileId)

    override fun alertSettings(profileIds: Collection<String>): Flow<Map<String, AlertSettings>> =
        settings.alertSettings(profileIds)

    override suspend fun setAlertSettings(
        profileId: String,
        settings: AlertSettings,
    ) = this.settings.setAlertSettings(profileId, settings)

    /** Empty when the file can't be read, such as one cut short; the next check writes a whole one over it. */
    override suspend fun alertStates(): Map<String, ProfileAlertState> =
        text()
            ?.takeIf(::isStates)
            ?.let { runCatching { json.decodeFromString(alertStatesSerializer, it) }.getOrNull() }
            .orEmpty()

    override suspend fun setAlertStates(states: Map<String, ProfileAlertState>) {
        val temp = File(file.parentFile, file.name + ".tmp").toPath()
        try {
            Files.writeString(temp, json.encodeToString(alertStatesSerializer, states))
            // File.renameTo fails on Windows whenever the target exists; Files.move replaces it in one step.
            try {
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    override suspend fun legacyReported(): Set<String>? =
        text()
            ?.takeUnless(::isStates)
            ?.lines()
            ?.filter { it.isNotBlank() }
            ?.toSet()

    private fun text(): String? = file.takeIf { it.isFile }?.readText()

    private fun isStates(text: String): Boolean = text.trimStart().startsWith("{")

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
