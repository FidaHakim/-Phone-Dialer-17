package com.example.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "PublicOnlineTranslator"

data class PublicTranslationResult(
    val translatedText: String,
    val detectedSourceCode: String?,
    val providerName: String
)

/**
 * Free, keyless public HTTP + Public Fast AI translation engine with hedged parallel race:
 * 1. In-memory LRU cache (512 phrases) for sub-millisecond instant repeats
 * 2. Google Translate public GTX endpoint (instant single-trip + auto language detection)
 * 3. Public Fast AI (`text.pollinations.ai` keyless `openai-fast` model)
 * 4. Lingva public translate proxy & MyMemory REST API
 *
 * Zero API keys and zero Firebase dependencies.
 */
object PublicOnlineTranslator {

    private val client = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(3500, TimeUnit.MILLISECONDS)
        .writeTimeout(2500, TimeUnit.MILLISECONDS)
        .build()

    private val translationCache = object : LruCache<String, PublicTranslationResult>(4096) {}

    private val langNameToIso = mapOf(
        "english" to "en",
        "bangla" to "bn",
        "bengali" to "bn",
        "urdu" to "ur",
        "arabic" to "ar",
        "hindi" to "hi",
        "spanish" to "es",
        "french" to "fr",
        "german" to "de",
        "chinese" to "zh-CN",
        "japanese" to "ja",
        "turkish" to "tr",
        "portuguese" to "pt",
        "korean" to "ko",
        "italian" to "it",
        "russian" to "ru"
    )

    private val isoToDisplayName = mapOf(
        "en" to "English",
        "bn" to "Bangla",
        "ur" to "Urdu",
        "ar" to "Arabic",
        "hi" to "Hindi",
        "es" to "Spanish",
        "fr" to "French",
        "de" to "German",
        "zh-cn" to "Chinese",
        "zh" to "Chinese",
        "ja" to "Japanese",
        "tr" to "Turkish",
        "pt" to "Portuguese",
        "ko" to "Korean",
        "it" to "Italian",
        "ru" to "Russian"
    )

    fun toIsoCode(languageName: String): String {
        return langNameToIso[languageName.lowercase().trim()] ?: "en"
    }

    fun isNetworkConnected(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    suspend fun translate(
        text: String,
        sourceLanguage: String,
        targetLanguage: String
    ): PublicTranslationResult? = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@withContext null

        val srcIso = toIsoCode(sourceLanguage)
        val tgtIso = toIsoCode(targetLanguage)
        if (srcIso == tgtIso) {
            return@withContext PublicTranslationResult(trimmed, srcIso, "Direct")
        }

        val cacheKey = "$srcIso|$tgtIso|${trimmed.lowercase()}"
        synchronized(translationCache) {
            translationCache.get(cacheKey)?.let { return@withContext it }
        }

        OfflineDictionaryTranslator.lookupLearnedExact(trimmed, sourceLanguage, targetLanguage)?.let { cachedMem ->
            val memResult = PublicTranslationResult(cachedMem, srcIso, "AI Memory")
            synchronized(translationCache) {
                translationCache.put(cacheKey, memResult)
            }
            return@withContext memResult
        }

        val res = raceTranslationProviders(
            text = trimmed,
            srcIso = srcIso,
            tgtIso = tgtIso,
            useAutoSlOnGtx = false
        )
        if (res != null) {
            synchronized(translationCache) {
                translationCache.put(cacheKey, res)
            }
        }
        res
    }

    /**
     * Auto-detects whether [text] belongs to [otherPersonLang] or [myLang] and translates
     * to the opposite party's language using hedged parallel public translation + Public Fast AI.
     */
    suspend fun translateAuto(
        text: String,
        otherPersonLang: String,
        myLang: String
    ): Pair<Boolean, PublicTranslationResult>? = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@withContext null

        val otherIso = toIsoCode(otherPersonLang)
        val myIso = toIsoCode(myLang)
        if (otherIso == myIso) {
            return@withContext true to PublicTranslationResult(trimmed, otherIso, "Direct")
        }

