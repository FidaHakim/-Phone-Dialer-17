package com.example.data.preferences

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.audio.NoiseSuppressionLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dialerDataStore: DataStore<Preferences> by preferencesDataStore(name = "dialer_settings")

enum class CallerIdDisplayMode {
    POPUP,
    FULLSCREEN
}

enum class VoiceExtrasPreset(val label: String) {
    NATURAL("Natural"),
    STUDIO_CRISP("Studio Crisp"),
    WARM_TONE("Warm Tone"),
    BRIGHT_VOICE("Bright Voice")
}

@Immutable
data class DialerSettingsState(
    val flashForCalls: Boolean = true,
    val autoRecordCalls: Boolean = false,
    val whatsappEnhancement: Boolean = true,
    val blockNotInContacts: Boolean = false,
    val blockUnknownHidden: Boolean = false,
    val whitelistOnlyMode: Boolean = false,
    val intelligentIdentification: Boolean = true,
    val popupReminder: Boolean = true,
    val autoUpdateDataMode: String = "Wi-Fi Only",
    val callerIdDisplayMode: CallerIdDisplayMode = CallerIdDisplayMode.FULLSCREEN,
    val answerUsingFingerprint: Boolean = true,
    val recordUsingFingerprint: Boolean = false,
    val powerButtonEndsCall: Boolean = false,
    val vibrateOnAnswerEnd: Boolean = true,
    val callTimeReminder: Boolean = false,
    val proximitySensorEnabled: Boolean = true,
    val localCallBackgroundService: Boolean = true,
    val ttyMode: String = "TTY Off",
    val aiNoiseReduction: Boolean = true,
    val aiNoiseLevel: NoiseSuppressionLevel = NoiseSuppressionLevel.STRONG,
    val aiCallTranslationEnabled: Boolean = true,
    val aiCallSummariesEnabled: Boolean = true,
    val aiAutoAnswerEnabled: Boolean = false,
    val aiAutoAnswerDelaySeconds: Int = 5,
    val aiAutoAnswerMode: String = "Contacts Only",
    val socialAssistantEnabled: Boolean = true,
    val aiVoiceExtrasPreset: VoiceExtrasPreset = VoiceExtrasPreset.NATURAL,
    val hearingAids: Boolean = false,
    val defaultSimSlot: Int = 1,
    val dialpadTouchTones: Boolean = true,
    val vibrateOnDialpadTap: Boolean = true,
    val callWaitingEnabled: Boolean = true,
    val volteHdVoiceEnabled: Boolean = true,
    val translatorOtherLanguage: String = "English",
    val translatorMyLanguage: String = "Spanish",
    val translatorSpeakAloud: Boolean = true,
    val initialPermissionsPrompted: Boolean = false,
    val posterMode: String = "poster",
    val posterSource: String = "library",
    val posterLibraryIndex: Int = 0,
    val posterColorIndex: Int = 0,
    val posterGradientIndex: Int = 0,
    val posterPhotoUri: String = "",
    val posterBlurEnabled: Boolean = true,
    val myPhoneNumber: String = "",
    val translationPairCode: String = "",
    val videoCallResolution: String = com.example.localcall.VideoResolutionPreset.AUTO.key,
    val videoCallFps: Int = 0
)

class DialerSettingsStore(private val context: Context) {

