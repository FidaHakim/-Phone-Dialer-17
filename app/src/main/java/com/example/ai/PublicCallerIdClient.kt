package com.example.ai

import android.content.Context
import android.util.Log
import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberToCarrierMapper
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.Phonenumber
import com.google.i18n.phonenumbers.geocoding.PhoneNumberOfflineGeocoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "PublicCallerIdClient"
private const val USER_AGENT = "AIDialer/1.0 (Android CallerID)"
private const val BLOCKLIST_CACHE_TTL_MS = 24L * 60L * 60L * 1000L

private const val URL_AI_ROBOCALL_BLOCKLIST =
    "https://raw.githubusercontent.com/Shalom-Karr/AI-Number-Blocklist/main/blacklist.txt"
private const val URL_CALLSHIELD_SPAM_LIST =
    "https://raw.githubusercontent.com/SysAdminDoc/CallShield/main/data/spam_numbers.txt"

data class ParsedNumberMetadata(
    val rawInput: String,
    val e164: String,
    val digitsOnly: String,
    val nationalSignificant: String,
    val internationalFormatted: String,
    val nationalFormatted: String,
    val regionCode: String,
    val countryName: String,
    val geoLocation: String,
    val carrierName: String,
    val lineType: String,
    val isValid: Boolean,
    val isHighRiskLineType: Boolean
) {
    fun summaryLocationAndCarrier(): String {
        val parts = buildList {
            if (geoLocation.isNotBlank()) {
                add(geoLocation)
            } else if (countryName.isNotBlank()) {
                add(countryName)
            }
            if (lineType.isNotBlank() && lineType != "Unknown") {
                add(lineType)
            }
            if (carrierName.isNotBlank()) {
                add(carrierName)
            }
        }
        return parts.joinToString(" · ").ifBlank { "Global Number" }
    }
}

data class PublicCallerLookupResult(
    val metadata: ParsedNumberMetadata,
    val matchedAiRobocallBlacklist: Boolean,
    val matchedCommunitySpamBlacklist: Boolean,
    val publicCallerName: String?,
    val publicEntityDescription: String?,
    val wikipediaSnippets: List<String>,
    val duckDuckGoSummary: String?,
    val sourcesChecked: List<String>
) {
    val isInAnyPublicSpamList: Boolean
        get() = matchedAiRobocallBlacklist || matchedCommunitySpamBlacklist

    fun toAiContextPromptBlock(): String = buildString {
        appendLine("Phone Number: ${metadata.internationalFormatted.ifBlank { metadata.rawInput }} (E.164: ${metadata.e164.ifBlank { "N/A" }})")
        appendLine("Valid Format: ${metadata.isValid}, Country/Region: ${metadata.countryName.ifBlank { metadata.regionCode }}")
        appendLine("Geo Location: ${metadata.geoLocation.ifBlank { "Unknown" }}")
        appendLine("Line Type: ${metadata.lineType} (High-risk line type like VoIP/Premium: ${metadata.isHighRiskLineType})")
        appendLine("Carrier: ${metadata.carrierName.ifBlank { "Unknown" }}")
        appendLine("Public AI Robocall Blacklist Hit (Shalom-Karr): $matchedAiRobocallBlacklist")
        appendLine("Public Community Spam Database Hit (CallShield): $matchedCommunitySpamBlacklist")
        if (!publicCallerName.isNullOrBlank()) {
            appendLine("Public Registry Match (Wikidata): $publicCallerName${publicEntityDescription?.let { " — $it" }.orEmpty()}")
        }
        if (!duckDuckGoSummary.isNullOrBlank()) {
            appendLine("DuckDuckGo Instant Answer: $duckDuckGoSummary")
        }
        if (wikipediaSnippets.isNotEmpty()) {
            appendLine("Wikipedia Mentions: ${wikipediaSnippets.joinToString(" | ")}")
        }
        appendLine("Sources Checked: ${sourcesChecked.joinToString(", ")}")
    }
}