        // Fast local script/stopword hint sets direction cleanly in 1 round-trip
        val localDetectedBase = OfflineDictionaryTranslator.detectLanguage(trimmed).substringBefore('_')
        val otherBase = otherIso.substringBefore('-')
        val myBase = myIso.substringBefore('-')

        val initialGuessFromOther = when {
            localDetectedBase == myBase -> false
            localDetectedBase == otherBase -> true
            else -> true
        }
        val firstTarget = if (initialGuessFromOther) myIso else otherIso
        val guessSrc = if (initialGuessFromOther) otherIso else myIso

        val autoCacheKey = "auto|$otherBase|$myBase|${trimmed.lowercase()}"
        synchronized(translationCache) {
            translationCache.get(autoCacheKey)?.let { cached ->
                val detectedBase = cached.detectedSourceCode.orEmpty().lowercase().substringBefore('-')
                val cachedFromOther = when {
                    detectedBase == myBase -> false
                    detectedBase == otherBase -> true
                    else -> initialGuessFromOther
                }
                return@withContext cachedFromOther to cached
            }
        }

        val firstTry = raceTranslationProviders(
            text = trimmed,
            srcIso = guessSrc,
            tgtIso = firstTarget,
            useAutoSlOnGtx = true
        ) ?: return@withContext null

        val detectedIso = firstTry.detectedSourceCode.orEmpty().lowercase().substringBefore('-')
        val actuallyFromOther = when {
            detectedIso == myBase -> false
            detectedIso == otherBase -> true
            else -> initialGuessFromOther
        }
        val expectedTarget = if (actuallyFromOther) myIso else otherIso
        val finalResult = if (expectedTarget == firstTarget) {
            firstTry
        } else {
            raceTranslationProviders(
                text = trimmed,
                srcIso = detectedIso.ifBlank { guessSrc },
                tgtIso = expectedTarget,
                useAutoSlOnGtx = false
            ) ?: firstTry
        }