    private object Keys {
        val FLASH_FOR_CALLS = booleanPreferencesKey("flash_for_calls")
        val AUTO_RECORD_CALLS = booleanPreferencesKey("auto_record_calls")
        val WHATSAPP_ENHANCEMENT = booleanPreferencesKey("whatsapp_enhancement")
        val BLOCK_NOT_IN_CONTACTS = booleanPreferencesKey("block_not_in_contacts")
        val BLOCK_UNKNOWN_HIDDEN = booleanPreferencesKey("block_unknown_hidden")
        val WHITELIST_ONLY_MODE = booleanPreferencesKey("whitelist_only_mode")
        val INTELLIGENT_ID = booleanPreferencesKey("intelligent_id")
        val POPUP_REMINDER = booleanPreferencesKey("popup_reminder")
        val AUTO_UPDATE_DATA_MODE = stringPreferencesKey("auto_update_data_mode")
        val CALLER_ID_DISPLAY_MODE = stringPreferencesKey("caller_id_display_mode")
        val ANSWER_FINGERPRINT = booleanPreferencesKey("answer_fingerprint")
        val RECORD_FINGERPRINT = booleanPreferencesKey("record_fingerprint")
        val POWER_ENDS_CALL = booleanPreferencesKey("power_ends_call")
        val VIBRATE_ANSWER_END = booleanPreferencesKey("vibrate_answer_end")
        val CALL_TIME_REMINDER = booleanPreferencesKey("call_time_reminder")
        val PROXIMITY_SENSOR_ENABLED = booleanPreferencesKey("proximity_sensor_enabled")
        val LOCAL_CALL_BACKGROUND_SERVICE = booleanPreferencesKey("local_call_background_service")
        val TTY_MODE = stringPreferencesKey("tty_mode")
        val AI_NOISE_REDUCTION = booleanPreferencesKey("ai_noise_reduction")
        val AI_NOISE_LEVEL = stringPreferencesKey("ai_noise_level")
        val AI_CALL_TRANSLATION_ENABLED = booleanPreferencesKey("ai_call_translation")
        val AI_CALL_SUMMARIES_ENABLED = booleanPreferencesKey("ai_call_summaries")
        val AI_AUTO_ANSWER_ENABLED = booleanPreferencesKey("ai_auto_answer")
        val AI_AUTO_ANSWER_DELAY_SEC = intPreferencesKey("ai_auto_answer_delay_sec")
        val AI_AUTO_ANSWER_MODE = stringPreferencesKey("ai_auto_answer_mode")
        val SOCIAL_ASSISTANT_ENABLED = booleanPreferencesKey("social_assistant_enabled")
        val AI_VOICE_EXTRAS_PRESET = stringPreferencesKey("ai_voice_extras_preset")
        val HEARING_AIDS = booleanPreferencesKey("hearing_aids")
        val DEFAULT_SIM_SLOT = intPreferencesKey("default_sim_slot")
        val DIALPAD_TOUCH_TONES = booleanPreferencesKey("dialpad_touch_tones")
        val VIBRATE_DIALPAD = booleanPreferencesKey("vibrate_dialpad")
        val CALL_WAITING = booleanPreferencesKey("call_waiting")
        val VOLTE_HD_VOICE = booleanPreferencesKey("volte_hd_voice")
        val TRANSLATOR_OTHER_LANG = stringPreferencesKey("translator_other_lang")
        val TRANSLATOR_MY_LANG = stringPreferencesKey("translator_my_lang")
        val TRANSLATOR_SPEAK_ALOUD = booleanPreferencesKey("translator_speak_aloud")
        val INITIAL_PERMISSIONS_PROMPTED = booleanPreferencesKey("initial_permissions_prompted")
        val POSTER_MODE = stringPreferencesKey("poster_mode")
        val POSTER_SOURCE = stringPreferencesKey("poster_source")
        val POSTER_LIBRARY_INDEX = intPreferencesKey("poster_library_index")
        val POSTER_COLOR_INDEX = intPreferencesKey("poster_color_index")
        val POSTER_GRADIENT_INDEX = intPreferencesKey("poster_gradient_index")
        val POSTER_PHOTO_URI = stringPreferencesKey("poster_photo_uri")
        val POSTER_BLUR_ENABLED = booleanPreferencesKey("poster_blur_enabled")
        val MY_PHONE_NUMBER = stringPreferencesKey("my_phone_number")
        val TRANSLATION_PAIR_CODE = stringPreferencesKey("translation_pair_code")
        val VIDEO_CALL_RESOLUTION = stringPreferencesKey("video_call_resolution")
        val VIDEO_CALL_FPS = intPreferencesKey("video_call_fps")
    }

