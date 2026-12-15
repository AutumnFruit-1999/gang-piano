package com.gang.piano.data

import com.gang.piano.data.repository.LegacySettings
import com.gang.piano.data.repository.toDomain
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandColorScheme
import com.gang.piano.domain.Settings
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 迁移逻辑的纯函数测试。Context/DataStore 部分不在这里实例化——
 * 迁移的关键语义（旧值映射、枚举化、非法 key 报错）都在 toDomain 里。
 */
class SettingsRepositoryImplTest {
    private fun legacy(
        audio: String = "demo",
        handColor: String = "blue_orange",
        url: String = "",
        offset: Int = 0,
    ) = LegacySettings(
        defaultAudio = audio,
        fingeringDefault = true,
        pedalDefault = false,
        audioOffsetMs = offset,
        updateUrl = url,
        importedVersion = 7,
        audioOnDemand = true,
        handColorScheme = handColor,
        sf2Filename = "grand.sf2",
    )

    @Test
    fun `旧值存在时迁移到 domain 枚举`() {
        val settings =
            legacy(
                audio = "accompaniment",
                handColor = "green_purple",
                url = "http://x",
                offset = 120,
            ).toDomain()
        assertEquals(AudioSource.ACCOMPANIMENT, settings.defaultAudio)
        assertEquals(HandColorScheme.GREEN_PURPLE, settings.handColorScheme)
        assertEquals("http://x", settings.updateUrl)
        assertEquals(120, settings.audioOffsetMs)
        assertEquals(7, settings.importedVersion)
        assertEquals(true, settings.audioOnDemand)
        assertEquals("grand.sf2", settings.sf2Filename)
    }

    @Test
    fun `旧值为默认值时得到默认 Settings`() {
        val allDefault =
            LegacySettings(
                defaultAudio = "demo",
                fingeringDefault = true,
                pedalDefault = true,
                audioOffsetMs = 0,
                updateUrl = "",
                importedVersion = 0,
                audioOnDemand = false,
                handColorScheme = "blue_orange",
                sf2Filename = "",
            )
        assertEquals(Settings(), allDefault.toDomain())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `非法的音源 key 迁移时抛异常而不是静默默认`() {
        legacy(audio = "bogus").toDomain()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `非法的配色 key 迁移时抛异常而不是静默默认`() {
        legacy(handColor = "bogus").toDomain()
    }
}
