package com.lo.flashlab.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.lo.flashlab.data.ImageLoader
import com.lo.flashlab.data.PresetEntity
import com.lo.flashlab.data.ProjectEntity
import com.lo.flashlab.data.ProjectRepository
import com.lo.flashlab.engine.EditState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface Screen {
    data object Home : Screen
    data class Editor(
        val uriString: String,
        val initialState: EditState,
        val initialTool: Tool
    ) : Screen
}

/** What the next photo-picker result should open as. */
private enum class PickPurpose { NewEdit, AiFlash, Gallery, ApplyPreset }

/**
 * App shell: Home <-> Editor navigation, Photo Picker, repository loading.
 * All persistence goes through [ProjectRepository] (data module).
 */
@Composable
fun FlashLabApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { ProjectRepository(context.applicationContext) }

    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var projects by remember { mutableStateOf<List<ProjectEntity>>(emptyList()) }
    var presets by remember { mutableStateOf<List<PresetEntity>>(emptyList()) }
    var session by remember { mutableStateOf<Pair<String, String>?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }

    var pickPurpose by remember { mutableStateOf(PickPurpose.NewEdit) }
    var importing by remember { mutableStateOf(false) }
    var pendingPresetState by remember { mutableStateOf<EditState?>(null) }

    LaunchedEffect(refreshKey) {
        projects = runCatching { repository.listProjects() }.getOrDefault(emptyList())
        presets = runCatching { repository.listPresets() }.getOrDefault(emptyList())
        session = runCatching { repository.loadSession() }.getOrNull()
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun openPicked(uri: android.net.Uri) {
        // Copy into app-private storage first: picker grants can expire,
        // which previously made imported photos unreadable. The copy is
        // what the editor, projects and session all reference.
        importing = true
        scope.launch {
            val local = withContext(Dispatchers.IO) {
                runCatching { ImageLoader.importCopy(context, uri) }.getOrNull()
            }
            importing = false
            val target = (local ?: uri).toString()
            screen = when (pickPurpose) {
                PickPurpose.NewEdit, PickPurpose.Gallery -> Screen.Editor(
                    uriString = target,
                    initialState = EditState(),
                    initialTool = Tool.Filters
                )
                PickPurpose.AiFlash -> Screen.Editor(
                    uriString = target,
                    initialState = EditState(flashEnabled = true, autoFlash = true),
                    initialTool = Tool.Flash
                )
                PickPurpose.ApplyPreset -> Screen.Editor(
                    uriString = target,
                    initialState = pendingPresetState ?: EditState(),
                    initialTool = Tool.Filters
                )
            }
            pendingPresetState = null
        }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        openPicked(uri)
    }

    // Fallback document picker: some devices' photo picker cannot launch
    // or returns nothing readable; OpenDocument always can.
    val docPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        openPicked(uri)
    }

    fun pick(purpose: PickPurpose) {
        pickPurpose = purpose
        // Gallery goes through the document picker (browses all storage);
        // other entries use the system photo picker, with document
        // fallback if it cannot launch on this device.
        if (purpose == PickPurpose.Gallery) {
            runCatching { docPicker.launch(arrayOf("image/*")) }
                .onFailure { toast("無法開啟相簿") }
            return
        }
        runCatching {
            picker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }.onFailure {
            runCatching { docPicker.launch(arrayOf("image/*")) }
                .onFailure { toast("無法開啟相簿") }
        }
    }

    Box(Modifier.fillMaxSize().background(Lab.Bg)) {
        Crossfade(targetState = screen, label = "screen") { current ->
            when (current) {
                is Screen.Home -> HomeScreen(
                    projects = projects,
                    presets = presets,
                    hasSession = session != null,
                    onNewEdit = { pick(PickPurpose.NewEdit) },
                    onAiFlashStudio = { pick(PickPurpose.AiFlash) },
                    onGallery = { pick(PickPurpose.Gallery) },
                    onContinue = {
                        val s = session
                        if (s != null) {
                            screen = Screen.Editor(
                                uriString = s.first,
                                initialState = parseState(s.second),
                                initialTool = Tool.Filters
                            )
                        }
                    },
                    onOpenProject = { project ->
                        screen = Screen.Editor(
                            uriString = project.sourceUri,
                            initialState = parseState(project.stateJson),
                            initialTool = Tool.Filters
                        )
                    },
                    onDeleteProject = { project ->
                        scope.launch {
                            runCatching { repository.deleteProject(project.id) }
                                .onSuccess { toast("專案已刪除"); refreshKey++ }
                                .onFailure { toast("刪除失敗") }
                        }
                    },
                    onDuplicateProject = { project ->
                        scope.launch {
                            runCatching { repository.duplicateProject(project.id) }
                                .onSuccess { toast("專案已複製"); refreshKey++ }
                                .onFailure { toast("複製失敗") }
                        }
                    },
                    onApplyPreset = { preset ->
                        pendingPresetState = parseState(preset.stateJson)
                        pick(PickPurpose.ApplyPreset)
                    },
                    onDeletePreset = { preset ->
                        scope.launch {
                            runCatching { repository.deletePreset(preset.id) }
                                .onSuccess { toast("預設已刪除"); refreshKey++ }
                                .onFailure { toast("刪除失敗") }
                        }
                    }
                )
                is Screen.Editor -> EditorScreen(
                    uriString = current.uriString,
                    initialState = current.initialState,
                    initialTool = current.initialTool,
                    repository = repository,
                    onBack = {
                        screen = Screen.Home
                        refreshKey++
                    },
                    onProjectSaved = { refreshKey++ }
                )
            }
        }
        if (importing) {
            Box(
                Modifier.fillMaxSize().background(Lab.Bg.copy(alpha = 0.72f)),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                androidx.compose.material3.CircularProgressIndicator(color = Lab.Accent)
            }
        }
    }
}

private fun parseState(json: String): EditState =
    runCatching { EditState.fromJson(json) }.getOrNull() ?: EditState()