    val settingsFlow: Flow<DialerSettingsState> = context.dialerDataStore.data.map { prefs ->
        val callerIdStr = prefs[Keys.CALLER_ID_DISPLAY_MODE] ?: CallerIdDisplayMode.FULLSCREEN.name
        val callerIdMode = runCatching { CallerIdDisplayMode.valueOf(callerIdStr) }
            .getOrDefault(CallerIdDisplayMode.FULLSCREEN)
        val noiseStr = prefs[Keys.AI_NOISE_LEVEL] ?: NoiseSuppressionLevel.STRONG.name
        val noiseLevel = runCatching { NoiseSuppressionLevel.valueOf(noiseStr) }
            .getOrDefault(NoiseSuppressionLevel.STRONG)
        val voicePresetStr = prefs[Keys.AI_VOICE_EXTRAS_PRESET] ?: VoiceExtrasPreset.NATURAL.name
        val voicePreset = runCatching { VoiceExtrasPreset.valueOf(voicePresetStr) }
            .getOrDefault(VoiceExtrasPreset.NATURAL)

        DialerSettingsState(
            flashForCalls = prefs[Keys.FLASH_FOR_CALLS] ?: true,
            autoRecordCalls = prefs[Keys.AUTO_RECORD_CALLS] ?: false,
            whatsappEnhancement = prefs[Keys.WHATSAPP_ENHANCEMENT] ?: true,
            blockNotInContacts = prefs[Keys.BLOCK_NOT_IN_CONTACTS] ?: false,
            blockUnknownHidden = prefs[Keys.BLOCK_UNKNOWN_HIDDEN] ?: false,
            whitelistOnlyMode = prefs[Keys.WHITELIST_ONLY_MODE] ?: false,
            intelligentIdentification = prefs[Keys.INTELLIGENT_ID] ?: true,
            popupReminder = prefs[Keys.POPUP_REMINDER] ?: true,
            autoUpdateDataMode = prefs[Keys.AUTO_UPDATE_DATA_MODE] ?: "Wi-Fi Only",
            callerIdDisplayMode = callerIdMode,
            answerUsingFingerprint = prefs[Keys.ANSWER_FINGERPRINT] ?: true,
            recordUsingFingerprint = prefs[Keys.RECORD_FINGERPRINT] ?: false,
            powerButtonEndsCall = prefs[Keys.POWER_ENDS_CALL] ?: false,
            vibrateOnAnswerEnd = prefs[Keys.VIBRATE_ANSWER_END] ?: true,
            callTimeReminder = prefs[Keys.CALL_TIME_REMINDER] ?: false,
            proximitySensorEnabled = prefs[Keys.PROXIMITY_SENSOR_ENABLED] ?: true,
            localCallBackgroundService = prefs[Keys.LOCAL_CALL_BACKGROUND_SERVICE] ?: true,
            ttyMode = prefs[Keys.TTY_MODE] ?: "TTY Off",
            aiNoiseReduction = prefs[Keys.AI_NOISE_REDUCTION] ?: true,
            aiNoiseLevel = noiseLevel,
            aiCallTranslationEnabled = prefs[Keys.AI_CALL_TRANSLATION_ENABLED] ?: true,
            aiCallSummariesEnabled = prefs[Keys.AI_CALL_SUMMARIES_ENABLED] ?: true,
            aiAutoAnswerEnabled = prefs[Keys.AI_AUTO_ANSWER_ENABLED] ?: false,
            aiAutoAnswerDelaySeconds = (prefs[Keys.AI_AUTO_ANSWER_DELAY_SEC] ?: 5).coerceIn(2, 15),
            aiAutoAnswerMode = prefs[Keys.AI_AUTO_ANSWER_MODE] ?: "Contacts Only",
            socialAssistantEnabled = prefs[Keys.SOCIAL_ASSISTANT_ENABLED] ?: true,
            aiVoiceExtrasPreset = voicePreset,
            hearingAids = prefs[Keys.HEARING_AIDS] ?: false,
            defaultSimSlot = prefs[Keys.DEFAULT_SIM_SLOT] ?: 1,
            dialpadTouchTones = prefs[Keys.DIALPAD_TOUCH_TONES] ?: true,
            vibrateOnDialpadTap = prefs[Keys.VIBRATE_DIALPAD] ?: true,
            callWaitingEnabled = prefs[Keys.CALL_WAITING] ?: true,
            volteHdVoiceEnabled = prefs[Keys.VOLTE_HD_VOICE] ?: true,
            translatorOtherLanguage = prefs[Keys.TRANSLATOR_OTHER_LANG] ?: "English",
            translatorMyLanguage = prefs[Keys.TRANSLATOR_MY_LANG] ?: "Spanish",
            translatorSpeakAloud = prefs[Keys.TRANSLATOR_SPEAK_ALOUD] ?: true,
            initialPermissionsPrompted = prefs[Keys.INITIAL_PERMISSIONS_PROMPTED] ?: false,
            posterMode = prefs[Keys.POSTER_MODE] ?: "poster",
            posterSource = prefs[Keys.POSTER_SOURCE] ?: "library",
            posterLibraryIndex = prefs[Keys.POSTER_LIBRARY_INDEX] ?: 0,
            posterColorIndex = prefs[Keys.POSTER_COLOR_INDEX] ?: 0,
            posterGradientIndex = prefs[Keys.POSTER_GRADIENT_INDEX] ?: 0,
            posterPhotoUri = prefs[Keys.POSTER_PHOTO_URI] ?: "",
            posterBlurEnabled = prefs[Keys.POSTER_BLUR_ENABLED] ?: true,
            myPhoneNumber = prefs[Keys.MY_PHONE_NUMBER] ?: "",
            translationPairCode = prefs[Keys.TRANSLATION_PAIR_CODE] ?: "",
            videoCallResolution = prefs[Keys.VIDEO_CALL_RESOLUTION]
                ?: com.example.localcall.VideoResolutionPreset.AUTO.key,
            videoCallFps = prefs[Keys.VIDEO_CALL_FPS] ?: 0
        )
    }

