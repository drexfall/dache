package dev.dache.core.alerts

import dev.dache.core.dashboard.latestPerWorkflow
import dev.dache.core.model.AlertCategory
import dev.dache.core.model.Profile
import dev.dache.core.model.Profiles
import dev.dache.core.model.ProviderId
import dev.dache.core.model.ProviderSnapshot
import dev.dache.core.model.ResourceKind
import dev.dache.core.model.ResourceRef
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Something a background check found that wasn't there last time. [key] identifies the problem, not the check:
 * the same failed deploy keeps its key, so it alerts once. [title] and [body] are plain text for a notification;
 * [ref] is the resource to open. [category] is what kind of problem it is, as [provider]'s plugin declared it, and
 * [profile] the profile whose check found it.
 */
data class Alert(
    val key: String,
    val category: AlertCategory,
    val provider: ProviderId,
    val title: String,
    val body: String,
    val ref: ResourceRef,
    val profile: Profile = Profile.DEFAULT,
) {
    /** [category]'s key, under which users turn it on and off. */
    val categoryKey: String get() = category.key(provider)
}

/**
 * One profile's background checks: whether they run, how often, and which alert categories notify. Off until the
 * user turns them on, which is also when platforms ask for permission to notify. [overrides] holds the user's
 * choices by [AlertCategory.key]; a category without one follows its plugin's default, so the categories of a
 * plugin installed later work without visiting settings. [intervalMinutes] is at least [MIN_INTERVAL_MINUTES], the
 * shortest period Android allows. Every profile with checks on is checked, each on its own interval.
 */
@Serializable(with = AlertSettingsSerializer::class)
data class AlertSettings(
    val enabled: Boolean = false,
    val intervalMinutes: Int = MIN_INTERVAL_MINUTES,
    val overrides: Map<String, Boolean> = emptyMap(),
) {
    val interval: Duration get() = intervalMinutes.coerceAtLeast(MIN_INTERVAL_MINUTES).minutes

    /** Whether [provider]'s [category] notifies: the user's choice for it, for every plugin's, or the default. */
    fun allows(
        category: AlertCategory,
        provider: ProviderId,
    ): Boolean =
        overrides[category.key(provider)]
            ?: overrides["$ANY_PROVIDER/${category.id}"]
            ?: category.enabledByDefault

    /** These settings with [provider]'s [category] turned [on]. */
    fun with(
        category: AlertCategory,
        provider: ProviderId,
        on: Boolean,
    ): AlertSettings = copy(overrides = overrides + (category.key(provider) to on))

    companion object {
        const val MIN_INTERVAL_MINUTES = 15
        val INTERVALS = listOf(15, 30, 60, 180)

        /** Stands for every provider in an override's key, as `*` in `*` + `/deployFailed`. */
        const val ANY_PROVIDER = "*"

        /**
         * Settings as builds before alert categories kept them: three kinds, each on or off for every provider.
         * A kind switched off becomes an override of its category for every plugin, the ones that declare it.
         */
        fun fromKinds(
            enabled: Boolean,
            intervalMinutes: Int,
            deploys: Boolean = true,
            monitors: Boolean = true,
            ci: Boolean = true,
        ): AlertSettings {
            val off =
                listOf(DEPLOY_FAILED to deploys, MONITOR_DOWN to monitors, CI_FAILED to ci)
                    .filterNot { (_, on) -> on }
                    .associate { (category, _) -> "$ANY_PROVIDER/$category" to false }
            return AlertSettings(enabled, intervalMinutes.coerceAtLeast(MIN_INTERVAL_MINUTES), off)
        }

        // The categories the registry's plugins declare for the kinds earlier builds had built in.
        internal const val DEPLOY_FAILED = "deployFailed"
        internal const val MONITOR_DOWN = "monitorDown"
        internal const val CI_FAILED = "ciFailed"
    }
}

/**
 * Reads settings in either shape: today's, with category overrides, or one written before alert categories, with
 * a switch per kind, as profiles' settings and shared setups were. Writes today's.
 */
internal object AlertSettingsSerializer : KSerializer<AlertSettings> {
    @Serializable
    private class Stored(
        val enabled: Boolean = false,
        val intervalMinutes: Int = AlertSettings.MIN_INTERVAL_MINUTES,
        val overrides: Map<String, Boolean>? = null,
        val deploys: Boolean = true,
        val monitors: Boolean = true,
        val ci: Boolean = true,
    )

