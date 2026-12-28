package com.app.shadetube.playback

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.app.shadetube.AppGraph
import com.app.shadetube.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.security.SecureRandom

internal data class DailyCredits(val limit: Double, val remaining: Double, val day: Long) {
    fun covers(search: Boolean) = remaining >= (if (search) 1.25 else 1.0)
    val used get() = limit - remaining
    companion object {
        fun parse(json: JsonElement?, limitHeader: String?, remainingHeader: String?, day: Long): DailyCredits? {
            val body = json?.get("data")?.takeIf { it is kotlinx.serialization.json.JsonObject } ?: json
            val limit = limitHeader?.toDoubleOrNull() ?: body.double("dailyLimit", body.double("limit", -1.0))
            val left = remainingHeader?.toDoubleOrNull() ?: body.double("remaining",
                limit - body.double("usageToday", body.double("used", -1.0)))
            return if (limit.isFinite() && limit > 0 && left in 0.0..limit) DailyCredits(limit, left, day) else null
        }
    }
}

// A playback request and its upgrade can overlap. Share just that work and a short-lived result.
internal class PaidLookup<T>(private val clock: () -> Long = System::nanoTime) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val calls = linkedMapOf<String, Pair<Long, Deferred<T>>>()
    @Synchronized fun clear() {
        calls.values.forEach { it.second.cancel() }
        calls.clear()
    }
    suspend fun get(id: String, load: suspend () -> T): T {
        val job = synchronized(this) {
            val now = clock()
            calls.entries.removeAll { it.value.second.isCompleted && now - it.value.first >= 60_000_000_000L }
            calls[id]?.second ?: scope.async { load() }.also {
                calls[id] = now to it
                if (calls.size > 32) calls.entries.firstOrNull { e -> e.value.second.isCompleted }?.let { e -> calls.remove(e.key) }
            }
        }
        return job.await()
    }
}

internal object Muzo {
    const val HOST = "data.kouzu.in"
    private const val BASE = "https://data.kouzu.in"
    private const val REDIRECT = "com.realsujal.blank://muzo/callback"
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    private val client by lazy { AudioAddon.client.newBuilder().callTimeout(10, java.util.concurrent.TimeUnit.SECONDS).build() }
    private val calls = PaidLookup<DirectStream?>()
    val balance = MutableStateFlow<DailyCredits?>(null)
    val message = MutableStateFlow("")
    @Volatile private var updatedAt = 0L
    fun recentlyChecked() = balance.value?.day == day && System.nanoTime() - updatedAt in 0L..30_000_000_000L
    private var owner = ""
    private var pending: Triple<String, String, Long>? = null
    private val day get() = System.currentTimeMillis() / 86400000L
    fun tracks(response: JsonElement): List<JsonElement> {
        val rows = listOf(response["tracks"], response["data"]["tracks"], response["data"], response)
            .firstOrNull { it.isArray }?.arr.orEmpty()
        return rows.take(100).map { row ->
            val credits = row["artists"].arr.mapNotNull { artist ->
                artist.str("name").ifBlank { artist.stringOrNull.orEmpty() }.takeIf { it.isNotBlank() }
            }
            jsonOf("id" to row.str("id").ifBlank { row.str("videoId") },
                "title" to row.str("title").ifBlank { row.str("name") },
                "artist" to row.str("artist").ifBlank { credits.joinToString(", ") },
                "duration" to row.long("duration", row.long("durationMs", row.long("durationSeconds"))))
        }
    }