    val initialPermissionsPromptedFlow: Flow<Boolean> = context.dialerDataStore.data.map { prefs ->
        prefs[Keys.INITIAL_PERMISSIONS_PROMPTED] ?: false
    }

    suspend fun setInitialPermissionsPrompted(prompted: Boolean) {
        context.dialerDataStore.edit { it[Keys.INITIAL_PERMISSIONS_PROMPTED] = prompted }
    }

    suspend fun updateBoolean(keyName: String, value: Boolean) {
        val key = when (keyName) {
            "flash_for_calls" -> Keys.FLASH_FOR_CALLS
            "auto_record_calls" -> Keys.AUTO_RECORD_CALLS
            "whatsapp_enhancement" -> Keys.WHATSAPP_ENHANCEMENT
            "block_not_in_contacts" -> Keys.BLOCK_NOT_IN_CONTACTS
            "block_unknown_hidden" -> Keys.BLOCK_UNKNOWN_HIDDEN
            "whitelist_only_mode" -> Keys.WHITELIST_ONLY_MODE
            "intelligent_id" -> Keys.INTELLIGENT_ID
            "popup_reminder" -> Keys.POPUP_REMINDER
            "answer_fingerprint" -> Keys.ANSWER_FINGERPRINT
            "record_fingerprint" -> Keys.RECORD_FINGERPRINT
            "power_ends_call" -> Keys.POWER_ENDS_CALL
            "vibrate_answer_end" -> Keys.VIBRATE_ANSWER_END
            "call_time_reminder" -> Keys.CALL_TIME_REMINDER
            "proximity_sensor_enabled" -> Keys.PROXIMITY_SENSOR_ENABLED
            "local_call_background_service" -> Keys.LOCAL_CALL_BACKGROUND_SERVICE
            "ai_noise_reduction" -> Keys.AI_NOISE_REDUCTION
            "ai_call_translation" -> Keys.AI_CALL_TRANSLATION_ENABLED
            "ai_call_summaries" -> Keys.AI_CALL_SUMMARIES_ENABLED
            "ai_auto_answer" -> Keys.AI_AUTO_ANSWER_ENABLED
            "social_assistant_enabled" -> Keys.SOCIAL_ASSISTANT_ENABLED
            "hearing_aids" -> Keys.HEARING_AIDS
            "dialpad_touch_tones" -> Keys.DIALPAD_TOUCH_TONES
            "vibrate_dialpad" -> Keys.VIBRATE_DIALPAD
            "call_waiting" -> Keys.CALL_WAITING
            "volte_hd_voice" -> Keys.VOLTE_HD_VOICE
            "translator_speak_aloud" -> Keys.TRANSLATOR_SPEAK_ALOUD
            else -> return
        }
        context.dialerDataStore.edit { it[key] = value }
    }

