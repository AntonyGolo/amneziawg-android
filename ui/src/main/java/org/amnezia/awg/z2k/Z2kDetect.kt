package org.amnezia.awg.z2k

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Обёртка над Go-бинарником z2k-detect, упакованным в APK как
 * jniLibs/<abi>/libz2k_detect.so (Android распаковывает его в nativeLibraryDir,
 * откуда разрешён запуск; из app-data на Android 10+ exec заблокирован).
 *
 * classify измеряет, ЧЕМ оператор режет соединение, и подбирает приём обхода.
 * Пробы идут с устройства — то есть с точки зрения мобильного оператора.
 */
object Z2kDetect {
    private const val BINARY_NAME = "libz2k_detect.so"

    private val TARGET_RE = Regex("^[a-zA-Z0-9.-]+(:[0-9]{1,5})?$")

    data class ResponseInfo(val verdict: String, val reason: String)

    data class Result(
        val target: String,
        val verdict: String,
        val reason: String,
        val strategy: String?,
        val duration: String?,
        val boundary: Int?,
        val reassembles: Boolean?,
        val notes: List<String>,
        val response: ResponseInfo?,
        val raw: String,
    )

    /** Путь к исполняемому бинарнику в nativeLibraryDir, либо null если его нет для текущего ABI. */
    fun binaryFile(context: Context): File? {
        val dir = context.applicationInfo.nativeLibraryDir ?: return null
        val file = File(dir, BINARY_NAME)
        return if (file.exists() && file.canExecute()) file else null
    }

    fun isAvailable(context: Context): Boolean = binaryFile(context) != null

    /** Проверяет и нормализует цель host[:port]; null — недопустимый ввод. */
    fun normalizeTarget(input: String): String? {
        val target = input.trim().lowercase()
        if (!TARGET_RE.matches(target)) return null
        val port = target.substringAfter(':', "")
        if (port.isNotEmpty() && (port.toIntOrNull() ?: 0) !in 1..65535) return null
        return target
    }

    suspend fun classify(
        context: Context,
        target: String,
        hello: String = "modern",
        timeoutSeconds: Long = 180,
    ): Result = withContext(Dispatchers.IO) {
        val binary = binaryFile(context)
            ?: throw IllegalStateException("Диагностика недоступна на этом устройстве (нет бинарника для ABI)")

        val process = ProcessBuilder(
            binary.absolutePath,
            "classify", "-json", "-hello", hello, target,
        ).redirectErrorStream(false).start()

        val stdout = StringBuilder()
        val stderr = StringBuilder()
        val outThread = Thread { process.inputStream.bufferedReader().use { stdout.append(it.readText()) } }
            .apply { start() }
        val errThread = Thread { process.errorStream.bufferedReader().use { stderr.append(it.readText()) } }
            .apply { start() }

        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            throw IllegalStateException("Проверка прервана по таймауту")
        }
        outThread.join(2000)
        errThread.join(2000)

        val json = stdout.toString().trim()
        if (json.isEmpty()) {
            throw IllegalStateException(stderr.toString().trim().ifEmpty { "Пустой ответ z2k-detect" })
        }
        parse(json)
    }

    private fun parse(json: String): Result {
        val obj = JSONObject(json)
        val notes = ArrayList<String>()
        obj.optJSONArray("notes")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i).takeIf { it.isNotEmpty() }?.let { notes.add(it) }
            }
        }
        val response = obj.optJSONObject("response")?.let {
            ResponseInfo(it.optString("verdict"), it.optString("reason"))
        }
        return Result(
            target = obj.optString("target"),
            verdict = obj.optString("verdict"),
            reason = obj.optString("reason"),
            strategy = obj.optString("strategy").takeIf { it.isNotEmpty() },
            duration = obj.optString("duration").takeIf { it.isNotEmpty() },
            boundary = if (obj.has("boundary")) obj.optInt("boundary") else null,
            reassembles = if (obj.has("reassembles")) obj.optBoolean("reassembles") else null,
            notes = notes,
            response = response,
            raw = json,
        )
    }
}
