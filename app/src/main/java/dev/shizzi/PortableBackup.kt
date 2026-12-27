package dev.shizzi

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object BackupFormat {
    private val magic = "SHIZZI01".toByteArray()
    private const val LIMIT = 32 * 1024 * 1024

    private fun cipher(mode: Int, password: CharArray, header: ByteArray): Cipher {
        require(password.size >= 12)
        val spec = PBEKeySpec(password, header.copyOfRange(8, 24), 600_000, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header.copyOfRange(24, 36)))
                updateAAD(header)
            }
        } finally {
            key.fill(0)
        }
    }

    fun seal(root: JSONObject, password: CharArray): ByteArray {
        val bytes = root.toString().toByteArray()
        require(bytes.size <= LIMIT)
        val header = magic + ByteArray(28).also { SecureRandom().nextBytes(it) }
        return header + cipher(Cipher.ENCRYPT_MODE, password, header).doFinal(bytes)
    }

    fun open(input: InputStream, password: CharArray): JSONObject {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32768)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(out.size() + n <= LIMIT + 52)
            out.write(buffer, 0, n)
        }
        val bytes = out.toByteArray()
        require(bytes.size > 52 && bytes.copyOfRange(0, 8).contentEquals(magic))
        val plain = cipher(Cipher.DECRYPT_MODE, password, bytes.copyOfRange(0, 36))
            .doFinal(bytes, 36, bytes.size - 36)
        return JSONObject(plain.toString(Charsets.UTF_8))
    }

    // Compare decoded structures, independent of JSON object key order.
    fun equivalent(a: Any?, b: Any?): Boolean = when {
        a is JSONObject && b is JSONObject -> a.length() == b.length() &&
            a.keys().asSequence().all { b.has(it) && equivalent(a.get(it), b.get(it)) }
        a is JSONArray && b is JSONArray -> a.length() == b.length() &&
            (0 until a.length()).all { equivalent(a.get(it), b.get(it)) }
        a is Number && b is Number -> a.toString() == b.toString()
        else -> a == b
    }

    fun validateState(raw: JSONObject): CybercafeState {
        val state = decodeCybercafeState(raw.toString())
        val roundTrip = JSONObject(encodeCybercafeState(state))
        when (raw.getInt("schemaVersion")) {
            5 -> {
                require(!raw.has("credit"))
                roundTrip.remove("credit")
                roundTrip.put("schemaVersion", 5)
            }
            6 -> state.validateCredit()
            else -> error("Version de sauvegarde non prise en charge.")
        }
        require(equivalent(raw, roundTrip))
        val hash = Regex("[0-9a-fA-F]{64}")
        val rounds = setOf(0, CybercafeSecurity.PIN_KDF_ITERATIONS)
        for (a in state.accounts.values) {
            require(a.pinHash.matches(hash) && a.pinSalt.isNotEmpty() && a.pinKdfIterations in rounds)
            require(a.dataBalanceBytes >= 0 && a.totalUpBytes >= 0 && a.totalDownBytes >= 0)
        }
        with(state.remoteAdmin) {
            require(passwordKdfIterations in rounds)
            if (enabled) require(passwordHash.matches(hash) && passwordSalt.isNotEmpty())
        }
        return state
    }
}

internal class PortableBackup(private val app: App) {
    private val store get() = app.cybercafeStore
    private val messages = File(app.filesDir, "shizzi-messaging-v1.json")
    private val journal = File(app.noBackupFilesDir, "restore-pending.json")

    private fun snapshot(): JSONObject = JSONObject()
        .put("version", 1)
        .put("database", JSONObject(encodeCybercafeState(store.state.value)))
        .put("folders", JSONArray(MediaFolderStore.encodeSnapshot(MediaFolderStore.load(app))))
        .put("mediaEnabled", MediaPrefs.isEnabled(app))
        .put("chat", if (messages.exists()) JSONObject(messages.readText()) else JSONObject.NULL)

    private fun validate(root: JSONObject): CybercafeState {
        require(root.getInt("version") == 1 && root.get("mediaEnabled") is Boolean && root.has("chat"))
        val folders = root.getJSONArray("folders")
        val decoded = MediaFolderStore.decodeSnapshot(folders.toString())
        require(decoded.distinctBy { it.id }.size == decoded.size)
        require(BackupFormat.equivalent(folders, JSONArray(MediaFolderStore.encodeSnapshot(decoded))))
        if (!root.isNull("chat")) {
            val chat = root.getJSONObject("chat")
            require(MessagingStore(File(app.cacheDir, "unused-backup-reader")).validSnapshot(chat))
        }
        return BackupFormat.validateState(root.getJSONObject("database"))
    }

    fun export(password: CharArray): ByteArray {
        val root = synchronized(store) {
            check(!SessionService.isRunning)
            snapshot()
        }
        validate(root)
        return BackupFormat.seal(root, password)
    }

    private fun atomicWrite(file: File, bytes: ByteArray) {
        val target = AtomicFile(file)
        val output = target.startWrite()
        try {
            output.write(bytes)
            target.finishWrite(output)
        } catch (e: Exception) {
            target.failWrite(output)
            throw e
        }
        check(file.readBytes().contentEquals(bytes))
    }

    private fun applySnapshot(root: JSONObject, state: CybercafeState) {
        if (root.isNull("chat")) {
            if (messages.exists()) check(messages.delete())
        } else atomicWrite(messages, root.getJSONObject("chat").toString().toByteArray())
        check(app.getSharedPreferences("shizzi_media", 0).edit()
            .putBoolean("enabled", root.getBoolean("mediaEnabled"))
            .putString("folders_v2", root.getJSONArray("folders").toString()).commit())
        MediaIndex.invalidateAfterRestore(app)
        store.restorePortable(state)
    }

    fun recover() {
        if (!journal.exists()) return
        val previous = JSONObject(journal.readText())
        applySnapshot(previous, decodeCybercafeState(previous.getJSONObject("database").toString()))
        check(journal.delete())
    }

    fun restore(input: InputStream, password: CharArray) {
        val root = BackupFormat.open(input, password)
        val state = validate(root)
        synchronized(store) {
            check(!SessionService.isRunning && !journal.exists())
            val previous = snapshot()
            atomicWrite(journal, previous.toString().toByteArray())
            try {
                check(!SessionService.isRunning)
                applySnapshot(root, state)
                check(journal.delete())
            } catch (e: Exception) {
                recover()
                throw e
            }
        }
    }
}