    suspend fun updateNoiseLevel(level: NoiseSuppressionLevel) {
        context.dialerDataStore.edit { it[Keys.AI_NOISE_LEVEL] = level.name }
    }

    suspend fun updateAutoAnswerConfig(delaySeconds: Int, mode: String) {
        context.dialerDataStore.edit {
            it[Keys.AI_AUTO_ANSWER_DELAY_SEC] = delaySeconds.coerceIn(2, 15)
            it[Keys.AI_AUTO_ANSWER_MODE] = mode
        }
    }

    suspend fun updateVoiceExtrasPreset(preset: VoiceExtrasPreset) {
        context.dialerDataStore.edit { it[Keys.AI_VOICE_EXTRAS_PRESET] = preset.name }
    }

    suspend fun updateAutoUpdateDataMode(mode: String) {
        context.dialerDataStore.edit { it[Keys.AUTO_UPDATE_DATA_MODE] = mode }
    }

    suspend fun updateCallerIdMode(mode: CallerIdDisplayMode) {
        context.dialerDataStore.edit { it[Keys.CALLER_ID_DISPLAY_MODE] = mode.name }
    }

    suspend fun updateTtyMode(mode: String) {
        context.dialerDataStore.edit { it[Keys.TTY_MODE] = mode }
    }

    suspend fun updateDefaultSimSlot(slot: Int) {
        context.dialerDataStore.edit { it[Keys.DEFAULT_SIM_SLOT] = slot }
    }

    suspend fun updateTranslatorLanguages(otherPersonLang: String, myLang: String) {
        context.dialerDataStore.edit {
            it[Keys.TRANSLATOR_OTHER_LANG] = otherPersonLang
            it[Keys.TRANSLATOR_MY_LANG] = myLang
        }
    }

    suspend fun updateTranslationSyncIdentity(myPhoneNumber: String, pairCode: String) {
        context.dialerDataStore.edit {
            it[Keys.MY_PHONE_NUMBER] = myPhoneNumber.trim()
            it[Keys.TRANSLATION_PAIR_CODE] = pairCode.trim()
        }
    }

    suspend fun updateVideoCallResolution(resolutionKey: String) {
        val normalized = com.example.localcall.VideoResolutionPreset.fromKey(resolutionKey).key
        context.dialerDataStore.edit { it[Keys.VIDEO_CALL_RESOLUTION] = normalized }
    }

    suspend fun updateVideoCallFps(fps: Int) {
        val normalized = com.example.localcall.VideoFpsPreset.fromFps(fps).fps
        context.dialerDataStore.edit { it[Keys.VIDEO_CALL_FPS] = normalized }
    }

    suspend fun updateContactPosterSettings(
        mode: String,
        source: String,
        libraryIndex: Int,
        colorIndex: Int,
        gradientIndex: Int,
        photoUri: String,
        blurEnabled: Boolean
    ) {
        context.dialerDataStore.edit {
            it[Keys.POSTER_MODE] = mode
            it[Keys.POSTER_SOURCE] = source
            it[Keys.POSTER_LIBRARY_INDEX] = libraryIndex
            it[Keys.POSTER_COLOR_INDEX] = colorIndex
            it[Keys.POSTER_GRADIENT_INDEX] = gradientIndex
            it[Keys.POSTER_PHOTO_URI] = photoUri
            it[Keys.POSTER_BLUR_ENABLED] = blurEnabled
        }
    }
}
