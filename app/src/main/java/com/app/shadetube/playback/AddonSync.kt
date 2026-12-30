package com.app.shadetube.playback

import android.content.Context
import com.app.shadetube.AppGraph
import com.app.shadetube.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object AddonSync {
    private const val url = "https://blank-addon-sync.personal-flac.workers.dev/v1/addons"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private lateinit var prefs: android.content.SharedPreferences
    val status = MutableStateFlow("Off")
    val connected = MutableStateFlow(false)
    private val network by lazy { okhttp3.OkHttpClient.Builder().followRedirects(false).build() }
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()
    fun generate() = encoder.encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })
    private fun derive(key: String, purpose: String): ByteArray {
        val raw = decoder.decode(key)
        require(raw.size == 32 && encoder.encodeToString(raw) == key)
        return MessageDigest.getInstance("SHA-256").digest(purpose.toByteArray() + raw)
    }

    private fun crypt(key: String, data: String, encrypt: Boolean): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val aes = SecretKeySpec(derive(key, "blank-v1-data"), "AES")
        if (encrypt) {
            cipher.init(Cipher.ENCRYPT_MODE, aes)
            return encoder.encodeToString(cipher.iv + cipher.doFinal(data.toByteArray()))
        }
        val bytes = decoder.decode(data)
        cipher.init(Cipher.DECRYPT_MODE, aes, GCMParameterSpec(128, bytes, 0, 12))
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }

    private fun request(key: String, method: String, rev: Long = 0, body: String? = null): String {
        val token = derive(key, "blank-v1-auth").joinToString("") { "%02x".format(it) }
        val req = Request.Builder().url(url).header("Authorization", "Bearer " + token)
            .header("If-Match", rev.toString()).method(method, body?.toRequestBody()).build()
        return network.newCall(req).execute().use {
            if (!it.isSuccessful) throw SyncError(when (it.code) {
                404 -> "Account not found. Check your key."
                409 -> "Newer backup exists. Disconnect and restore with your key."
                429 -> "Too many requests. Retry later."
                413 -> "Add-ons exceed backup size limit."
                else -> "Sync unavailable. Retry later."
            })
            it.body?.string().orEmpty()
        }
    }

    private class SyncError(message: String) : Exception(message)
    private fun snapshot(s: Settings) = jsonOf(
        "sourceOrderVersion" to 1, "youtubeEnabled" to s.youtubeEnabled,
        "youtubePosition" to s.youtubePosition, "jioPosition" to s.jioPosition,
        "jioSaavn" to s.jioSaavn, "audioSources" to JsonArray(s.audioSources.map { it.json() })
    ).toString()

    private fun transport(s: Settings) = snapshot(s.copy(audioSources = s.audioSources.map {
        it.copy(secret = AddonSecret.open(it.secret))
    }))

    private fun fingerprint(s: Settings) = encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(snapshot(s).toByteArray()))
    private fun savedKey() = AddonSecret.open(requireNotNull(prefs.getString("key", null)))
    private fun save(key: String, rev: Long, s: Settings) {
        check(prefs.edit().putString("key", AddonSecret.seal(key)).putLong("rev", rev)
            .putString("hash", fingerprint(s)).commit())
        connected.value = true
        status.value = "Synced"
    }

    private fun runSync(action: suspend () -> Unit) {
        scope.launch {
            lock.withLock {
                try { action() }
                catch (e: SyncError) { status.value = e.message.orEmpty() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { status.value = "Sync failed. Check your key and connection." }
            }
        }
    }

    fun start(context: Context) {
        prefs = context.getSharedPreferences("blank_sync", Context.MODE_PRIVATE)
        connected.value = prefs.contains("key") && runCatching { savedKey() }.isSuccess
        scope.launch {
            SettingsStore.flow.map(::snapshot).distinctUntilChanged().collect {
                if (connected.value) sync()
            }
        }
    }

    fun sync() = runSync {
        if (!connected.value) return@runSync
        val s = SettingsStore.current
        val key = savedKey()
        if (fingerprint(s) == prefs.getString("hash", null)) {
            status.value = "Local changes saved"
            return@runSync
        }
        status.value = "Saving…"
        save(key, request(key, "PUT", prefs.getLong("rev", 0), crypt(key, transport(s), true)).toLong(), s)
    }

    fun connect(key: String, create: Boolean) = runSync {
        if (connected.value) return@runSync
        status.value = "Connecting…"
        val before = SettingsStore.current
        if (create) {
            save(key, request(key, "PUT", 0, crypt(key, transport(before), true)).toLong(), before)
        } else {
            val response = JSONObject(request(key, "GET"))
            val raw = crypt(key, response.getString("payload"), false)
            val restored = Settings.fromJson(requireNotNull(parseJsonOrNull(raw)))
            val rows = restored.audioSources.map { it.copy(secret = AddonSecret.seal(it.secret)) }
            withContext(Dispatchers.Main) {
                check(snapshot(before) == snapshot(SettingsStore.current))
                SettingsStore.update { it.copy(audioSources = rows, jioSaavn = restored.jioSaavn,
                    jioPosition = restored.jioPosition, youtubeEnabled = restored.youtubeEnabled,
                    youtubePosition = restored.youtubePosition) }
                SettingsStore.flush()
                AppGraph.player.sourcesChanged()
            }
            save(key, response.getLong("revision"), before.copy(audioSources = rows, jioSaavn = restored.jioSaavn,
                jioPosition = restored.jioPosition, youtubeEnabled = restored.youtubeEnabled,
                youtubePosition = restored.youtubePosition))
        }
        sync()
    }

    fun disconnect(delete: Boolean) = runSync {
        if (delete) request(savedKey(), "DELETE")
        prefs.edit().clear().commit()
        connected.value = false
        status.value = "Off"
    }
}
