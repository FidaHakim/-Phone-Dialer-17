package com.example.ai

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.audio.PureVoiceDspProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

private const val TAG = "CallTranslationEngine"

@Immutable
data class CallerRiskAnalysis(
    val callerName: String = "Unknown Caller",
    val verdict: String = "Unknown",
    val category: String,
    val riskScore: Int = 20,
    val confidenceNote: String,
    val isLikelySpam: Boolean,
    val isLikelyFraud: Boolean = false,
    val locationAndCarrier: String = "",
    val sourcesChecked: List<String> = emptyList()
)

@Immutable
data class NoiseProfileAdvice(
    val noiseType: String,
    val recommendedLevel: String,
    val summary: String
)

/**
 * Dual-mode translation, caller intelligence, and DSP profiling engine:
 * - Online: Keyless Public APIs (Google GTX, MyMemory, Lingva, Wikidata, Wikipedia, DuckDuckGo, Community Blocklists)
 * - Offline: Mega-Brain Phrase/Grammar/Stemming Engine & Acoustic Spectrum DSP Profiler
 *
 * Zero Firebase / App Check / API key dependencies for instant app launch.
 */
class CallTranslationEngine(private val appContext: Context? = null) {

    suspend fun warmUp(context: Context) {
        OfflineDictionaryTranslator.warmUp(context)
    }

    data class AutoTranslationChunk(
        val detectedFromOtherPerson: Boolean,
        val translatedText: String,
        val engineMode: String = "Offline Mega-Brain"
    )

    data class UtteranceTranslationChunk(
        val translatedText: String,
        val engineMode: String = "Offline Mega-Brain"
    )

    private fun isOnlineAvailable(context: Context?): Boolean {
        val ctx = context ?: appContext ?: return true
        return PublicOnlineTranslator.isNetworkConnected(ctx)
    }

    fun translateLiveAutoStream(
        utterance: String,
        otherPersonLang: String,
        myLang: String,
        context: Context? = appContext,
        allowOnlineApi: Boolean = true
    ): Flow<AutoTranslationChunk> = flow {
        val trimmed = utterance.trim()
        if (trimmed.isEmpty()) return@flow

        if (allowOnlineApi && isOnlineAvailable(context)) {
            val online = runCatching {
                PublicOnlineTranslator.translateAuto(trimmed, otherPersonLang, myLang)
            }.onFailure { e ->
                if (e is CancellationException) throw e
                Log.d(TAG, "Online auto-translate fell back to Mega-Brain offline: ${e.message}")
            }.getOrNull()

            if (online != null && online.second.translatedText.isNotBlank()) {
                val (fromOther, res) = online
                val srcLang = if (fromOther) otherPersonLang else myLang
                val tgtLang = if (fromOther) myLang else otherPersonLang
                OfflineDictionaryTranslator.learnPhrase(srcLang, trimmed, tgtLang, res.translatedText)
                emit(
                    AutoTranslationChunk(
                        detectedFromOtherPerson = fromOther,
                        translatedText = res.translatedText,
                        engineMode = "Online (${res.providerName})"
                    )
                )
                return@flow
            }
        }

        val (isFromOther, offlineTx) = OfflineDictionaryTranslator.detectAndTranslateAuto(
            trimmed,
            otherPersonLang,
            myLang
        )
        emit(
            AutoTranslationChunk(
                detectedFromOtherPerson = isFromOther,
                translatedText = offlineTx,
                engineMode = "Offline Mega-Brain"
            )
        )
    }.flowOn(Dispatchers.IO)

    fun translateUtteranceStream(
        utterance: String,
        sourceLanguage: String,
        targetLanguage: String,
        speakerLabel: String,
        context: Context? = appContext,
        allowOnlineApi: Boolean = true
    ): Flow<UtteranceTranslationChunk> = flow {
        val trimmed = utterance.trim()
        if (trimmed.isEmpty()) {
            emit(UtteranceTranslationChunk("", "Offline Mega-Brain"))
            return@flow
        }

        if (allowOnlineApi && isOnlineAvailable(context)) {
            val online = runCatching {
                PublicOnlineTranslator.translate(trimmed, sourceLanguage, targetLanguage)
            }.onFailure { e ->
                if (e is CancellationException) throw e
                Log.d(TAG, "Online translate for $speakerLabel fell back to Mega-Brain offline: ${e.message}")
            }.getOrNull()

            if (online != null && online.translatedText.isNotBlank()) {
                OfflineDictionaryTranslator.learnPhrase(
                    sourceLangName = sourceLanguage,
                    sourceText = trimmed,
                    targetLangName = targetLanguage,
                    translatedText = online.translatedText
                )
                emit(UtteranceTranslationChunk(online.translatedText, "Online (${online.providerName})"))
                return@flow
            }
        }

        val translated = OfflineDictionaryTranslator.translate(
            trimmed,
            sourceLanguage,
            targetLanguage
        )
        emit(UtteranceTranslationChunk(translated, "Offline Mega-Brain"))
    }.flowOn(Dispatchers.IO)

