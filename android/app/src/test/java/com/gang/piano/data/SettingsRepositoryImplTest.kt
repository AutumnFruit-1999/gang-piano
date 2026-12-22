package com.gang.piano.data

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import com.gang.piano.data.repository.SettingsRepositoryImpl
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandColorScheme
import com.gang.piano.domain.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryImplTest {
    @get:Rule
    val tmpDir = TemporaryFolder()

    private fun repository(scope: CoroutineScope): SettingsRepositoryImpl =
        SettingsRepositoryImpl(
            PreferenceDataStoreFactory.create(
                scope = scope,
                // Android's FileStorage rename fallback cannot replace files on a Windows test host.
                storage =
                    OkioStorage(
                        fileSystem = FileSystem.SYSTEM,
                        serializer = PreferencesSerializer,
                        producePath = {
                            tmpDir.root
                                .resolve("settings.preferences_pb")
                                .absolutePath
                                .toPath()
                        },
                    ),
            ),
        )

    @Test
    fun `all settings survive a storage round trip`() =
        runTest {
            val repo = repository(backgroundScope)
            val settings =
                Settings(
                    defaultAudio = AudioSource.entries.last(),
                    fingeringDefault = false,
                    pedalDefault = false,
                    audioOffsetMs = 150,
                    audioOnDemand = true,
                    handColorScheme = HandColorScheme.entries.last(),
                    updateUrl = "https://piano.example",
                    importedVersion = 9,
                    sf2Filename = "grand.sf2",
                    libraryEntry = "recent",
                    libraryDifficulties = setOf("easy"),
                    libraryTags = setOf("classical"),
                    librarySort = "title",
                    libraryListMode = true,
                )

            repo.save(settings)

            assertEquals(settings, repo.load())
        }

    @Test
    fun `partial updates preserve the latest server audio and import settings`() =
        runTest {
            val repo = repository(backgroundScope)
            repo.save(Settings(updateUrl = "https://old.example"))
            repo.update { it.copy(libraryListMode = true) }
            repo.update {
                it.copy(updateUrl = "https://new.example", importedVersion = 7, sf2Filename = "grand.sf2")
            }

            val updated = repo.updateAndGet { it.copy(librarySort = "title") }

            assertEquals("https://new.example", updated.updateUrl)
            assertEquals(7, updated.importedVersion)
            assertEquals("grand.sf2", updated.sf2Filename)
            assertEquals(true, updated.libraryListMode)
            assertEquals("title", repo.load().librarySort)
        }

    @Test
    fun `concurrent updates transform the latest stored value without lost writes`() =
        runTest {
            val repo = repository(backgroundScope)
            repo.save(Settings(updateUrl = "https://piano.example"))

            coroutineScope {
                repeat(100) {
                    launch { repo.update { current -> current.copy(audioOffsetMs = current.audioOffsetMs + 1) } }
                }
            }

            assertEquals(100, repo.load().audioOffsetMs)
            assertEquals("https://piano.example", repo.load().updateUrl)
        }
}
