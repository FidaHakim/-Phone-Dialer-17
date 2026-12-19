package com.example.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "CallSummaryRepository"
private const val POLLINATIONS_TEXT_ENDPOINT = "https://text.pollinations.ai/"

data class CallSummaryRequest(
    val contactName: String,
    val phoneNumber: String,
    val direction: String,
    val durationSeconds: Int,
    val transcriptLines: List<String> = emptyList(),
    val recordingFileName: String = "",
    val initialNote: String = ""
)

data class CallSummaryResult(
    val headline: String,
    val highlights: List<String>,
    val actionItems: List<String>,
    val providerName: String
)

interface CallSummaryRepository {
    suspend fun generateCallSummary(request: CallSummaryRequest): CallSummaryResult
}

/**
 * Generates concise call summaries & action items using a keyless public text AI endpoint
 * (Pollinations) with deterministic local extractive summarization fallback when offline or brief.
 */
class FreePublicAiSummaryRepository(
    private val context: Context
) : CallSummaryRepository {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    override suspend fun generateCallSummary(request: CallSummaryRequest): CallSummaryResult =
        withContext(Dispatchers.IO) {
            val hasRichSource = request.transcriptLines.isNotEmpty() || request.initialNote.isNotBlank()
            if (hasRichSource && isNetworkConnected()) {
                val remote = try {
                    fetchRemoteAiSummary(request)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, "Public AI summary fallback to local recap: ${e.message}")
                    null
                }
                if (remote != null) return@withContext remote
            }
            buildOfflineExtractiveSummary(request)
        }

    private fun fetchRemoteAiSummary(request: CallSummaryRequest): CallSummaryResult? {
        val cleanTarget = request.contactName.ifBlank { request.phoneNumber.ifBlank { "Contact" } }
        val durationLabel = formatDuration(request.durationSeconds)
        val contextLines = buildString {
            appendLine("Contact: $cleanTarget (${request.phoneNumber.ifBlank { "no number" }})")
            appendLine("Direction: ${request.direction}, Duration: $durationLabel")
            if (request.recordingFileName.isNotBlank()) {
                appendLine("Recording: ${request.recordingFileName}")
            }
            if (request.initialNote.isNotBlank()) {
                appendLine("Note: ${request.initialNote}")
            }
            if (request.transcriptLines.isNotEmpty()) {
                appendLine("Transcript lines:")
                request.transcriptLines.takeLast(24).forEach { appendLine("- $it") }
            }
        }

        val prompt = """
            Summarize this phone call cleanly into JSON only (no markdown fences):
            {"headline":"short 4-9 word title","highlights":["key point 1","key point 2"],"actionItems":["follow-up 1"]}
            Call details:
            $contextLines
        """.trimIndent()

        val payload = JSONObject().apply {
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", "You are a concise call recap assistant. Respond ONLY with valid JSON.")
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", prompt)
                })
            })
            put("model", "openai")
            put("jsonMode", true)
        }.toString()

        val httpRequest = Request.Builder()
            .url(POLLINATIONS_TEXT_ENDPOINT)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        httpClient.newCall(httpRequest).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string()?.trim().orEmpty()
            if (body.isBlank()) return null
            return parseJsonSummary(body)
        }
    }

    private fun parseJsonSummary(raw: String): CallSummaryResult? {
        val jsonStart = raw.indexOf('{')
        val jsonEnd = raw.lastIndexOf('}')
        if (jsonStart < 0 || jsonEnd <= jsonStart) return null
        val json = runCatching { JSONObject(raw.substring(jsonStart, jsonEnd + 1)) }.getOrNull() ?: return null

        val headline = json.optString("headline").trim()
        val highlights = jsonArrayToList(json.optJSONArray("highlights"))
        val actionItems = jsonArrayToList(json.optJSONArray("actionItems"))
        if (headline.isBlank() && highlights.isEmpty()) return null

        return CallSummaryResult(
            headline = headline.ifBlank { "Call Summary Recap" },
            highlights = highlights.ifEmpty { listOf("Call notes processed.") },
            actionItems = actionItems,
            providerName = "Free Public AI"
        )
    }

    private fun jsonArrayToList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optString(i).trim()
            if (item.isNotBlank()) out.add(item)
        }
        return out
    }

    private fun buildOfflineExtractiveSummary(request: CallSummaryRequest): CallSummaryResult {
        val target = request.contactName.ifBlank { request.phoneNumber.ifBlank { "Contact" } }
        val durationLabel = formatDuration(request.durationSeconds)
        val dirWord = when (request.direction.uppercase()) {
            "MISSED" -> "Missed call"
            "INCOMING" -> "Incoming call"
            "CALL" -> "Completed call"
            else -> "Outgoing call"
        }

        val highlights = mutableListOf<String>()
        if (request.initialNote.isNotBlank()) {
            request.initialNote
                .split('\n', '.', ';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(3)
                .forEach { highlights.add(it) }
        }
        if (request.transcriptLines.isNotEmpty()) {
            request.transcriptLines
                .takeLast(3)
                .forEach { highlights.add(it) }
        }
        if (highlights.isEmpty()) {
            highlights.add("$dirWord with $target ($durationLabel).")
            if (request.recordingFileName.isNotBlank()) {
                highlights.add("Saved call audio: ${request.recordingFileName}.")
            }
        }

        val actionItems = mutableListOf<String>()
        val allText = (listOf(request.initialNote) + request.transcriptLines).joinToString(" ").lowercase()
        when {
            "call back" in allText || "missed" == request.direction.lowercase() ->
                actionItems.add("Follow up with $target")
            "send" in allText || "share" in allText || "email" in allText ->
                actionItems.add("Send promised details to $target")
            "meet" in allText || "tomorrow" in allText || "schedule" in allText ->
                actionItems.add("Confirm scheduled time with $target")
            request.recordingFileName.isNotBlank() ->
                actionItems.add("Review saved recording (${request.recordingFileName})")
        }

        val headline = when {
            request.initialNote.isNotBlank() -> "$target · Call Note Recap"
            request.transcriptLines.isNotEmpty() -> "$target · Translated Call Recap ($durationLabel)"
            request.direction.equals("MISSED", ignoreCase = true) -> "Missed Call Follow-up: $target"
            else -> "$target · $dirWord ($durationLabel)"
        }

        return CallSummaryResult(
            headline = headline,
            highlights = highlights,
            actionItems = actionItems,
            providerName = "On-Device Recap"
        )
    }

    private fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return "0s"
        val mins = seconds / 60
        val secs = seconds % 60
        return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
    }

    private fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
