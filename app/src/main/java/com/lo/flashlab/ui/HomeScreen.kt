package com.lo.flashlab.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lo.flashlab.data.PresetEntity
import com.lo.flashlab.data.ProjectEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Home — photo-first, premium minimal. Logo, hero photo (most recent project),
 * primary actions, recent projects (long-press delete / duplicate), saved presets.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    projects: List<ProjectEntity>,
    presets: List<PresetEntity>,
    hasSession: Boolean,
    onNewEdit: () -> Unit,
    onAiFlashStudio: () -> Unit,
    onGallery: () -> Unit,
    onContinue: () -> Unit,
    onOpenProject: (ProjectEntity) -> Unit,
    onDeleteProject: (ProjectEntity) -> Unit,
    onDuplicateProject: (ProjectEntity) -> Unit,
    onApplyPreset: (PresetEntity) -> Unit,
    onDeletePreset: (PresetEntity) -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(Lab.Bg).statusBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        // ---- Logo ----
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                    .background(Lab.Accent),
                contentAlignment = Alignment.Center
            ) {
                LabIcon(IconKind.Logo, tint = Lab.OnAccent, size = 34.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("FLASH LAB", color = Lab.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 5.sp)
                Text("數位相機修圖", color = Lab.Faint, fontSize = 10.sp, letterSpacing = 3.sp)
            }
        }

        // ---- Hero: most recent photo, or an aperture mark when empty ----
        val hero = projects.firstOrNull()
        val heroFileBitmap = rememberFileBitmap(hero?.thumbPath)
        val heroUriBitmap = rememberUriBitmap(hero?.sourceUri, maxDim = 900)
        val heroBitmap = heroFileBitmap ?: heroUriBitmap
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                .aspectRatio(4f / 3f).clip(RoundedCornerShape(16.dp))
                .background(Lab.BgSoft).border(1.dp, Lab.Line, RoundedCornerShape(16.dp))
                .clickable { if (hero != null) onOpenProject(hero) else onNewEdit() },
            contentAlignment = Alignment.Center
        ) {
            if (heroBitmap != null) {
                BitmapOrPlaceholder(heroBitmap, Modifier.fillMaxSize())
                Box(
                    Modifier.align(Alignment.BottomStart).padding(16.dp)
                        .clip(RoundedCornerShape(50)).background(Lab.Bg.copy(alpha = 0.72f))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        "繼續編輯 · ${hero?.name ?: ""}",
                        color = Lab.Text, fontSize = 11.sp, letterSpacing = 1.sp
                    )
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LabIcon(IconKind.Aperture, tint = Lab.LineHi, size = 72.dp)
                    Spacer(Modifier.height(14.dp))
                    Text("選一張照片開始編輯", color = Lab.Muted, fontSize = 13.sp, letterSpacing = 2.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("RICOH · FUJIFILM · CCD · Y2K", color = Lab.Faint, fontSize = 10.sp, letterSpacing = 3.sp)
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // ---- Primary actions ----
        Column(Modifier.padding(horizontal = 24.dp)) {
            PrimaryButton("＋  新編輯 NEW", onClick = onNewEdit)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionTile(
                    icon = IconKind.Bolt, en = "AI STUDIO", zh = "智慧補光",
                    modifier = Modifier.weight(1f), onClick = onAiFlashStudio
                )
                ActionTile(
                    icon = IconKind.Gallery, en = "GALLERY", zh = "相簿",
                    modifier = Modifier.weight(1f), onClick = onGallery
                )
            }
            if (hasSession) {
                Spacer(Modifier.height(10.dp))
                GhostButton("繼續上次編輯", onClick = onContinue)
            }
        }

        // ---- Recent projects ----
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 30.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("RECENT", color = Lab.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.width(8.dp))
            Text("最近專案", color = Lab.Faint, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Text("${projects.size}", color = Lab.Faint, fontSize = 12.sp)
        }
        if (projects.isEmpty()) {
            Text(
                "尚無專案 — 編輯後按儲存即可在此重新開啟",
                color = Lab.Faint, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(projects, key = { it.id }) { project ->
                    ProjectCard(
                        project = project,
                        onOpen = { onOpenProject(project) },
                        onDelete = { onDeleteProject(project) },
                        onDuplicate = { onDuplicateProject(project) }
                    )
                }
            }
            Text(
                "長按專案可複製或刪除",
                color = Lab.Faint, fontSize = 10.sp,
                modifier = Modifier.padding(start = 24.dp, top = 8.dp)
            )
        }

        // ---- Saved presets ----
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 30.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("PRESETS", color = Lab.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.width(8.dp))
            Text("我的預設", color = Lab.Faint, fontSize = 11.sp)
        }
        if (presets.isEmpty()) {
            Text(
                "尚無自訂預設 — 在濾鏡面板可儲存目前風格",
                color = Lab.Faint, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        } else {
            Column(Modifier.padding(horizontal = 24.dp)) {
                presets.forEach { preset ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(Lab.Surface).border(1.dp, Lab.Line, RoundedCornerShape(12.dp))
                            .clickable { onApplyPreset(preset) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LabIcon(IconKind.Layers, tint = Lab.Muted, size = 20.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(preset.name, color = Lab.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("點選後選照片套用", color = Lab.Faint, fontSize = 11.sp)
                        }
                        IconBtn(IconKind.Trash, "刪除預設", onClick = { onDeletePreset(preset) }, tint = Lab.Faint, size = 36)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        Spacer(Modifier.height(36.dp))
        Text(
            "原圖永遠保留",
            color = Lab.Faint, fontSize = 10.sp, letterSpacing = 2.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 28.dp)
        )
    }
}

@Composable
private fun ActionTile(icon: IconKind, en: String, zh: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Lab.Surface)
            .border(1.dp, Lab.Line, RoundedCornerShape(14.dp))
            .clickable { onClick() }.padding(16.dp)
    ) {
        LabIcon(icon, tint = Lab.Text, size = 24.dp)
        Spacer(Modifier.height(12.dp))
        Text(en, color = Lab.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text(zh, color = Lab.Faint, fontSize = 11.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectCard(
    project: ProjectEntity,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val fileThumb = rememberFileBitmap(project.thumbPath)
    val uriThumb = rememberUriBitmap(project.sourceUri, maxDim = 360)
    val thumb = fileThumb ?: uriThumb
    Column(Modifier.width(128.dp)) {
        Box {
            BitmapOrPlaceholder(
                thumb,
                Modifier.size(128.dp).clip(RoundedCornerShape(12.dp))
                    .border(1.dp, Lab.Line, RoundedCornerShape(12.dp))
                    .combinedClickable(onClick = onOpen, onLongClick = { menuOpen = true })
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("開啟 Open") },
                    onClick = { menuOpen = false; onOpen() }
                )
                DropdownMenuItem(
                    text = { Text("複製 Duplicate") },
                    onClick = { menuOpen = false; onDuplicate() }
                )
                DropdownMenuItem(
                    text = { Text("刪除 Delete", color = Lab.Danger) },
                    onClick = { menuOpen = false; onDelete() }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            project.name, color = Lab.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Text(
            SimpleDateFormat("MM/dd HH:mm", Locale.TAIWAN).format(Date(project.updatedAt)),
            color = Lab.Faint, fontSize = 10.sp
        )
    }
}
