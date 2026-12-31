package com.lo.flashlab.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Single entry point for local persistence.
 *
 * Projects and presets live in Room ([FlashLabDatabase]); the in-progress
 * session (last source URI + edit state, for restore-on-launch) is a
 * single pair of strings, so it lives in SharedPreferences instead of a
 * one-row table.
 *
 * All functions are safe to call from any dispatcher.
 */
class ProjectRepository(context: Context) {

    private val appContext: Context = context.applicationContext
    private val db: FlashLabDatabase = FlashLabDatabase.getInstance(appContext)

    private val sessionPrefs =
        appContext.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)

    /** Inserts a new project and returns its row id. */
    suspend fun saveProject(
        name: String,
        sourceUri: String,
        stateJson: String,
        thumbPath: String?
    ): Long = db.projectDao().insert(
        ProjectEntity(
            name = name,
            sourceUri = sourceUri,
            stateJson = stateJson,
            thumbPath = thumbPath,
            updatedAt = System.currentTimeMillis()
        )
    )

    /** All projects, most recently updated first. */
    suspend fun listProjects(): List<ProjectEntity> = db.projectDao().listAll()

    /** Deletes the project and its thumbnail file, if any. */
    suspend fun deleteProject(id: Long) {
        val project = db.projectDao().getById(id)
        db.projectDao().deleteById(id)
        val thumb = project?.thumbPath
        if (thumb != null) {
            withContext(Dispatchers.IO) {
                runCatching { File(thumb).delete() }
            }
        }
    }

    /**
     * Copies the project under a new id with a " 複本" name suffix.
     * The thumbnail file is copied too, so deleting either project later
     * does not break the other's thumbnail. No-op if [id] does not exist.
     */
    suspend fun duplicateProject(id: Long) {
        val original = db.projectDao().getById(id) ?: return
        val newThumbPath = withContext(Dispatchers.IO) {
            copyThumbnail(original.thumbPath)
        }
        db.projectDao().insert(
            original.copy(
                id = 0,
                name = original.name + " 複本",
                thumbPath = newThumbPath,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /** Inserts a new preset and returns its row id. */
    suspend fun savePreset(name: String, stateJson: String): Long =
        db.presetDao().insert(
            PresetEntity(
                name = name,
                stateJson = stateJson,
                updatedAt = System.currentTimeMillis()
            )
        )

    /** All presets, most recently updated first. */
    suspend fun listPresets(): List<PresetEntity> = db.presetDao().listAll()

    suspend fun deletePreset(id: Long) = db.presetDao().deleteById(id)

    /** Remembers the in-progress edit so it can be restored on launch. */
    suspend fun saveSession(sourceUri: String, stateJson: String) {
        sessionPrefs.edit()
            .putString(KEY_SOURCE_URI, sourceUri)
            .putString(KEY_STATE_JSON, stateJson)
            .apply()
    }

    /** Returns (sourceUri, stateJson) of the saved session, or null. */
    suspend fun loadSession(): Pair<String, String>? {
        val sourceUri = sessionPrefs.getString(KEY_SOURCE_URI, null) ?: return null
        val stateJson = sessionPrefs.getString(KEY_STATE_JSON, null) ?: return null
        return sourceUri to stateJson
    }

    private fun copyThumbnail(thumbPath: String?): String? {
        if (thumbPath == null) return null
        val source = File(thumbPath)
        if (!source.isFile) return null
        return runCatching {
            val dir = File(appContext.filesDir, ImageLoader.THUMB_DIR).apply { mkdirs() }
            val dest = File(dir, "thumb_${System.currentTimeMillis()}.jpg")
            source.copyTo(dest, overwrite = true)
            dest.absolutePath
        }.getOrNull()
    }

    private companion object {
        const val SESSION_PREFS = "flash_lab_session"
        const val KEY_SOURCE_URI = "source_uri"
        const val KEY_STATE_JSON = "state_json"
    }
}