        synchronized(translationCache) {
            translationCache.put(autoCacheKey, finalResult)
        }
        actuallyFromOther to finalResult
    }

    /**
     * Launches Google GTX immediately and hedges with Public Fast AI, Lingva, and MyMemory
     * after a short 220ms grace window so the fastest accurate provider wins immediately.
     */
    private suspend fun raceTranslationProviders(
        text: String,
        srcIso: String,
        tgtIso: String,
        useAutoSlOnGtx: Boolean
    ): PublicTranslationResult? = coroutineScope {
        val winner = CompletableDeferred<PublicTranslationResult?>()
        val totalWorkers = 4
        val finishedCount = AtomicInteger(0)
        val jobs = mutableListOf<Job>()

        fun completeWorker(res: PublicTranslationResult?) {
            if (res != null && res.translatedText.isNotBlank()) {
                winner.complete(res)
            } else if (finishedCount.incrementAndGet() >= totalWorkers) {
                winner.complete(null)
            }
        }

        // Primary immediate worker: Google Public GTX
        jobs += launch {
            val gtxSl = if (useAutoSlOnGtx) "auto" else srcIso
            completeWorker(queryGoogleGtx(text, gtxSl, tgtIso))
        }

        // Hedged workers launched if primary does not answer within 220ms
        jobs += launch {
            delay(220L)
            if (winner.isCompleted) {
                finishedCount.addAndGet(3)
                if (finishedCount.get() >= totalWorkers && !winner.isCompleted) {
                    winner.complete(null)
                }
                return@launch
            }
            launch { completeWorker(queryPublicFastAi(text, srcIso, tgtIso)) }
            launch { completeWorker(queryLingva(text, srcIso, tgtIso)) }
            launch { completeWorker(queryMyMemory(text, srcIso, tgtIso)) }
        }

        val result = winner.await()
        jobs.forEach { it.cancel() }
        result
    }

    private fun queryGoogleGtx(text: String, sl: String, tl: String): PublicTranslationResult? {
        return try {
            val encoded = URLEncoder.encode(text, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=$tl&dt=t&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return null
                val root = JSONArray(body)
                val sentences = root.optJSONArray(0) ?: return null
                val sb = StringBuilder()
                for (i in 0 until sentences.length()) {
                    val seg = sentences.optJSONArray(i)?.optString(0).orEmpty()
                    sb.append(seg)
                }
                val translated = sb.toString().trim()
                if (translated.isBlank()) return null
                val detected = root.optString(2).takeIf { it.isNotBlank() && it != "null" }
                PublicTranslationResult(translated, detected, "Google Public")
            }
        } catch (e: Exception) {
            Log.d(TAG, "GTX translate failed ($sl->$tl): ${e.message}")
            null
        }
    }

    /**
     * Keyless Public Fast AI endpoint (`text.pollinations.ai` with `openai-fast` model)
     * with strict sanitization so HTML/error responses never pollute UI transcripts.
     */
    private fun queryPublicFastAi(text: String, sl: String, tl: String): PublicTranslationResult? {
        return try {
            val srcName = isoToDisplayName[sl.lowercase()] ?: sl
            val tgtName = isoToDisplayName[tl.lowercase()] ?: tl
            val prompt = "Translate from $srcName to $tgtName. Reply ONLY with the natural translated text, no quotes or commentary: $text"
            val encodedPrompt = URLEncoder.encode(prompt, "UTF-8").replace("+", "%20")
            val url = "https://text.pollinations.ai/$encodedPrompt?model=openai-fast&private=true"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "text/plain")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val rawBody = resp.body?.string()?.trim().orEmpty()
                val sanitized = sanitizeAiTranslation(rawBody, text) ?: return null
                PublicTranslationResult(sanitized, sl, "Fast AI Public")
            }
        } catch (e: Exception) {
            Log.d(TAG, "Fast AI Public failed ($sl->$tl): ${e.message}")
            null
        }
    }

    private fun sanitizeAiTranslation(raw: String, source: String): String? {
        if (raw.isBlank()) return null
        val lower = raw.lowercase()
        if (lower.contains("<html") ||
            lower.contains("<!doctype") ||
            lower.contains("502 bad gateway") ||
            lower.contains("503 service") ||
            lower.contains("rate limit") ||
            lower.contains("pollinations") ||
            lower.startsWith("error:") ||
            lower.startsWith("sorry,")
        ) {
            return null
        }
        val cleaned = raw
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .trim()
            .trim('"', '“', '”', '\'', '`')
            .trim()
        if (cleaned.isBlank() || cleaned.length > source.length * 4 + 60) return null
        return cleaned
    }

    private fun queryMyMemory(text: String, sl: String, tl: String): PublicTranslationResult? {
        return try {
            val encoded = URLEncoder.encode(text, "UTF-8")
            val src = sl.substringBefore('-')
            val tgt = tl.substringBefore('-')
            val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=$src|$tgt"
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return null
                val json = JSONObject(body)
                val status = json.optInt("responseStatus", 200)
                if (status != 200) return null
                val translated = json.optJSONObject("responseData")
                    ?.optString("translatedText")
                    ?.trim()
                    .orEmpty()
                if (translated.isBlank() || translated.equals(text, ignoreCase = true) && src != tgt) {
                    return null
                }
                PublicTranslationResult(translated, src, "MyMemory")
            }
        } catch (e: Exception) {
            Log.d(TAG, "MyMemory translate failed ($sl->$tl): ${e.message}")
            null
        }
    }

    private fun queryLingva(text: String, sl: String, tl: String): PublicTranslationResult? {
        return try {
            val encoded = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
            val src = sl.substringBefore('-')
            val tgt = tl.substringBefore('-')
            val url = "https://lingva.ml/api/v1/$src/$tgt/$encoded"
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return null
                val json = JSONObject(body)
                val translated = json.optString("translation").trim()
                if (translated.isBlank()) return null
                PublicTranslationResult(translated, src, "Lingva")
            }
        } catch (e: Exception) {
            Log.d(TAG, "Lingva translate failed ($sl->$tl): ${e.message}")
            null
        }
    }
}
