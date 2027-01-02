package com.abyss.sovereign.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.Screen
import com.abyss.sovereign.data.Announcement
import com.abyss.sovereign.data.AnnouncementRepository
import com.abyss.sovereign.data.ImageKit
import com.abyss.sovereign.data.PublishDraft
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.ui.glass.GlassBanner
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassDivider
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.GlassTextField
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

/** 已暂存的附件（原名 + 落盘文件）。 */
data class StagedFile(val name: String, val file: File)

private sealed interface PublishResult {
    data class Success(val title: String, val commitUrl: String, val id: String) : PublishResult
    data class Failure(val message: String) : PublishResult
}

private val VERSION_RE = Regex("^\\d+(\\.\\d+){0,3}$")

/**
 * 公告发布页 —— 仓库前身（作者公告发布器）的全部职责，用液态玻璃重做：
 * 已发布公告（可查看 / 删除）→ 编辑器（标题 / 正文 / 最低版本 / 配图 / 附件）→ 效果预览 → 一键发布 → 本机历史。
 * 内容仓契约不变：index.json（abyss-announcements-v1）+ media/ + files/，单个原子 commit。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AnnounceScreen(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = SovereignPrefs.announcementsRepo(context)

    var existing by remember { mutableStateOf<Load<List<Announcement>>>(Load.Idle) }
    var sending by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<PublishResult?>(null) }
    var previewing by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Announcement?>(null) }
    var confirmDelete by remember { mutableStateOf<Announcement?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var historyNonce by remember { mutableIntStateOf(0) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ImageKit.MAX_IMAGES)) { uris ->
        if (uris.isNotEmpty()) {
            state.draftImages = (state.draftImages + uris.mapNotNull { ImageKit.stage(context, it) }).take(ImageKit.MAX_IMAGES)
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val staged = uris.mapNotNull { u -> ImageKit.stage(context, u)?.let { StagedFile(ImageKit.displayName(context, u), it) } }
            .filter { it.file.length() <= ImageKit.MAX_ATTACHMENT_BYTES }
        if (staged.size < uris.size) state.showToast("有附件超过 20MB，已跳过")
        state.draftFiles = state.draftFiles + staged
    }

    fun reloadExisting() {
        if (!state.ready) { existing = Load.Ready(emptyList()); return }
        scope.launch {
            existing = Load.Loading
            existing = runCatching { AnnouncementRepository(state.api()).list(repo) }
                .fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "读取失败") })
        }
    }

    LaunchedEffect(state.token) { reloadExisting() }

    fun publish() {
        if (sending) return
        val title = state.draftTitle.trim()
        val body = state.draftBody.trim()
        if (title.isEmpty() || body.isEmpty()) {
            result = PublishResult.Failure("标题和正文不能为空")
            return
        }
        val minVersion = state.draftMinVersion.trim()
        if (minVersion.isNotEmpty() && !VERSION_RE.matches(minVersion)) {
            result = PublishResult.Failure("最低版本格式应为 X.Y 或 X.Y.Z（如 0.12.80）—— 当前：$minVersion")
            return
        }
        sending = true
        result = null
        scope.launch {
            val outcome = runCatching {
                val compressed = withContext(Dispatchers.IO) { state.draftImages.map { ImageKit.compress(context, it) } }
                val attachments = state.draftFiles.map { it.name to it.file.readBytes() }
                AnnouncementRepository(state.api()).publish(
                    draft = PublishDraft(title, body, minVersion.ifBlank { null }, compressed.map { it.readBytes() }, attachments),
                    repo = repo,
                    branch = "main",
                    onProgress = { progress = it }
                )
            }
            outcome.fold(
                onSuccess = { r ->
                    SovereignPrefs.addHistory(context, SovereignPrefs.HistoryItem(System.currentTimeMillis(), "公告", title, true, r.commitUrl))
                    result = PublishResult.Success(title, r.commitUrl, r.id)
                    state.draftTitle = ""; state.draftBody = ""; state.draftMinVersion = ""
                    state.draftImages = emptyList(); state.draftFiles = emptyList()
                    ImageKit.clearCache(context)
                    historyNonce++
                },
                onFailure = { e ->
                    SovereignPrefs.addHistory(context, SovereignPrefs.HistoryItem(System.currentTimeMillis(), "公告", title, false, null))
                    result = PublishResult.Failure(e.message ?: "未知错误")
                }
            )
            sending = false
            progress = ""
            reloadExisting()
        }
    }

    if (previewing) {
        AlertDialog(
            onDismissRequest = { previewing = false },
            title = { Text(state.draftTitle.ifBlank { "（无标题）" }, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    HintText("主 App 升级后首启展示 · ${SimpleDateFormat("yyyy-MM-dd").format(Date())}")
                    SpacerH(10.dp)
                    Text(state.draftBody.ifBlank { "（正文为空）" }, style = MaterialTheme.typography.bodyMedium)
                    if (state.draftImages.isNotEmpty()) {
                        SpacerH(10.dp)
                        HintText("配图 ${state.draftImages.size} 张（发布后自动压缩为最长边 ≤1600px 的 JPEG）")
                    }
                    if (state.draftFiles.isNotEmpty()) {
                        SpacerH(4.dp)
                        HintText("附件 ${state.draftFiles.size} 个：${state.draftFiles.joinToString("、") { it.name }}")
                    }
                    if (state.draftMinVersion.isNotBlank()) {
                        SpacerH(4.dp)
                        HintText("仅向不低于 v${state.draftMinVersion.trim()} 的版本展示")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { previewing = false }) { Text("知道了") } }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GlassEntrance(delayMillis = 0) {
            ScreenHeader("公告发布", "写到 $repo · 主 App 升级后首启展示")
        }

        if (!state.ready) {
            GlassEntrance {
                GlassBanner(
                    backdrop = backdrop,
                    icon = Icons.Outlined.Warning,
                    iconTint = MaterialTheme.colorScheme.error,
                    title = "尚未配置 GitHub 令牌",
                    subtitle = "发布公告需要对内容仓的写权限",
                    actionLabel = "去设置",
                    onAction = { state.screen = Screen.Settings }
                )
            }
        }

        // ── 已发布公告 ──
        GlassEntrance(delayMillis = 40) {
            GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                CardHeader(
                    title = "已发布公告",
                    subtitle = "最新优先 · 点开查看 / 删除",
                    busy = existing is Load.Loading,
                    actions = { GlassIconButton(onClick = { reloadExisting() }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp) }
                )
                SpacerH(6.dp)
                when (val l = existing) {
                    is Load.Failed -> HintText(l.message)
                    is Load.Ready -> if (l.data.isEmpty()) HintText("内容仓尚无公告") else l.data.take(8).forEachIndexed { index, a ->
                        ListRow(
                            icon = Icons.Outlined.Campaign,
                            title = a.title,
                            subtitle = "${a.date}" + (a.minAppVersion?.let { " · 仅 ≥ v$it" } ?: "") + if (a.images.isNotEmpty()) " · ${a.images.size} 图" else "",
                            onClick = { detail = a }
                        )
                        if (index < minOf(l.data.size, 8) - 1) GlassDivider()
                    }
                    else -> HintText("加载中…")
                }
            }
        }

        // ── 编辑器 ──
        GlassEntrance(delayMillis = 80) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassTextField(
                    backdrop = backdrop,
                    value = state.draftTitle,
                    onValueChange = { state.draftTitle = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = "公告标题",
                    singleLine = true
                )
                GlassTextField(
                    backdrop = backdrop,
                    value = state.draftBody,
                    onValueChange = { state.draftBody = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = "公告正文（支持换行，主 App 按纯文本展示）",
                    minLines = 6,
                    supporting = "当前 ${state.draftBody.length} 字"
                )
                GlassTextField(
                    backdrop = backdrop,
                    value = state.draftMinVersion,
                    onValueChange = { state.draftMinVersion = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = "仅向不低于此版本展示（留空 = 全部）",
                    singleLine = true
                )

                // 配图
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "配图（${state.draftImages.size}/${ImageKit.MAX_IMAGES}）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    GlassIconButton(
                        onClick = {
                            if (state.draftImages.size < ImageKit.MAX_IMAGES) {
                                imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        },
                        backdrop = backdrop,
                        icon = Icons.Filled.AddPhotoAlternate,
                        contentDescription = "添加配图",
                        size = 38.dp
                    )
                }
                if (state.draftImages.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.draftImages.forEach { img ->
                            ImageThumb(file = img) {
                                state.draftImages = state.draftImages - img
                                img.delete()
                            }
                        }
                    }
                }

                // 附件
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "附件（${state.draftFiles.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    GlassIconButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        backdrop = backdrop,
                        icon = Icons.Outlined.AttachFile,
                        contentDescription = "添加附件",
                        size = 38.dp
                    )
                }
                if (state.draftFiles.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.draftFiles.forEach { f ->
                            GlassChip(
                                backdrop = backdrop,
                                selected = false,
                                label = "${f.name.take(22)}（${formatBytes(f.file.length())}）",
                                onClick = { state.draftFiles = state.draftFiles - f; f.file.delete() },
                                icon = Icons.Outlined.Close
                            )
                        }
                    }
                    HintText("单个附件 ≤ 20MB，原样提交到 files/")
                }
            }
        }

        // ── 预览 + 发布 ──
        GlassEntrance(delayMillis = 120) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(
                    onClick = { previewing = true },
                    backdrop = backdrop,
                    modifier = Modifier.weight(1f),
                    enabled = state.draftBody.isNotBlank(),
                    tint = MaterialTheme.colorScheme.primary,
                    fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Icon(Icons.Outlined.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("效果预览", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
                GlassButton(
                    onClick = { publish() },
                    backdrop = backdrop,
                    modifier = Modifier.weight(2f),
                    enabled = !sending && state.draftTitle.isNotBlank() && state.draftBody.isNotBlank() && state.ready,
                    tint = MaterialTheme.colorScheme.primary,
                    fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                ) {
                    if (sending) {
                        CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Text(progress.ifBlank { "发布中…" }, color = MaterialTheme.colorScheme.onPrimary, maxLines = 1)
                    } else {
                        Icon(Icons.Filled.Send, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                        Text("一键发布", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // ── 结果 ──
        AnimatedVisibility(visible = result != null, enter = fadeIn() + expandVertically()) {
            result?.let { r ->
                GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                    when (r) {
                        is PublishResult.Success -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                SpacerW(8.dp)
                                Text("已发布：${r.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
                            }
                            SpacerH(6.dp)
                            HintText("单个原子 commit 已推送到 $repo；主 App 升级后首启即展示。")
                            SpacerH(10.dp)
                            GlassButton(onClick = { openUrl(context, r.commitUrl) }, backdrop = backdrop, height = 42.dp) {
                                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                SpacerW(6.dp)
                                Text("查看提交", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        is PublishResult.Failure -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                SpacerW(8.dp)
                                Text("发布失败", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                            }
                            SpacerH(6.dp)
                            HintText(r.message)
                        }
                    }
                }
            }
        }

        // ── 本机历史 ──
        val history = remember(historyNonce) { SovereignPrefs.history(context).filter { it.kind == "公告" } }
        if (history.isNotEmpty()) {
            val locale = LocalConfiguration.current.locales[0]
            GlassEntrance(delayMillis = 160) {
                GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                    CardHeader(title = "本机发布历史（最近 ${minOf(history.size, 8)} 条）")
                    SpacerH(6.dp)
                    history.asReversed().take(8).forEachIndexed { index, item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                HintText(SimpleDateFormat("MM-dd HH:mm", locale).format(Date(item.timeMs)))
                            }
                            Text(
                                if (item.ok) "✓" else "✗",
                                color = if (item.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (index < minOf(history.size, 8) - 1) GlassDivider()
                    }
                }
            }
        }
        SpacerH(6.dp)
    }

    // ── 公告详情（底部弹层）──
    detail?.let { a ->
        ModalBottomSheet(
            onDismissRequest = { detail = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            AnnouncementDetail(
                announcement = a,
                repo = repo,
                onDelete = { detail = null; confirmDelete = a }
            )
        }
    }

    // ── 删除确认 ──
    confirmDelete?.let { a ->
        ConfirmDialog(
            title = "删除公告「${a.title}」？",
            text = "将从 index.json 移除该条目，并删除其 ${a.images.size} 张配图与 ${a.files.size} 个附件（单个原子 commit，不可撤销）。",
            confirmLabel = "删除",
            danger = true,
            busy = deleting,
            onDismiss = { if (!deleting) confirmDelete = null },
            onConfirm = {
                deleting = true
                scope.launch {
                    val r = runCatching { AnnouncementRepository(state.api()).delete(repo, "main", a.id) }
                    deleting = false
                    confirmDelete = null
                    r.fold(
                        onSuccess = { state.showToast("已删除：${a.title}"); reloadExisting() },
                        onFailure = { state.showToast("删除失败：${it.message}") }
                    )
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnnouncementDetail(announcement: Announcement, repo: String, onDelete: () -> Unit) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(announcement.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        HintText(
            listOfNotNull(announcement.date, announcement.minAppVersion?.let { "仅 ≥ v$it" }, "id ${announcement.id}").joinToString(" · ")
        )
        Text(announcement.body, style = MaterialTheme.typography.bodyMedium)
        if (announcement.images.isNotEmpty()) {
            SectionTitle("配图（${announcement.images.size}）")
            announcement.images.forEach { path ->
                ListRow(
                    icon = Icons.Outlined.Visibility,
                    title = path,
                    onClick = { openUrl(context, "https://raw.githubusercontent.com/$repo/main/$path") }
                )
            }
        }
        if (announcement.files.isNotEmpty()) {
            SectionTitle("附件（${announcement.files.size}）")
            announcement.files.forEach { f ->
                ListRow(
                    icon = Icons.Outlined.AttachFile,
                    title = f.name,
                    subtitle = formatBytes(f.sizeBytes),
                    onClick = { openUrl(context, "https://raw.githubusercontent.com/$repo/main/${f.path}") }
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(
                onClick = { openUrl(context, "https://github.com/$repo/blob/main/index.json") },
                backdrop = backdrop, height = 44.dp, modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                SpacerW(6.dp)
                Text("index.json", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            GlassButton(
                onClick = onDelete,
                backdrop = backdrop, height = 44.dp, modifier = Modifier.weight(1f),
                tint = MaterialTheme.colorScheme.error, fill = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                SpacerW(6.dp)
                Text("删除公告", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** 配图缩略图（inSampleSize 解码防内存峰值；右上 ✕ 移除并删缓存文件）。 */
@Composable
private fun ImageThumb(file: File, onRemove: () -> Unit) {
    val bitmap = remember(file.absolutePath) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 256)
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }
    Box {
        val shape = RoundedCornerShape(12.dp)
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(84.dp).clip(shape),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(Modifier.size(84.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant))
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Close, contentDescription = "移除配图", modifier = Modifier.size(14.dp), tint = Color.White)
        }
    }
}
