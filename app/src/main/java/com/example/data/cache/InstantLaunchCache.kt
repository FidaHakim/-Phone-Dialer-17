package com.example.data.cache

import android.content.Context
import com.example.data.local.CallLogEntity
import com.example.data.preferences.DialerSettingsState
import com.example.localcall.RegisteredSimNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Lightweight zero-latency in-memory + compact disk snapshot cache populated on a parallel
 * background thread inside [com.example.DialerApplication.onCreate].
 *
 * Strictly stores the user's real persisted recent call logs (never placeholder/mock data)
 * so frame 1 paints immediately on entry-level eMMC/UFS devices while Room completes its
 * live WAL query.
 */
object InstantLaunchCache {
    private const val SNAPSHOT_FILE_NAME = "recents_fast_cache.json"
    private const val MAX_SNAPSHOT_ITEMS = 16

    @Volatile
    var cachedSettings: DialerSettingsState? = null

    @Volatile
    var cachedSimNumbers: List<RegisteredSimNumber> = emptyList()

    @Volatile
    var cachedRecents: List<CallLogEntity> = emptyList()

    @Volatile
    private var lastSavedSignature: Int = 0

    fun loadRecentsSnapshotIntoMemory(context: Context): List<CallLogEntity> {
        return try {
            val file = File(context.noBackupFilesDir, SNAPSHOT_FILE_NAME)
            if (!file.exists() || file.length() == 0L || file.length() > 64_000L) {
                return emptyList()
            }
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val out = ArrayList<CallLogEntity>(arr.length().coerceAtMost(MAX_SNAPSHOT_ITEMS))
            for (i in 0 until arr.length().coerceAtMost(MAX_SNAPSHOT_ITEMS)) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(
                    CallLogEntity(
                        id = obj.optLong("id", 0L),
                        contactName = obj.optString("name", ""),
                        phoneNumber = obj.optString("phone", ""),
                        simSlot = obj.optInt("sim", 1),
                        isHd = obj.optBoolean("hd", true),
                        label = obj.optString("label", "Mobile"),
                        direction = obj.optString("dir", "OUTGOING"),
                        repeatCount = obj.optInt("repeat", 1),
                        timestampMillis = obj.optLong("ts", 0L),
                        formattedTime = obj.optString("time", ""),
                        durationSeconds = obj.optInt("dur", 0)
                    )
                )
            }
            cachedRecents = out
            lastSavedSignature = computeSignature(out)
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun saveRecentsSnapshot(context: Context, logs: List<CallLogEntity>) {
        withContext(Dispatchers.IO) {
            try {
                val top = if (logs.size > MAX_SNAPSHOT_ITEMS) logs.subList(0, MAX_SNAPSHOT_ITEMS) else logs
                val sig = computeSignature(top)
                if (sig == lastSavedSignature) return@withContext
                lastSavedSignature = sig
                cachedRecents = ArrayList(top)

                val file = File(context.noBackupFilesDir, SNAPSHOT_FILE_NAME)
                if (top.isEmpty()) {
                    if (file.exists()) file.delete()
                    return@withContext
                }
                val arr = JSONArray()
                for (item in top) {
                    arr.put(
                        JSONObject().apply {
                            put("id", item.id)
                            put("name", item.contactName)
                            put("phone", item.phoneNumber)
                            put("sim", item.simSlot)
                            put("hd", item.isHd)
                            put("label", item.label)
                            put("dir", item.direction)
                            put("repeat", item.repeatCount)
                            put("ts", item.timestampMillis)
                            put("time", item.formattedTime)
                            put("dur", item.durationSeconds)
                        }
                    )
                }
                val tmp = File(context.noBackupFilesDir, "$SNAPSHOT_FILE_NAME.tmp")
                tmp.writeText(arr.toString(), Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    file.writeText(arr.toString(), Charsets.UTF_8)
                    tmp.delete()
                }
            } catch (_: Exception) {
                // Non-critical startup cache
            }
        }
    }

    private fun computeSignature(logs: List<CallLogEntity>): Int {
        var hash = logs.size
        for (item in logs) {
            hash = 31 * hash + item.id.hashCode()
            hash = 31 * hash + item.timestampMillis.hashCode()
            hash = 31 * hash + item.contactName.hashCode()
            hash = 31 * hash + item.direction.hashCode()
            hash = 31 * hash + item.repeatCount
        }
        return hash
    }
}