    /**
     * Public-source + local metadata caller reputation scoring without any Firebase dependency.
     */
    fun analyzeUnknownCaller(
        phoneNumber: String,
        contextNote: String,
        publicLookup: PublicCallerLookupResult? = null
    ): CallerRiskAnalysis {
        val meta = publicLookup?.metadata
        val hitAiBlacklist = publicLookup?.matchedAiRobocallBlacklist == true
        val hitCommunitySpam = publicLookup?.matchedCommunitySpamBlacklist == true
        val wikiTitle = publicLookup?.publicCallerName?.takeIf { it.isNotBlank() }
        val wikiDesc = publicLookup?.publicEntityDescription?.takeIf { it.isNotBlank() }
        val ddgSummary = publicLookup?.duckDuckGoSummary?.takeIf { it.isNotBlank() }
        val wikiMentions = publicLookup?.wikipediaSnippets.orEmpty()
        val isHighRiskLine = meta?.isHighRiskLineType == true
        val lowerNote = contextNote.lowercase()
        val userBlocked = "blocklist" in lowerNote

        val baseScore = when {
            userBlocked -> 92
            hitAiBlacklist && hitCommunitySpam -> 96
            hitAiBlacklist -> 90
            hitCommunitySpam -> 85
            meta?.lineType == "Premium Rate" -> 78
            meta?.lineType == "VoIP" && wikiTitle == null -> 62
            wikiTitle != null || ddgSummary != null -> 12
            meta?.lineType == "Toll-Free" -> 28
            meta?.isValid == false -> 54
            else -> 24
        }.coerceIn(0, 100)

        val resolvedName = when {
            wikiTitle != null -> wikiTitle
            !ddgSummary.isNullOrBlank() -> ddgSummary.substringBefore(':').trim().take(48)
            wikiMentions.isNotEmpty() -> wikiMentions.first().substringBefore(':').trim().take(48)
            else -> "Unknown Caller"
        }.ifBlank { "Unknown Caller" }

        val isLikelyFraud = userBlocked ||
            (hitAiBlacklist && hitCommunitySpam) ||
            (meta?.lineType == "Premium Rate" && (hitAiBlacklist || hitCommunitySpam))
        val isLikelySpam = isLikelyFraud || hitAiBlacklist || hitCommunitySpam || baseScore >= 75

        val verdict = when {
            isLikelyFraud -> "Fraud / Scam"
            hitAiBlacklist -> "Robocall / AI Spam"
            hitCommunitySpam -> "Telemarketer / Spam"
            wikiTitle != null || ddgSummary != null -> "Business / Helpline"
            meta?.lineType == "VoIP" -> "Suspicious VoIP"
            baseScore <= 25 && meta?.isValid == true -> "Safe"
            else -> "Unknown"
        }

        val category = when {
            isLikelyFraud -> "Fraud Alert"
            hitAiBlacklist -> "Robocall"
            hitCommunitySpam -> "Spammer"
            wikiTitle != null -> "Verified Entity"
            meta?.lineType == "Toll-Free" -> "Business"
            isHighRiskLine -> meta?.lineType ?: "VoIP"
            else -> "Unknown"
        }

        val explanation = buildString {
            when {
                hitAiBlacklist && hitCommunitySpam ->
                    append("Matched both Shalom-Karr AI Robocall and CallShield public spam blacklists. ")
                hitAiBlacklist ->
                    append("Matched Shalom-Karr AI Robocall public blacklist. ")
                hitCommunitySpam ->
                    append("Flagged in CallShield public community spam database. ")
                wikiTitle != null ->
                    append("Matched public Wikidata directory as $wikiTitle${wikiDesc?.let { " ($it)" }.orEmpty()}. ")
                !ddgSummary.isNullOrBlank() ->
                    append("Matched DuckDuckGo public record: $ddgSummary ")
                wikiMentions.isNotEmpty() ->
                    append("Referenced on Wikipedia (${wikiMentions.first().substringBefore(':')}). ")
            }
            if (meta != null) {
                append("Line type: ${meta.lineType}")
                if (meta.geoLocation.isNotBlank() || meta.countryName.isNotBlank()) {
                    append(" · Region: ${meta.geoLocation.ifBlank { meta.countryName }}")
                }
                if (meta.carrierName.isNotBlank()) {
                    append(" · Carrier: ${meta.carrierName}")
                }
                append(".")
            }
        }.trim().ifBlank { "Checked offline metadata and public spam/directory feeds with no negative match." }

        val sources = buildList {
            publicLookup?.sourcesChecked?.let { addAll(it) }
            if (!contains("libphonenumber")) add("libphonenumber")
        }.distinct()

        return CallerRiskAnalysis(
            callerName = resolvedName,
            verdict = verdict,
            category = category,
            riskScore = baseScore,
            confidenceNote = explanation,
            isLikelySpam = isLikelySpam,
            isLikelyFraud = isLikelyFraud,
            locationAndCarrier = meta?.summaryLocationAndCarrier().orEmpty(),
            sourcesChecked = sources
        )
    }

    /**
     * Pure offline Mega-Brain Acoustic Spectrum DSP profiler — zero cloud dependency.
     */
    fun analyzeAmbientNoiseSample(wavBytes: ByteArray): NoiseProfileAdvice {
        val profile = PureVoiceDspProcessor.analyzeWavNoiseProfile(wavBytes)
        return NoiseProfileAdvice(
            noiseType = profile.noiseType,
            recommendedLevel = profile.recommendedLevel.label,
            summary = profile.summary
        )
    }
}
