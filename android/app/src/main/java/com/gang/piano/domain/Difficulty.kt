package com.gang.piano.domain

import androidx.annotation.StringRes
import com.gang.piano.R
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * 曲谱难度等级，顺序即难度递增顺序（排序用 ordinal）。
 *
 * [CUSTOM] 表示用户导入曲，不参与"难度递增"排序，排在最后。
 * JSON 序列化使用 [key] 字符串（如 `"beginner"`）。
 */
@Serializable(with = DifficultySerializer::class)
enum class Difficulty(
    val key: String,
    @StringRes val labelRes: Int,
) {
    BEGINNER("beginner", R.string.library_difficulty_beginner),
    ELEMENTARY("elementary", R.string.library_difficulty_elementary),
    INTERMEDIATE("intermediate", R.string.library_difficulty_intermediate),
    ADVANCED("advanced", R.string.library_difficulty_advanced),
    CUSTOM("custom", R.string.library_difficulty_custom),
    ;

    companion object {
        /** 根据 JSON key 查找枚举值；未知 key 抛 [IllegalArgumentException]。 */
        fun ofKey(key: String): Difficulty =
            entries.firstOrNull { it.key == key }
                ?: throw IllegalArgumentException("未知难度：$key")

        /** 安全版本：未知 key 返回 null。 */
        fun ofKeyOrNull(key: String): Difficulty? = entries.firstOrNull { it.key == key }
    }
}

/** 将 [Difficulty] 序列化为 JSON 字符串 key（如 `"beginner"`）。 */
internal object DifficultySerializer : KSerializer<Difficulty> {
    override val descriptor = PrimitiveSerialDescriptor("Difficulty", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: Difficulty,
    ) = encoder.encodeString(value.key)

    override fun deserialize(decoder: Decoder): Difficulty = Difficulty.ofKey(decoder.decodeString())
}
