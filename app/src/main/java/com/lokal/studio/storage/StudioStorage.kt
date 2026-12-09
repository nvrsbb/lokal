package com.lokal.studio.storage

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lokal.studio.model.EngineConfig
import com.lokal.studio.model.PromptSessionRecord
import com.lokal.studio.model.ReasoningEffort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(name = "lokal_studio_prefs")

/** Local DataStore settings for Fold 6 on-device BigMoeOnEdge engine parameters. */
class StudioPreferences(private val context: Context) {

    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val API_KEY = stringPreferencesKey("api_key")
        val IMAGE_MAX_DIM = intPreferencesKey("image_max_dim")
        val JPEG_QUALITY = intPreferencesKey("jpeg_quality")
        val SINGLE_PASS = booleanPreferencesKey("single_pass_fast")
        val STAGE2_REASONING = stringPreferencesKey("stage2_reasoning")
        val STAGE3_REASONING = stringPreferencesKey("stage3_reasoning")
        val TEMPERATURE = doublePreferencesKey("temperature")
        val MIN_P = doublePreferencesKey("min_p")
        val PRESENCE_PENALTY = doublePreferencesKey("presence_penalty")
    }

    val configFlow: Flow<EngineConfig> = context.studioDataStore.data.map { prefs ->
        EngineConfig(
            baseUrl = prefs[Keys.BASE_URL] ?: "http://127.0.0.1:8765",
            apiKey = prefs[Keys.API_KEY] ?: "",
            imageMaxLongEdge = prefs[Keys.IMAGE_MAX_DIM] ?: 768,
            jpegQuality = prefs[Keys.JPEG_QUALITY] ?: 85,
            singlePassFastMode = prefs[Keys.SINGLE_PASS] ?: false,
            stage2Reasoning = prefs[Keys.STAGE2_REASONING]
                ?.let { v -> ReasoningEffort.entries.firstOrNull { it.name == v } }
                ?: ReasoningEffort.LOW,
            stage3Reasoning = prefs[Keys.STAGE3_REASONING]
                ?.let { v -> ReasoningEffort.entries.firstOrNull { it.name == v } }
                ?: ReasoningEffort.HIGH,
            temperature = prefs[Keys.TEMPERATURE] ?: 0.6,
            minP = prefs[Keys.MIN_P] ?: 0.01,
            presencePenalty = prefs[Keys.PRESENCE_PENALTY] ?: 0.2,
        )
    }

    suspend fun saveConfig(config: EngineConfig) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.BASE_URL] = config.baseUrl
            prefs[Keys.API_KEY] = config.apiKey
            prefs[Keys.IMAGE_MAX_DIM] = config.imageMaxLongEdge
            prefs[Keys.JPEG_QUALITY] = config.jpegQuality
            prefs[Keys.SINGLE_PASS] = config.singlePassFastMode
            prefs[Keys.STAGE2_REASONING] = config.stage2Reasoning.name
            prefs[Keys.STAGE3_REASONING] = config.stage3Reasoning.name
            prefs[Keys.TEMPERATURE] = config.temperature
            prefs[Keys.MIN_P] = config.minP
            prefs[Keys.PRESENCE_PENALTY] = config.presencePenalty
        }
    }
}

/**
 * Phase 2 JSONL dataset logger: stores verified winning (references + visual audit -> H3/Krea prompt)
 * tuples locally on the Fold 6 for future Phase 3 Micro-LoRA fine-tuning.
 */
class WinnerLogger(private val datasetFile: File) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun readAll(): List<PromptSessionRecord> = withContext(Dispatchers.IO) {
        if (!datasetFile.exists()) return@withContext emptyList()
        datasetFile.readLines()
            .asSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line -> runCatching { json.decodeFromString<PromptSessionRecord>(line) }.getOrNull() }
            .toList()
            .reversed()
    }

    suspend fun append(record: PromptSessionRecord) = withContext(Dispatchers.IO) {
        datasetFile.parentFile?.mkdirs()
        val line = json.encodeToString(record)
        datasetFile.appendText("$line\n")
    }

    suspend fun deleteById(id: String) = withContext(Dispatchers.IO) {
        if (!datasetFile.exists()) return@withContext
        val kept = datasetFile.readLines()
            .filter { it.isNotBlank() }
            .filter { line ->
                val parsed = runCatching { json.decodeFromString<PromptSessionRecord>(line) }.getOrNull()
                parsed?.id != id
            }
        datasetFile.writeText(if (kept.isEmpty()) "" else kept.joinToString("\n", postfix = "\n"))
    }

    fun exportShareUri(context: Context): Uri? {
        if (!datasetFile.exists() || datasetFile.length() == 0L) return null
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            datasetFile,
        )
    }

    fun filePath(): String = datasetFile.absolutePath

    companion object {
        fun forContext(context: Context): WinnerLogger {
            val dir = File(context.filesDir, "datasets")
            return WinnerLogger(File(dir, "lokal_winners.jsonl"))
        }
    }
}
