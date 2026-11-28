package dev.dache.core.account

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.Profile
import dev.dache.core.model.Profiles
import dev.dache.core.model.ProviderId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okio.Path.Companion.toPath
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DataStoreAccountStoreTest {
    private fun newStore(): DataStoreAccountStore =
        DataStoreAccountStore.create(
            Files.createTempDirectory("dache-accounts").resolve("accounts.preferences_pb").toString(),
        )

    @Test
    fun startsWithTheDefaultProfileActive() =
        runTest {
            assertEquals(Profiles(), newStore().profiles.first())
        }

    @Test
    fun profilesAndTheActiveOnePersist() =
        runTest {
            val store = newStore()
            val work = Profile("work", "Work")

            store.updateProfiles { Profiles(it.all + work, work.id) }

            assertEquals(Profiles(listOf(Profile.DEFAULT, work), work.id), store.profiles.first())
        }

    @Test
    fun emptyingTheProfilesBringsBackTheDefault() =
        runTest {
            val store = newStore()

            store.updateProfiles { Profiles(emptyList(), "gone") }

            assertEquals(Profiles(), store.profiles.first())
        }

    @Test
    fun accountsWithoutAProfileReadAsTheDefaultOne() =
        runTest {
            val store = newStore()
            store.update { listOf(ConnectedAccount("a", ProviderId.NETLIFY, "me", profileId = "work")) }

            assertEquals(
                "work",
                store.accounts
                    .first()
                    .single()
                    .profileId,
            )
            // An account saved before profiles existed has no profileId in its JSON.
            val legacy = """[{"id":"b","providerId":"netlify","displayName":"me"}]"""
            assertEquals(Profile.DEFAULT_ID, Json.decodeFromString<List<ConnectedAccount>>(legacy).single().profileId)
        }

    @Test
    fun anAccountThatDoesNotReadIsSkippedAndKept() =
        runTest {
            val file = Files.createTempDirectory("dache-accounts").resolve("accounts.preferences_pb").toString()
            val dataStore = PreferenceDataStoreFactory.createWithPath(produceFile = { file.toPath() })
            // A readable account between one missing its required fields and something that isn't an account at all.
            dataStore.edit {
                it[stringPreferencesKey("accounts")] =
                    """[{"id":"b"},{"id":"a","providerId":"netlify","displayName":"me"},5]"""
            }
            val store = DataStoreAccountStore(dataStore)

            assertEquals(listOf("a"), store.accounts.first().map { it.id })

            store.update { it + ConnectedAccount("c", ProviderId.NETLIFY, "you") }
            assertEquals(listOf("a", "c"), store.accounts.first().map { it.id })
            val stored = dataStore.data.first()[stringPreferencesKey("accounts")].orEmpty()
            assertTrue("""{"id":"b"}""" in stored, stored)
        }

    @Test
    fun aValueThatIsNotJsonReadsAsNoAccounts() =
        runTest {
            val file = Files.createTempDirectory("dache-accounts").resolve("accounts.preferences_pb").toString()
            val dataStore = PreferenceDataStoreFactory.createWithPath(produceFile = { file.toPath() })
            dataStore.edit {
                it[stringPreferencesKey("accounts")] = "[{\"id\":"
                it[stringPreferencesKey("profiles")] = "not json"
            }
            val store = DataStoreAccountStore(dataStore)

            assertEquals(emptyList(), store.accounts.first())
            assertEquals(Profiles(), store.profiles.first())
        }

    @Test
    fun aFileThatIsNotPreferencesStartsOverEmpty() =
        runTest {
            val file = Files.createTempDirectory("dache-accounts").resolve("accounts.preferences_pb")
            // A length-delimited field that claims more bytes than there are.
            Files.write(file, byteArrayOf(0x0A, 0x7F, 0x01))

            assertEquals(emptyList(), DataStoreAccountStore.create(file.toString()).accounts.first())
        }
}