object PublicCallerIdClient {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val phoneUtil: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }
    private val geocoder: PhoneNumberOfflineGeocoder by lazy { PhoneNumberOfflineGeocoder.getInstance() }
    private val carrierMapper: PhoneNumberToCarrierMapper by lazy { PhoneNumberToCarrierMapper.getInstance() }

    private val listMutex = Mutex()
    @Volatile
    private var aiRobocallDigits: Set<String> = emptySet()
    @Volatile
    private var communitySpamDigits: Set<String> = emptySet()
    @Volatile
    private var lastListLoadMs: Long = 0L

    fun parseNumberMetadata(rawNumber: String): ParsedNumberMetadata {
        val trimmed = rawNumber.trim()
        val digits = trimmed.filter { it.isDigit() }
        val defaultRegion = Locale.getDefault().country.ifBlank { "US" }
        var parsed: Phonenumber.PhoneNumber? = null
        try {
            parsed = phoneUtil.parse(trimmed, defaultRegion)
        } catch (_: NumberParseException) {
            if (digits.length >= 10 && !trimmed.startsWith("+")) {
                runCatching {
                    parsed = phoneUtil.parse("+$digits", defaultRegion)
                }
            }
        }

        if (parsed == null) {
            return ParsedNumberMetadata(
                rawInput = trimmed,
                e164 = if (trimmed.startsWith("+")) "+$digits" else digits,
                digitsOnly = digits,
                nationalSignificant = if (digits.length > 10) digits.takeLast(10) else digits,
                internationalFormatted = trimmed,
                nationalFormatted = trimmed,
                regionCode = defaultRegion,
                countryName = Locale("", defaultRegion).displayCountry,
                geoLocation = "",
                carrierName = "",
                lineType = if (digits.length in 3..6) "Short Code" else "Unknown",
                isValid = false,
                isHighRiskLineType = false
            )
        }

        val num = parsed!!
        val isValid = phoneUtil.isValidNumber(num)
        val regionCode = phoneUtil.getRegionCodeForNumber(num).orEmpty().ifBlank { defaultRegion }
        val countryName = if (regionCode.isNotBlank() && regionCode != "ZZ") {
            Locale("", regionCode).displayCountry
        } else {
            ""
        }
        val e164 = phoneUtil.format(num, PhoneNumberUtil.PhoneNumberFormat.E164)
        val intlFmt = phoneUtil.format(num, PhoneNumberUtil.PhoneNumberFormat.INTERNATIONAL)
        val natFmt = phoneUtil.format(num, PhoneNumberUtil.PhoneNumberFormat.NATIONAL)
        val nationalSig = phoneUtil.getNationalSignificantNumber(num)
        val numberType = phoneUtil.getNumberType(num)
        val lineTypeLabel = when (numberType) {
            PhoneNumberUtil.PhoneNumberType.MOBILE -> "Mobile"
            PhoneNumberUtil.PhoneNumberType.FIXED_LINE -> "Landline"
            PhoneNumberUtil.PhoneNumberType.FIXED_LINE_OR_MOBILE -> "Fixed / Mobile"
            PhoneNumberUtil.PhoneNumberType.TOLL_FREE -> "Toll-Free"
            PhoneNumberUtil.PhoneNumberType.PREMIUM_RATE -> "Premium Rate"
            PhoneNumberUtil.PhoneNumberType.SHARED_COST -> "Shared Cost"
            PhoneNumberUtil.PhoneNumberType.VOIP -> "VoIP"
            PhoneNumberUtil.PhoneNumberType.PERSONAL_NUMBER -> "Personal Number"
            PhoneNumberUtil.PhoneNumberType.PAGER -> "Pager"
            PhoneNumberUtil.PhoneNumberType.UAN -> "Business / UAN"
            PhoneNumberUtil.PhoneNumberType.VOICEMAIL -> "Voicemail"
            PhoneNumberUtil.PhoneNumberType.UNKNOWN -> "Unknown"
        }
        val highRiskType = numberType == PhoneNumberUtil.PhoneNumberType.VOIP ||
            numberType == PhoneNumberUtil.PhoneNumberType.PREMIUM_RATE ||
            numberType == PhoneNumberUtil.PhoneNumberType.SHARED_COST

        val geo = runCatching {
            geocoder.getDescriptionForNumber(num, Locale.ENGLISH).orEmpty()
        }.getOrDefault("")
        val carrier = runCatching {
            carrierMapper.getNameForNumber(num, Locale.ENGLISH).orEmpty()
        }.getOrDefault("")

        return ParsedNumberMetadata(
            rawInput = trimmed,
            e164 = e164,
            digitsOnly = e164.filter { it.isDigit() }.ifBlank { digits },
            nationalSignificant = nationalSig,
            internationalFormatted = intlFmt,
            nationalFormatted = natFmt,
            regionCode = regionCode,
            countryName = countryName,
            geoLocation = geo,
            carrierName = carrier,
            lineType = lineTypeLabel,
            isValid = isValid,
            isHighRiskLineType = highRiskType
        )
    }

    /**
     * Fast local check using libphonenumber + already-cached public spam/fraud feeds.
     * Safe to invoke immediately when an incoming call begins ringing.
     */
    fun lookupFastLocal(context: Context, rawNumber: String): PublicCallerLookupResult {
        val meta = parseNumberMetadata(rawNumber)
        if (aiRobocallDigits.isEmpty() && communitySpamDigits.isEmpty()) {
            loadDiskBlocklistsIfPresent(context)
        }
        val hitAi = matchesNumberSet(meta, aiRobocallDigits)
        val hitSpam = matchesNumberSet(meta, communitySpamDigits)
        val sources = buildList {
            add("libphonenumber")
            if (aiRobocallDigits.isNotEmpty()) add("AI Robocall Blocklist")
            if (communitySpamDigits.isNotEmpty()) add("CallShield Spam DB")
        }
        return PublicCallerLookupResult(
            metadata = meta,
            matchedAiRobocallBlacklist = hitAi,
            matchedCommunitySpamBlacklist = hitSpam,
            publicCallerName = null,
            publicEntityDescription = null,
            wikipediaSnippets = emptyList(),
            duckDuckGoSummary = null,
            sourcesChecked = sources
        )
    }

    /**
     * Queries free, keyless public APIs (community robocall/spam feeds + Wikidata + Wikipedia + DuckDuckGo)
     * in parallel and returns combined real signals for Mega-Brain classification.
     */
    suspend fun lookupPublicApis(context: Context, rawNumber: String): PublicCallerLookupResult =
        withContext(Dispatchers.IO) {
            val meta = parseNumberMetadata(rawNumber)

            coroutineScope {
                val feedsJob = async { ensureBlocklistsLoaded(context) }
                val wikidataJob = async { queryWikidataByPhone(meta) }
                val wikipediaJob = async { queryWikipediaMentions(meta) }
                val ddgJob = async { queryDuckDuckGoInstantAnswer(meta) }

                feedsJob.await()
                val wikidataMatch = wikidataJob.await()
                val wikiSnippets = wikipediaJob.await()
                val ddgSummary = ddgJob.await()

                val hitAi = matchesNumberSet(meta, aiRobocallDigits)
                val hitSpam = matchesNumberSet(meta, communitySpamDigits)

                val sources = buildList {
                    add("libphonenumber")
                    if (aiRobocallDigits.isNotEmpty()) add("AI Robocall Blocklist")
                    if (communitySpamDigits.isNotEmpty()) add("CallShield Spam DB")
                    add("Wikidata API")
                    add("Wikipedia API")
                    add("DuckDuckGo API")
                }

                PublicCallerLookupResult(
                    metadata = meta,
                    matchedAiRobocallBlacklist = hitAi,
                    matchedCommunitySpamBlacklist = hitSpam,
                    publicCallerName = wikidataMatch?.first,
                    publicEntityDescription = wikidataMatch?.second,
                    wikipediaSnippets = wikiSnippets,
                    duckDuckGoSummary = ddgSummary,
                    sourcesChecked = sources
                )
            }
        }

    suspend fun refreshPublicSpamFeeds(context: Context): Int = withContext(Dispatchers.IO) {
        ensureBlocklistsLoaded(context, forceRefresh = true)
        aiRobocallDigits.size + communitySpamDigits.size
    }

    private fun loadDiskBlocklistsIfPresent(context: Context) {
        runCatching {
            val dir = File(context.cacheDir, "caller_id_feeds")
            val aiFile = File(dir, "ai_robocall.txt")
            val spamFile = File(dir, "callshield_spam.txt")
            if (aiRobocallDigits.isEmpty() && aiFile.exists()) {
                aiRobocallDigits = parseBlocklistLines(aiFile.readText())
            }
            if (communitySpamDigits.isEmpty() && spamFile.exists()) {
                communitySpamDigits = parseBlocklistLines(spamFile.readText())
            }
        }
    }

    private suspend fun ensureBlocklistsLoaded(context: Context, forceRefresh: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!forceRefresh &&
            (aiRobocallDigits.isNotEmpty() || communitySpamDigits.isNotEmpty()) &&
            (now - lastListLoadMs) < BLOCKLIST_CACHE_TTL_MS
        ) {
            return
        }

        listMutex.withLock {
            val innerNow = System.currentTimeMillis()
            if (!forceRefresh &&
                (aiRobocallDigits.isNotEmpty() || communitySpamDigits.isNotEmpty()) &&
                (innerNow - lastListLoadMs) < BLOCKLIST_CACHE_TTL_MS
            ) {
                return
            }

            val dir = File(context.cacheDir, "caller_id_feeds").apply { mkdirs() }
            val aiFile = File(dir, "ai_robocall.txt")
            val spamFile = File(dir, "callshield_spam.txt")

            val aiNeedFetch = forceRefresh || !aiFile.exists() || (innerNow - aiFile.lastModified()) > BLOCKLIST_CACHE_TTL_MS
            val spamNeedFetch = forceRefresh || !spamFile.exists() || (innerNow - spamFile.lastModified()) > BLOCKLIST_CACHE_TTL_MS

            coroutineScope {
                val aiDeferred = async {
                    if (aiNeedFetch) {
                        fetchTextUrl(URL_AI_ROBOCALL_BLOCKLIST)?.also { body ->
                            runCatching { aiFile.writeText(body) }
                        }
                    } else null
                }
                val spamDeferred = async {
                    if (spamNeedFetch) {
                        fetchTextUrl(URL_CALLSHIELD_SPAM_LIST)?.also { body ->
                            runCatching { spamFile.writeText(body) }
                        }
                    } else null
                }

                val aiBody = aiDeferred.await() ?: runCatching { if (aiFile.exists()) aiFile.readText() else null }.getOrNull()
                val spamBody = spamDeferred.await() ?: runCatching { if (spamFile.exists()) spamFile.readText() else null }.getOrNull()

                if (!aiBody.isNullOrBlank()) {
                    aiRobocallDigits = parseBlocklistLines(aiBody)
                }
                if (!spamBody.isNullOrBlank()) {
                    communitySpamDigits = parseBlocklistLines(spamBody)
                }
                lastListLoadMs = System.currentTimeMillis()
            }
        }
    }

    private fun parseBlocklistLines(raw: String): Set<String> {
        val out = HashSet<String>(4096)
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//")) return@forEach
            val firstToken = trimmed.substringBefore(',').substringBefore(';').trim()
            val digits = firstToken.filter { it.isDigit() }
            if (digits.length >= 6) {
                out.add(digits)
                if (digits.length > 10) {
                    out.add(digits.takeLast(10))
                }
            }
        }
        return out
    }

    private fun matchesNumberSet(meta: ParsedNumberMetadata, dataset: Set<String>): Boolean {
        if (dataset.isEmpty()) return false
        val candidates = buildList {
            if (meta.digitsOnly.length >= 6) add(meta.digitsOnly)
            if (meta.nationalSignificant.length >= 6) add(meta.nationalSignificant)
            if (meta.digitsOnly.length > 10) add(meta.digitsOnly.takeLast(10))
            val rawDigits = meta.rawInput.filter { it.isDigit() }
            if (rawDigits.length >= 6) add(rawDigits)
        }
        return candidates.any { dataset.contains(it) }
    }

    private fun queryWikidataByPhone(meta: ParsedNumberMetadata): Pair<String, String?>? {
        if (meta.digitsOnly.length < 5) return null
        val variants = linkedSetOf(
            meta.e164,
            meta.internationalFormatted,
            meta.nationalFormatted,
            "tel:${meta.e164}",
            meta.rawInput
        ).map { it.trim() }
            .filter { it.length >= 5 }
            .take(5)
        if (variants.isEmpty()) return null

        val valuesClause = variants.joinToString(" ") { v ->
            val safe = v.replace("\\", "\\\\").replace("\"", "\\\"")
            "\"$safe\""
        }
        val sparql = """
            SELECT ?itemLabel ?itemDescription WHERE {
              VALUES ?phoneVal { $valuesClause }
              ?item wdt:P1329 ?phoneVal .
              SERVICE wikibase:label { bd:serviceParam wikibase:language "en". }
            } LIMIT 3
        """.trimIndent()

        val encoded = URLEncoder.encode(sparql, "UTF-8")
        val url = "https://query.wikidata.org/sparql?format=json&query=$encoded"
        val body = fetchTextUrl(
            url,
            acceptHeader = "application/sparql-results+json"
        ) ?: return null

        return runCatching {
            val root = JSONObject(body)
            val bindings = root.optJSONObject("results")?.optJSONArray("bindings") ?: return null
            if (bindings.length() == 0) return null
            val first = bindings.getJSONObject(0)
            val label = first.optJSONObject("itemLabel")?.optString("value").orEmpty().trim()
            val desc = first.optJSONObject("itemDescription")?.optString("value")?.trim()?.takeIf { it.isNotBlank() }
            if (label.isNotBlank() && !label.startsWith("Q")) {
                label to desc
            } else {
                null
            }
        }.getOrNull()
    }

    private fun queryWikipediaMentions(meta: ParsedNumberMetadata): List<String> {
        val searchTokens = listOfNotNull(
            meta.internationalFormatted.takeIf { it.length >= 6 },
            meta.nationalFormatted.takeIf { it.length >= 6 && it != meta.internationalFormatted }
        )
        if (searchTokens.isEmpty()) return emptyList()

        val queryStr = searchTokens.joinToString(" OR ") { "\"$it\"" }
        val encoded = URLEncoder.encode(queryStr, "UTF-8")
        val url = "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=3&format=json&utf8=1"
        val body = fetchTextUrl(url) ?: return emptyList()

        return runCatching {
            val arr = JSONObject(body).optJSONObject("query")?.optJSONArray("search") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim()
                    val snippet = obj.optString("snippet")
                        .replace(Regex("<[^>]*>"), "")
                        .replace("&quot;", "\"")
                        .replace("&amp;", "&")
                        .trim()
                    if (title.isNotBlank()) {
                        add("$title: $snippet")
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun queryDuckDuckGoInstantAnswer(meta: ParsedNumberMetadata): String? {
        val q = meta.internationalFormatted.ifBlank { meta.rawInput }
        if (q.length < 5) return null
        val encoded = URLEncoder.encode(q, "UTF-8")
        val url = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
        val body = fetchTextUrl(url) ?: return null

        return runCatching {
            val json = JSONObject(body)
            val heading = json.optString("Heading").trim()
            val abstractText = json.optString("AbstractText").trim()
            val entity = json.optString("Entity").trim()
            when {
                heading.isNotBlank() && abstractText.isNotBlank() -> "$heading ($entity): $abstractText"
                heading.isNotBlank() -> heading
                abstractText.isNotBlank() -> abstractText
                else -> null
            }
        }.getOrNull()
    }

    private fun fetchTextUrl(url: String, acceptHeader: String? = null): String? {
        return try {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
            if (acceptHeader != null) {
                builder.header("Accept", acceptHeader)
            }
            httpClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.d(TAG, "Public API HTTP ${resp.code} for $url")
                    return null
                }
                resp.body?.string()
            }
        } catch (e: Exception) {
            Log.d(TAG, "Public API fetch failed for $url: ${e.message}")
            null
        }
    }
}
