package com.gang.piano.data.repository

import android.content.Context
import com.gang.piano.data.remote.HttpClient
import com.gang.piano.di.IoDispatcher
import com.gang.piano.domain.AppError
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.SoundFontInfo
import com.gang.piano.domain.SoundFontState
import com.gang.piano.domain.repository.SoundFontRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject

/**
 * SF2 音色仓库。
 *
 * 下载流程（PLAN 任务 8 / 审查 F1 方案 A）：
 * 1. GET /app/soundfonts → 取 sha256 和 downloadUrl
 * 2. 下载到 cache/soundfont/<filename>.tmp（边下边算 SHA-256）
 * 3. 校验通过 → rename 到正式文件名
 * 4. 校验失败 → 删 tmp + AppError.SoundFontUnavailable
 */
@Suppress("TooManyFunctions")
class SoundFontRepositoryImpl
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val httpClient: HttpClient,
        private val json: Json,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : SoundFontRepository {
        private val _state = MutableStateFlow<SoundFontState>(SoundFontState.Unloaded)
        override val state: Flow<SoundFontState> = _state.asStateFlow()

        private val cacheDir: File
            get() = File(context.cacheDir, "soundfont").also { it.mkdirs() }

        override suspend fun available(): Outcome<List<SoundFontInfo>> {
            val result = httpClient.getText("/app/soundfonts")
            return when (result) {
                is Outcome.Failure -> result
                is Outcome.Success -> parseAvailable(result.value)
            }
        }

        @Suppress("ReturnCount") // 多个提前返回是错误检查链
        override suspend fun select(filename: String): Outcome<Unit> {
            val availResult = available()
            if (availResult is Outcome.Failure) return availResult

            val list = (availResult as Outcome.Success).value
            val info =
                list.firstOrNull { it.filename == filename }
                    ?: return Outcome.Failure(AppError.SoundFontUnavailable)

            val existing = File(cacheDir, filename)
            if (existing.exists() && existing.length() == info.size) {
                // 已缓存且大小匹配，验证 SHA-256
                if (info.sha256.isNotEmpty()) {
                    _state.value = SoundFontState.Verifying(filename)
                    val localSha = computeSha256(existing)
                    if (localSha == info.sha256) {
                        _state.value =
                            SoundFontState.Ready(
                                filename,
                                existing.absolutePath,
                                localSha,
                            )
                        return Outcome.Success(Unit)
                    }
                    Timber.w("缓存文件 SHA-256 不匹配，重新下载")
                    existing.delete()
                } else {
                    _state.value = SoundFontState.Ready(filename, existing.absolutePath)
                    return Outcome.Success(Unit)
                }
            }

            return download(info)
        }

        private suspend fun download(info: SoundFontInfo): Outcome<Unit> =
            withContext(ioDispatcher) {
                val tmpFile = File(cacheDir, "${info.filename}.tmp")
                val finalFile = File(cacheDir, info.filename)

                _state.value = SoundFontState.Downloading(info.filename, 0, info.size)

                val downloadUrl = info.downloadUrl.ifEmpty { "/app/soundfont/${info.filename}" }
                val result = httpClient.getBytes(downloadUrl)
                when (result) {
                    is Outcome.Failure -> {
                        _state.value = SoundFontState.Failed(info.filename, result.error)
                        result
                    }
                    is Outcome.Success -> {
                        val bytes = result.value
                        writeAndVerify(info, bytes, tmpFile, finalFile)
                    }
                }
            }

        @Suppress("ReturnCount")
        private fun writeAndVerify(
            info: SoundFontInfo,
            bytes: ByteArray,
            tmpFile: File,
            finalFile: File,
        ): Outcome<Unit> {
            // 写入 tmp 文件，同时计算 SHA-256
            val digest = MessageDigest.getInstance("SHA-256")
            FileOutputStream(tmpFile).use { out ->
                out.write(bytes)
                digest.update(bytes)
            }
            _state.value = SoundFontState.Downloading(info.filename, bytes.size.toLong(), info.size)

            // 校验大小
            if (tmpFile.length() != info.size) {
                tmpFile.delete()
                _state.value = SoundFontState.Failed(info.filename, AppError.SoundFontUnavailable)
                Timber.e("SF2 文件大小不匹配: expected=${info.size}, actual=${tmpFile.length()}")
                return Outcome.Failure(AppError.SoundFontUnavailable)
            }

            // 校验 SHA-256（如果服务器提供了）
            if (info.sha256.isNotEmpty()) {
                _state.value = SoundFontState.Verifying(info.filename)
                val actualSha = digest.digest().toHexString()
                if (actualSha != info.sha256) {
                    tmpFile.delete()
                    _state.value = SoundFontState.Failed(info.filename, AppError.SoundFontUnavailable)
                    Timber.e("SF2 SHA-256 校验失败: expected=${info.sha256}, actual=$actualSha")
                    return Outcome.Failure(AppError.SoundFontUnavailable)
                }
            }

            // 校验通过，rename 到正式文件
            tmpFile.renameTo(finalFile)
            val sha = info.sha256.ifEmpty { digest.digest().toHexString() }
            _state.value = SoundFontState.Ready(info.filename, finalFile.absolutePath, sha)
            Timber.i("SF2 下载完成: ${info.filename}, size=${info.size}")
            return Outcome.Success(Unit)
        }

        private fun parseAvailable(jsonText: String): Outcome<List<SoundFontInfo>> =
            try {
                val dtos = json.decodeFromString<List<SoundFontDto>>(jsonText)
                Outcome.Success(dtos.map { it.toDomain() })
            } catch (e: kotlinx.serialization.SerializationException) {
                Timber.e(e, "解析 /app/soundfonts 响应失败")
                Outcome.Failure(
                    AppError.Parse(
                        com.gang.piano.domain.ParseReason.OutOfRange(
                            field = "soundfonts",
                            value = jsonText.take(PREVIEW_LENGTH),
                            allowed = "JSON array of SoundFont objects",
                        ),
                    ),
                )
            }

        private suspend fun computeSha256(file: File): String =
            withContext(ioDispatcher) {
                val digest = MessageDigest.getInstance("SHA-256")
                file.inputStream().buffered().use { input ->
                    val buf = ByteArray(BUFFER_SIZE)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        digest.update(buf, 0, read)
                    }
                }
                digest.digest().toHexString()
            }

        private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }

        companion object {
            private const val BUFFER_SIZE = 8192
            private const val PREVIEW_LENGTH = 200
        }
    }

/** 与服务器 /app/soundfonts 返回对齐的 DTO。 */
@Serializable
private data class SoundFontDto(
    val filename: String,
    val size: Long,
    val label: String = "",
    val description: String = "",
    @SerialName("downloadUrl") val downloadUrl: String = "",
    val sha256: String = "",
) {
    fun toDomain() =
        SoundFontInfo(
            filename = filename,
            label = label,
            description = description,
            size = size,
            downloadUrl = downloadUrl,
            sha256 = sha256,
        )
}