    fun manifest(url: HttpUrl) = url.host == HOST && url.port == 443 &&
        url.pathSegments.size == 3 && url.pathSegments.first() == "addon" && url.pathSegments.last() == "manifest.json" &&
        url.pathSegments[1].matches(Regex("[A-Za-z0-9_-]{8,512}")) && url.query == null

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE)
    private fun random() = encode(ByteArray(32).also { SecureRandom().nextBytes(it) })

    fun login(context: Context) {
        val state = random()
        val verifier = random()
        pending = Triple(state, verifier, android.os.SystemClock.elapsedRealtime())
        val uri = Uri.parse(BASE + "/api/connect/authorize").buildUpon()
            .appendQueryParameter("app", "Blank").appendQueryParameter("state", state)
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
            .build()
        message.value = "Complete sign-in in your browser."
        try { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        catch (_: Exception) { pending = null; message.value = "Open Muzo in a browser and use your manifest link." }
    }

    fun callback(uri: Uri?): Boolean {
        if (uri == null || uri.scheme != "com.realsujal.blank" || uri.authority != "muzo" || uri.path != "/callback") return false
        val session = pending
        if (session == null || session.first != uri.getQueryParameter("state") ||
            android.os.SystemClock.elapsedRealtime() - session.third > 600000L) {
            message.value = "Sign-in expired. Connect again."
            return true
        }
        pending = null
        val code = uri.getQueryParameter("code")
        if (code.isNullOrBlank()) { message.value = "Sign-in cancelled."; return true }
        scope.launch {
            message.value = "Verifying account…"
            try {
                val source = withContext(Dispatchers.IO) {
                    val body = jsonOf("code" to code, "redirect_uri" to REDIRECT, "code_verifier" to session.second)
                    val request = Request.Builder().url(BASE + "/api/connect/token")
                        .post(body.toString().toRequestBody("application/json".toMediaType())).build()
                    val key = client.newCall(request).execute().use {
                        check(it.isSuccessful)
                        val result = parseJsonOrNull(it.body.string())
                        result.str("apiKey").ifBlank { result.str("api_key") }
                    }
                    require(key.matches(Regex("[A-Za-z0-9_-]{8,512}")))
                    val account = AudioAddon.add(BASE + "/addon/" + key + "/manifest.json")
                    refresh(account)
                    account
                }
                SettingsStore.update { insert(it, source) }
                AppGraph.player.sourcesChanged()
                message.value = "Connected"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message.value = "Could not link account. Use your Muzo manifest link instead." }
        }
        return true
    }

    fun insert(settings: Settings, source: AudioSource): Settings {
        val fresh = settings.audioSources.none { it.isMuzo }
        fun shift(p: Int) = if (fresh && p != Int.MAX_VALUE) p + 1 else p
        return settings.copy(audioSources = listOf(source) + settings.audioSources.filterNot { it.isMuzo },
            jioPosition = shift(settings.jioPosition), youtubePosition = shift(settings.youtubePosition))
    }

    @Synchronized fun clear() {
        owner = ""
        pending = null
        balance.value = null
        message.value = ""
        calls.clear()
    }

    @Synchronized fun record(url: HttpUrl, credits: DailyCredits?) {
        if (url.host == HOST && url.pathSegments.firstOrNull() == "addon" && url.pathSegments.getOrNull(1) == owner && credits != null) {
            updatedAt = System.nanoTime()
            balance.value = credits
        }
    }

    suspend fun refresh(source: AudioSource) = withContext(Dispatchers.IO) {
        val url = AddonSecret.open(source.secret).toHttpUrl()
        require(manifest(url))
        val key = url.pathSegments[1]
        val req = Request.Builder().url(BASE + "/api/v1/user/usage").header("X-API-Key", key).build()
        val credits = client.newCall(req).execute().use {
            check(it.isSuccessful)
            DailyCredits.parse(parseJsonOrNull(it.body.string()), it.header("X-RateLimit-Limit"), it.header("X-RateLimit-Remaining"), day)
        }
        synchronized(this@Muzo) {
            owner = key
            updatedAt = System.nanoTime()
            balance.value = credits
        }
    }

    fun checkBudget(url: HttpUrl, search: Boolean) {
        if (url.host == HOST && balance.value?.let { it.day == day && !it.covers(search) } == true)
            throw AudioAddon.SourceFailure("Insufficient daily credits")
    }

    suspend fun lookup(url: HttpUrl, id: String, load: suspend () -> DirectStream?): DirectStream? {
        synchronized(this) {
            if (owner != url.pathSegments[1]) { owner = url.pathSegments[1]; balance.value = null }
        }
        return calls.get(id + ":" + day) {
            if (balance.value?.let { it.day == day && it.remaining < 1 } == true)
                throw AudioAddon.SourceFailure("Daily credits exhausted")
            load()
        }
    }
}