    private val stored = Stored.serializer()

    override val descriptor: SerialDescriptor = stored.descriptor

    override fun serialize(
        encoder: Encoder,
        value: AlertSettings,
    ) = encoder.encodeSerializableValue(stored, Stored(value.enabled, value.intervalMinutes, value.overrides))

    override fun deserialize(decoder: Decoder): AlertSettings {
        val read = decoder.decodeSerializableValue(stored)
        return read.overrides?.let { AlertSettings(read.enabled, read.intervalMinutes, it) }
            ?: AlertSettings.fromKinds(read.enabled, read.intervalMinutes, read.deploys, read.monitors, read.ci)
    }
}

/** How often the platform has to wake for background checks: as often as the most frequent profile asks. */
data class AlertSchedule(
    val enabled: Boolean,
    val intervalMinutes: Int = AlertSettings.MIN_INTERVAL_MINUTES,
) {
    companion object {
        val OFF = AlertSchedule(enabled = false)

        /** The schedule [settings], one per profile, need: off when none has checks on. */
        fun of(settings: Collection<AlertSettings>): AlertSchedule {
            val on = settings.filter { it.enabled }
            return if (on.isEmpty()) OFF else AlertSchedule(true, on.minOf { it.interval.inWholeMinutes.toInt() })
        }
    }
}

/**
 * What one profile's last check saw. [reported] are the keys of every problem it found, alerting or not, so turning
 * a category on later doesn't replay old problems. [categories] are the category keys it knew, so a plugin's new
 * category records what is already wrong before it alerts. Null [checkedAt] means never.
 */
@Serializable
data class ProfileAlertState(
    val reported: Set<String> = emptySet(),
    val checkedAt: Instant? = null,
    val categories: Set<String> = emptySet(),
)

/** Every profile's alert settings, and what each profile's last check found. */
interface ProfileAlertStore {
    fun alertSettings(profileId: String): Flow<AlertSettings>

    /** The settings of each of [profileIds]. */
    fun alertSettings(profileIds: Collection<String>): Flow<Map<String, AlertSettings>>

    suspend fun setAlertSettings(
        profileId: String,
        settings: AlertSettings,
    )

    /** Each profile's last check, by profile id. A profile not in it hasn't been checked since checks went on. */
    suspend fun alertStates(): Map<String, ProfileAlertState>

    /** Replaces every profile's check state; a store keeping [legacyReported] lets it go here. */
    suspend fun setAlertStates(states: Map<String, ProfileAlertState>)

    /**
     * The problems reported before checks kept a state per profile, all profiles' together, or null when there are
     * none: the first check of each profile takes its own accounts' from these, so upgrading replays nothing.
     */
    suspend fun legacyReported(): Set<String>? = null

    /** Forgets the settings of every profile not in [profileIds], such as one that was deleted. */
    suspend fun keepProfiles(profileIds: Set<String>) = Unit
}

/** The schedule every profile in [profiles] needs, following profiles made and deleted. */
@OptIn(ExperimentalCoroutinesApi::class)
fun ProfileAlertStore.schedule(profiles: Flow<Profiles>): Flow<AlertSchedule> =
    profiles
        .map { it.all.map { profile -> profile.id } }
        .distinctUntilChanged()
        .flatMapLatest { ids -> alertSettings(ids) }
        .map { AlertSchedule.of(it.values) }
        .distinctUntilChanged()

/** The active profile's alert settings, for the pages that show and change them. */
interface AlertStore {
    val alertSettings: Flow<AlertSettings>

    suspend fun setAlertSettings(settings: AlertSettings)
}

/** [store] seen through the active profile in [profiles]: its settings, following every switch. */
class ActiveProfileAlertStore(
    private val store: ProfileAlertStore,
    private val profiles: Flow<Profiles>,
) : AlertStore {
    private val activeId = profiles.map { it.active.id }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    override val alertSettings: Flow<AlertSettings> = activeId.flatMapLatest { store.alertSettings(it) }

    override suspend fun setAlertSettings(settings: AlertSettings) = store.setAlertSettings(activeId.first(), settings)
}

/**
 * Every problem in [snapshot], an account of [provider], that one of [categories] describes. Each category
 * matches resources of its kind by status name: a site's latest deploy, a workflow's latest CI run, a monitor, a
 * server, a service resource of its service, or any certificate of a domain.
 */
