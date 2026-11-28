package dev.dache.plugin.fixtures

import dev.dache.core.model.ProviderId
import dev.dache.core.provider.DevOpsProvider
import dev.dache.core.security.TokenVault
import dev.dache.plugin.api.PluginManifest
import dev.dache.plugin.runtime.LoadResult
import dev.dache.plugin.runtime.ManifestLoader
import dev.dache.plugin.runtime.RequestLogger
import dev.dache.plugin.runtime.providerFor
import io.ktor.client.HttpClient

/**
 * Copies of the registry's plugins, for tests: the app ships none. Their manifests live in
 * `plugin-fixtures/manifests`; the published ones live in the dache-plugins registry.
 */
object FixturePlugins {
    /** Every fixture manifest, by file name. */
    val json: Map<String, String> get() = fixtureManifestJson

    /** Every fixture manifest. One that fails validation is a bug in the fixture, so this throws. */
    val manifests: List<PluginManifest> by lazy {
        fixtureManifestJson.map { (name, json) ->
            when (val result = ManifestLoader.load(json)) {
                is LoadResult.Loaded -> result.manifest
                is LoadResult.Invalid -> error("Fixture manifest $name is invalid: ${result.problems}")
            }
        }
    }

    /** A provider for each fixture manifest. */
    fun providers(
        vault: TokenVault,
        client: HttpClient,
        logger: RequestLogger = RequestLogger.None,
    ): Map<ProviderId, DevOpsProvider> =
        manifests.associate { manifest ->
            val provider = providerFor(manifest, vault, client, logger)
            provider.id to provider
        }
}
