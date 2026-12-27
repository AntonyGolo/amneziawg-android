package org.amnezia.awg.router

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import org.amnezia.awg.router.core.CommandResult
import org.amnezia.awg.router.core.CommandRunner
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.security.MessageDigest

/** Отпечаток ключа хоста в виде SHA-256 через двоеточия (как в ssh-keygen). */
object HostKeyFingerprint {
    fun of(key: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key)
        return digest.joinToString(":") { "%02x".format(it) }.uppercase()
    }
}

class HostKeyChangedException(message: String) : Exception(message)

/**
 * SSH-транспорт на JSch (чистый Java, без NDK).
 *
 * Проверка ключа хоста — TOFU: при первом подключении отпечаток запоминается,
 * при последующих изменениях подключение прерывается до отправки пароля.
 */
class SshTransport(
    private val host: String,
    private val port: Int,
    private val username: String,
    private val password: String,
    private val expectedHostKey: String? = null,
    private val connectTimeoutMs: Int = 10_000,
    private val commandTimeoutMs: Int = 30_000,
) : CommandRunner, Closeable {

    private var session: Session? = null
    private var detectedFingerprint: String = ""
    private var keyMismatch = false

    val hostKeyFingerprint: String
        get() = detectedFingerprint

    private inner class TofuRepository : HostKeyRepository {
        override fun check(host: String, key: ByteArray): Int {
            val fingerprint = HostKeyFingerprint.of(key)
            if (expectedHostKey.isNullOrEmpty()) {
                detectedFingerprint = fingerprint
                return HostKeyRepository.OK
            }
            if (expectedHostKey.equals(fingerprint, ignoreCase = true)) {
                detectedFingerprint = fingerprint
                return HostKeyRepository.OK
            }
            keyMismatch = true
            return HostKeyRepository.CHANGED
        }

        override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit
        override fun remove(host: String?, type: String?) = Unit
        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
        override fun getKnownHostsRepositoryID(): String = "goloai-routers"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }

    fun connect() {
        if (session?.isConnected == true) return
        val jsch = JSch()
        jsch.hostKeyRepository = TofuRepository()
        val created = jsch.getSession(username, host, port)
        created.setPassword(password)
        created.setConfig("StrictHostKeyChecking", "yes")
        created.setConfig("PreferredAuthentications", "password,keyboard-interactive")
        created.userInfo = object : UserInfo {
            override fun getPassphrase(): String? = null
            override fun getPassword(): String = password
            override fun promptPassword(message: String?): Boolean = true
            override fun promptPassphrase(message: String?): Boolean = false
            override fun promptYesNo(message: String?): Boolean = true
            override fun showMessage(message: String?) = Unit
        }
        try {
            created.connect(connectTimeoutMs)
        } catch (e: Throwable) {
            if (keyMismatch) {
                throw HostKeyChangedException(
                    "Ключ хоста роутера изменился. Ожидался отпечаток ${expectedHostKey.orEmpty()}."
                )
            }
            throw e
        }
        if (keyMismatch) {
            created.disconnect()
            throw HostKeyChangedException("Ключ хоста роутера изменился.")
        }
        session = created
    }

    override fun run(command: String): CommandResult = run(command, feedPager = false)

    /**
     * [feedPager] — для длинных ответов CLI Keenetic, которые он отдаёт постранично:
     * шлём пробелы, чтобы пейджер пролистал вывод до конца (пробел само по себе не команда).
     */
    fun run(command: String, feedPager: Boolean): CommandResult {
        val active = session ?: throw IllegalStateException("SSH-соединение не установлено")
        if (!active.isConnected) throw IllegalStateException("SSH-соединение закрыто")
        val channel = active.openChannel("exec") as ChannelExec
        var feeder: Thread? = null
        try {
            channel.setCommand(command)
            val stderr = ByteArrayOutputStream()
            channel.setErrStream(stderr)
            val input = channel.inputStream
            channel.connect(commandTimeoutMs)
            if (feedPager) feeder = startPagerFeeder(channel)
            val stdout = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                stdout.write(buffer, 0, read)
            }
            // Даём каналу закрыться, чтобы получить код возврата.
            val deadline = System.currentTimeMillis() + 3_000
            while (!channel.isClosed && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            val exit = channel.exitStatus
            return CommandResult(
                exitCode = if (exit < 0) 0 else exit,
                stdout = stdout.toString("UTF-8"),
                stderr = stderr.toString("UTF-8"),
            )
        } finally {
            feeder?.interrupt()
            runCatching { channel.disconnect() }
        }
    }

    private fun startPagerFeeder(channel: ChannelExec): Thread = Thread {
        runCatching {
            val out = channel.outputStream
            var sent = 0
            while (!channel.isClosed && sent < 400) {
                Thread.sleep(150)
                out.write(' '.code)
                out.flush()
                sent++
            }
        }
    }.apply {
        isDaemon = true
        start()
    }

    override fun close() {
        runCatching { session?.disconnect() }
        session = null
    }
}