fun currentProblems(
    provider: ProviderId,
    snapshot: ProviderSnapshot,
    categories: List<AlertCategory>,
): List<Alert> = categories.flatMap { category -> problems(provider, snapshot, category) }

private fun problems(
    provider: ProviderId,
    snapshot: ProviderSnapshot,
    category: AlertCategory,
): List<Alert> {
    val statuses = category.statuses

    fun alert(
        ref: ResourceRef,
        name: String,
        extra: String,
        details: List<String?>,
    ) = Alert(
        key = key(category.key(provider), ref, extra),
        category = category,
        provider = provider,
        title = "${category.label}: $name",
        body = (listOf(provider.displayName) + details).filterNot { it.isNullOrBlank() }.joinToString(" · "),
        ref = ref,
    )
    return when (category.kind) {
        ResourceKind.SITE ->
            snapshot.sites.mapNotNull { site ->
                site.latestDeployment?.takeIf { it.status.name in statuses }?.let { deploy ->
                    alert(site.ref, site.name, deploy.nativeId, listOf(deploy.branch, deploy.commitMessage))
                }
            }
        ResourceKind.CI_RUN ->
            snapshot.ciRuns.latestPerWorkflow().filter { it.status.name in statuses }.map { run ->
                alert(run.ref, run.displayName, run.nativeId, listOf(run.branch))
            }
        ResourceKind.MONITOR ->
            snapshot.monitors.filter { it.status.name in statuses }.map { alert(it.ref, it.name, "", listOf(it.url)) }
        ResourceKind.SERVER ->
            snapshot.servers.filter { it.status.name in statuses }.map { alert(it.ref, it.name, "", listOf(it.region)) }
        ResourceKind.SERVICE ->
            snapshot.services
                .filter { category.service == null || it.service == category.service }
                .filter { it.status?.name in statuses }
                .map { alert(it.ref, it.name, "", listOf(it.serviceLabel, it.detail)) }
        ResourceKind.DOMAIN ->
            snapshot.domains.flatMap { domain ->
                domain.certificates.filter { it.status.name in statuses }.map { certificate ->
                    alert(domain.ref, domain.name, certificate.nativeId, listOf(certificate.hosts.joinToString()))
                }
            }
        ResourceKind.DNS_RECORD, ResourceKind.WORKER -> emptyList()
    }
}

/** Category, then the account, so keys of an account that failed to refresh can be told apart. */
private fun key(
    category: String,
    ref: ResourceRef,
    extra: String,
): String = listOf(category, ref.accountId, ref.providerId.id, ref.kind.name, ref.nativeId, extra).joinToString("|")

/** The account a key belongs to. */
internal fun accountOf(key: String): String = key.split('|').getOrElse(1) { "" }

/** The kinds builds before alert categories reported, by their old names, with the categories they are now. */
private val LEGACY_KINDS =
    mapOf(
        "DEPLOY_FAILED" to AlertSettings.DEPLOY_FAILED,
        "MONITOR_DOWN" to AlertSettings.MONITOR_DOWN,
        "CI_FAILED" to AlertSettings.CI_FAILED,
    )

/** A key reported before alert categories, in today's form, `provider/category|…`; others come back as they are. */
internal fun migrateLegacyKey(key: String): String {
    val parts = key.split('|')
    val category = LEGACY_KINDS[parts.first()]
    val provider = parts.getOrNull(2)
    return if (category == null || provider == null) {
        key
    } else {
        (listOf("$provider/$category") + parts.drop(1)).joinToString("|")
    }
}

/**
 * A profile's first state from the keys reported before checks kept one per profile: the keys of its own
 * [accountIds], in today's form. The categories that stand for the kinds those builds alerted on are known already
 * for each of [providers], the profile's, so what was reported doesn't replay and what's new still alerts.
 */
internal fun legacyState(
    reported: Set<String>,
    accountIds: Set<String>,
    providers: Set<ProviderId>,
): ProfileAlertState {
    val keys = reported.filter { accountOf(it) in accountIds }.map(::migrateLegacyKey).toSet()
    val known = providers.flatMap { provider -> LEGACY_KINDS.values.map { "${provider.id}/$it" } }
    return ProfileAlertState(reported = keys, categories = known.toSet())
}

/** How check states are written down, by profile id. */
val alertStatesSerializer = MapSerializer(String.serializer(), ProfileAlertState.serializer())

/** How alert settings are written down, by profile id. */
val alertSettingsSerializer = MapSerializer(String.serializer(), AlertSettings.serializer())
