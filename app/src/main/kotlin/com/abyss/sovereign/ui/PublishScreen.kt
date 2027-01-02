package com.abyss.sovereign.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.abyss.sovereign.data.ReleaseNotesRepository
import com.abyss.sovereign.data.SemVer
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.ui.UpdateUiState
import com.abyss.sovereign.ui.glass.GlassBanner
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.GlassTextField
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 已暂存的附件（原名 + 落盘文件）。 */
data class StagedFile(val name: String, val file: File)

private val VERSION_RE = Regex("^\\d+(\\.\\d+){1,2}$")

/**
 * 发布页 —— 仓库前身（作者公告发布器）的职责，加上深渊工具的「更新日志」通道。
 *
 * 两种内容，共用一张「版本定位」卡（线上最新 / 下版预告，与发版流水线同规则）：
 * - **作者公告** → 内容仓 index.json；可选「最低版本」：主 App 只向版本 ≥ 该值的用户展示，且每条只展示一次；
 *   选「下一版起」= 这条公告等用户升级到下一版才出现（对应 apex 的目标版本）。
 * - **更新日志** → 开发仓 `docs/release-notes/v<版本>.md`（发版流水线存在即采用）；
 *   「下一版 · 发送即发版」= 直推主干立即触发 Auto Release；「自定义未来版 · 缓发布」= 带 [skip release] 落文件，等该版本发布时采用。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PublishScreen(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val announceRepo = SovereignPrefs.announcementsRepo(context)
    val toolsRepo = SovereignPrefs.DEFAULT_TOOLS_REPO
    val releaseRepo = SovereignPrefs.DEFAULT_RELEASE_REPO

    var mode by remember { mutableIntStateOf(0) } // 0 公告 1 更新日志
    var position by remember { mutableStateOf<ReleaseNotesRepository.Position?>(null) }
    var positionError by remember { mutableStateOf<String?>(null) }
    var announcements by remember { mutableStateOf<List<Announcement>?>(null) }
    var notesFiles by remember { mutableStateOf<List<ReleaseNotesRepository.NotesFile>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var previewing by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Announcement?>(null) }
    var editing by remember { mutableStateOf<Announcement?>(null) }
    var notesEditing by remember { mutableStateOf<ReleaseNotesRepository.NotesFile?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) } // publish / publishNotes / delete / deleteNotes
    var deleteTarget by remember { mutableStateOf<Announcement?>(null) }
    var deleteNotesTarget by remember { mutableStateOf<ReleaseNotesRepository.NotesFile?>(null) }
    var historyNonce by remember { mutableIntStateOf(0) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ImageKit.MAX_IMAGES)) { uris ->
        if (uris.isNotEmpty()) state.draftImages = (state.draftImages + uris.mapNotNull { ImageKit.stage(context, it) }).take(ImageKit.MAX_IMAGES)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val staged = uris.mapNotNull { u -> ImageKit.stage(context, u)?.let { StagedFile(ImageKit.displayName(context, u), it) } }
            .filter { it.file.length() <= ImageKit.MAX_ATTACHMENT_BYTES }
        if (staged.size < uris.size) state.showToast("有附件超过 20MB，已跳过")
        state.draftFiles = state.draftFiles + staged
    }

    fun reloadAll() {
        if (!state.ready) { announcements = emptyList(); notesFiles = emptyList(); return }
        scope.launch {
            val api = state.api()
            val notes = ReleaseNotesRepository(api)
            coroutineScope {
                val pos = async { runCatching { notes.position(toolsRepo, releaseRepo) } }
                val ann = async { runCatching { AnnouncementRepository(api).list(announceRepo) } }
                pos.await().fold({ position = it; positionError = null }, { positionError = it.message ?: "版本定位不可用" })
                announcements = ann.await().getOrDefault(emptyList())
                notesFiles = position?.let { runCatching { notes.list(toolsRepo, it) }.getOrDefault(emptyList()) }
            }
        }
    }

    LaunchedEffect(state.token) { reloadAll() }

    // ── 目标版本（公告）──
    val minMode = state.announceMinMode
    val minVersion: String? = when (minMode) {
        1 -> position?.channelVersion?.takeIf { SemVer.parse(it) != null }
        2 -> position?.nextVersion
        else -> null
    }
    val minLabel = when (minMode) {
        0 -> "全部版本"
        1 -> "线上最新版起（≥ v${position?.channelVersion ?: "…"}）"
        2 -> "下一版起（≥ v${position?.nextVersion ?: "…"}）"
        else -> "自定义"
    }

    // ── 更新日志草稿 ──
    val bullets = remember(state.notesDraft) { state.notesDraft.lines().map { it.trim().removePrefix("- ").removePrefix("* ") }.filter { it.isNotEmpty() } }
    val problems = remember(bullets) { ReleaseNotesRepository(state.api()).validate(bullets) }
    val notesTarget = state.notesTargetMode
    val notesVersion: String = (if (notesTarget == 0) position?.nextVersion else state.notesCustomVersion.trim()).orEmpty()
    val notesDeferred = notesTarget == 1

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
            ScreenHeader("发布", "作者公告 · 更新日志 · 版本定位")
        }

        if (state.updateState is UpdateUiState.Available) {
            GlassBanner(
                backdrop = backdrop,
                icon = Icons.Outlined.CloudDownload,
                iconTint = MaterialTheme.colorScheme.primary,
                title = "Abyss Sovereign 新版本 v${(state.updateState as UpdateUiState.Available).manifest.versionName} 可用",
                subtitle = "前往设置页安装",
                actionLabel = "去更新",
                onAction = { state.screen = Screen.Settings }
            )
        }

        if (!state.ready) {
            GlassBanner(
                backdrop = backdrop,
                icon = Icons.Outlined.Warning,
                iconTint = MaterialTheme.colorScheme.error,
                title = "尚未配置 GitHub 令牌",
                actionLabel = "去设置",
                onAction = { state.screen = Screen.Settings }
            )
        }

        GlassEntrance(delayMillis = 40) {
            GlassSegmentBar(backdrop = backdrop, options = listOf("作者公告", "更新日志"), selected = mode, onSelect = { mode = it })
        }

        // ── 版本定位卡（两种内容共用）──
        GlassEntrance(delayMillis = 80) {
            GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                CardHeader(
                    title = "版本定位",
                    subtitle = "与发版流水线同一规则：主干版本 > 线上版本 ? 主干版本 : 线上 patch + 1",
                    busy = position == null && positionError == null,
                    actions = { GlassIconButton(onClick = { reloadAll() }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp) }
                )
                SpacerH(8.dp)
                val p = position
                if (p == null) {
                    HintText(positionError ?: "正在拉取线上版本…")
                } else {
                    DataRow("线上最新", "v${p.channelVersion}（code ${p.channelCode}）", mono = false)
                    DataRow("主干 AppInfo", "v${p.appInfoVersion}（code ${p.appInfoCode}）")
                    DataRow("下版预告", "v${p.nextVersion}")
                    SpacerH(4.dp)
                    HintText(
                        if (SemVer.gt(p.appInfoVersion, p.channelVersion)) "主干已领先线上 v${p.channelVersion} → 下一次合并 / 发版即发布 v${p.nextVersion}"
                        else "主干与线上一致 → 下次发版自动 patch 递增为 v${p.nextVersion}"
                    )
                }
            }
        }

        if (mode == 0) {
            // ══════════ 作者公告 ══════════
            GlassEntrance(delayMillis = 120) {
                GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                    CardHeader(title = "已发布公告", subtitle = "$announceRepo · 最新优先 · 点开查看 / 编辑 / 删除")
                    SpacerH(4.dp)
                    val list = announcements
                    when {
                        !state.ready -> HintText("配置令牌后显示")
                        list == null -> LoadLine()
                        list.isEmpty() -> EmptyHint("内容仓尚无公告")
                        else -> list.take(6).forEachIndexed { index, a ->
                            ListRow(
                                title = a.title,
                                subtitle = "${a.date}" + (a.minAppVersion?.let { " · 仅 ≥ v$it" } ?: "") + if (a.images.isNotEmpty()) " · ${a.images.size} 图" else "",
                                icon = Icons.Outlined.Campaign,
                                onClick = { detail = a }
                            )
                            if (index < minOf(list.size, 6) - 1) Divider()
                        }
                    }
                }
            }

            GlassEntrance(delayMillis = 160) {
                GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                    SectionTitle("向哪些版本展示")
                    SpacerH(8.dp)
                    GlassSegmentBar(
                        backdrop = backdrop,
                        options = listOf("全部版本", "线上最新版起", "下一版起", "自定义"),
                        selected = minMode,
                        onSelect = { state.announceMinMode = it }
                    )
                    if (minMode == 3) {
                        SpacerH(10.dp)
                        GlassTextField(
                            backdrop = backdrop,
                            value = state.announceMinCustom,
                            onValueChange = { state.announceMinCustom = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = "最低版本（如 0.12.280）",
                            singleLine = true,
                            supporting = "主 App 只向不低于此版本的用户展示"
                        )
                    }
                    SpacerH(8.dp)
                    HintText(
                        when (minMode) {
                            0 -> "所有已安装用户在下次升级后首次启动时看到；每条公告只展示一次"
                            1 -> "只有版本 ≥ v${position?.channelVersion ?: "线上最新"} 的用户会看到 —— 已在线上版本的用户下次升级后即可见"
                            2 -> "等用户升级到 v${position?.nextVersion ?: "下一版"} 后才出现（对应「写给下一版的公告」）"
                            else -> "自定义最低版本；留空 = 全部版本"
                        }
                    )
                }
            }

            GlassEntrance(delayMillis = 200) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassTextField(backdrop = backdrop, value = state.draftTitle, onValueChange = { state.draftTitle = it }, modifier = Modifier.fillMaxWidth(), label = "公告标题", singleLine = true)
                    GlassTextField(backdrop = backdrop, value = state.draftBody, onValueChange = { state.draftBody = it }, modifier = Modifier.fillMaxWidth(), label = "公告正文（支持换行，主 App 按纯文本展示）", minLines = 6, supporting = "当前 ${state.draftBody.length} 字")
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("配图（${state.draftImages.size}/${ImageKit.MAX_IMAGES}）")
                        GlassIconButton(
                            onClick = { if (state.draftImages.size < ImageKit.MAX_IMAGES) imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            backdrop = backdrop, icon = Icons.Filled.AddPhotoAlternate, contentDescription = "添加配图", size = 40.dp
                        )
                    }
                    if (state.draftImages.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.draftImages.forEach { img -> ImageThumb(file = img) { state.draftImages = state.draftImages - img; img.delete() } }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("附件（${state.draftFiles.size}）")
                        GlassIconButton(onClick = { filePicker.launch(arrayOf("*/*")) }, backdrop = backdrop, icon = Icons.Outlined.AttachFile, contentDescription = "添加附件", size = 40.dp)
                    }
                    if (state.draftFiles.isNotEmpty()) {
                        state.draftFiles.forEach { f ->
                            ListRow(
                                title = f.name,
                                subtitle = formatBytes(f.file.length()),
                                icon = Icons.Outlined.AttachFile,
                                onClick = { state.draftFiles = state.draftFiles - f; f.file.delete() }
                            )
                        }
                        HintText("单个附件 ≤ 20MB，原样提交到 files/；点一下移除")
                    }
                }
            }

            GlassEntrance(delayMillis = 240) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(onClick = { previewing = true }, backdrop = backdrop, modifier = Modifier.weight(1f), enabled = state.draftBody.isNotBlank(), tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) {
                        Icon(Icons.Outlined.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("效果预览", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                    GlassButton(
                        onClick = { confirm = "publish" },
                        backdrop = backdrop,
                        modifier = Modifier.weight(2f),
                        enabled = !busy && state.draftTitle.isNotBlank() && state.draftBody.isNotBlank() && state.ready,
                        tint = MaterialTheme.colorScheme.primary,
                        fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                    ) {
                        if (busy && confirm == null) {
                            CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Text(progress.ifBlank { "发布中…" }, color = MaterialTheme.colorScheme.onPrimary, maxLines = 1)
                        } else {
                            Icon(Icons.Filled.Send, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                            Text("一键发布", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else {
            // ══════════ 更新日志 ══════════
            GlassEntrance(delayMillis = 120) {
                GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                    CardHeader(title = "开发仓里的更新说明", subtitle = "$toolsRepo · docs/release-notes/")
                    SpacerH(4.dp)
                    val files = notesFiles
                    when {
                        !state.ready -> HintText("配置令牌后显示")
                        files == null -> LoadLine()
                        files.isEmpty() -> EmptyHint("开发仓还没有说明文件")
                        else -> files.take(8).forEachIndexed { index, f ->
                            ListRow(
                                title = "v${f.version} · ${f.bullets.firstOrNull() ?: "（无要点）"}",
                                subtitle = (if (f.released) "已发布" else "待发布（发版时采用）") + " · ${f.bullets.size} 条要点",
                                icon = Icons.Outlined.NewReleases,
                                iconTint = if (f.released) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                                onClick = { notesEditing = f }
                            )
                            if (index < minOf(files.size, 8) - 1) Divider()
                        }
                    }
                }
            }

            GlassEntrance(delayMillis = 160) {
                GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                    SectionTitle("发给哪个版本")
                    SpacerH(8.dp)
                    GlassSegmentBar(backdrop = backdrop, options = listOf("下一版 · 发送即发版", "自定义未来版 · 缓发布"), selected = notesTarget, onSelect = { state.notesTargetMode = it })
                    if (notesTarget == 1) {
                        SpacerH(10.dp)
                        GlassTextField(
                            backdrop = backdrop,
                            value = state.notesCustomVersion,
                            onValueChange = { state.notesCustomVersion = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = "未来版本号（如 0.13.0）",
                            singleLine = true,
                            supporting = "只落文件（提交带 [skip release]），等该版本发布时被流水线采用"
                        )
                    }
                    SpacerH(8.dp)
                    HintText(
                        if (notesTarget == 0) "下一版 = v${position?.nextVersion ?: "…"}。发送后直推开发仓主干并立即触发 Auto Release（约 15～25 分钟出新版本，用户升级后首启的「更新日志」页就是这份内容）。"
                        else "缓发布：现在只把说明文件放进开发仓，不触发发版；等用户升级到该版本时展示。"
                    )
                }
            }

            GlassEntrance(delayMillis = 200) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassTextField(
                        backdrop = backdrop,
                        value = state.notesDraft,
                        onValueChange = { state.notesDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = "更新要点（每行一条，会写成列表）",
                        minLines = 7,
                        supporting = "当前 ${bullets.size} 条 · 门禁要求 ≥ 3 条、≤ 12 条；破坏性变更写「BREAKING」并放第一行"
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (problems.isEmpty()) Icons.Outlined.CheckCircle else Icons.Outlined.Warning,
                            contentDescription = null,
                            tint = if (problems.isEmpty()) Color(0xFF2FA779) else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        SpacerW(8.dp)
                        Text(
                            if (problems.isEmpty()) "门禁预检通过：${bullets.size} 条要点" else problems.joinToString("；"),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (problems.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            GlassEntrance(delayMillis = 240) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(onClick = { previewing = true }, backdrop = backdrop, modifier = Modifier.weight(1f), enabled = bullets.isNotEmpty(), tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) {
                        Icon(Icons.Outlined.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("效果预览", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                    GlassButton(
                        onClick = { confirm = "publishNotes" },
                        backdrop = backdrop,
                        modifier = Modifier.weight(2f),
                        enabled = !busy && bullets.isNotEmpty() && notesVersion.isNotBlank() && state.ready,
                        tint = MaterialTheme.colorScheme.primary,
                        fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                    ) {
                        if (busy && confirm == null) {
                            CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Text(progress.ifBlank { "提交中…" }, color = MaterialTheme.colorScheme.onPrimary, maxLines = 1)
                        } else {
                            Icon(Icons.Outlined.RocketLaunch, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                            Text(if (notesDeferred) "缓发布到 v$notesVersion" else "发送 → 触发发版 v$notesVersion", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }

        MessageLine(message, isError = messageIsError)

        // ── 本机历史 ──
        val history = remember(historyNonce) { SovereignPrefs.history(context).filter { it.kind == "公告" || it.kind == "更新日志" } }
        if (history.isNotEmpty()) {
            val locale = LocalConfiguration.current.locales[0]
            GlassEntrance(delayMillis = 280) {
                GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                    CardHeader(title = "本机发布历史（最近 ${minOf(history.size, 6)} 条）")
                    SpacerH(4.dp)
                    history.asReversed().take(6).forEachIndexed { index, item ->
                        ListRow(
                            title = "${item.kind} · ${item.title}",
                            subtitle = SimpleDateFormat("MM-dd HH:mm", locale).format(Date(item.timeMs)) + (item.url?.let { " · $it" } ?: ""),
                            icon = if (item.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                            iconTint = if (item.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            onClick = { item.url?.let { openUrl(context, it) } }
                        )
                        if (index < minOf(history.size, 6) - 1) Divider()
                    }
                }
            }
        }
        SpacerH(6.dp)
    }

    // ── 效果预览：模拟主 App 升级首启的「作者公告 → 更新日志」两步 ──
    if (previewing) {
        val pendingNotes = notesFiles?.firstOrNull { !it.released }
        PreviewSheet(
            visible = true,
            onDismiss = { previewing = false },
            nextVersion = position?.nextVersion ?: "下一版",
            showAnnouncement = mode == 0,
            announcementTitle = state.draftTitle.ifBlank { "（无标题）" },
            announcementBody = state.draftBody.ifBlank { "（正文为空）" },
            imageCount = state.draftImages.size,
            minVersion = minVersion,
            changelogBullets = if (mode == 1) bullets else (pendingNotes?.bullets ?: emptyList()),
            changelogVersion = if (mode == 1) notesVersion.orEmpty() else (pendingNotes?.version ?: position?.nextVersion ?: "")
        )
    }

    // ── 公告详情 ──
    detail?.let { a ->
        val current = announcements?.firstOrNull { it.id == a.id } ?: a
        AnnouncementSheet(
            announcement = current, repo = announceRepo,
            onDismiss = { detail = null },
            onEdit = { detail = null; editing = current },
            onDelete = { deleteTarget = current; detail = null; confirm = "delete" }
        )
    }

    // ── 公告编辑 ──
    editing?.let { a ->
        EditAnnouncementSheet(
            initial = a, repo = announceRepo,
            onDismiss = { editing = null },
            onSave = { title, body, minV ->
                editing = null
                scope.launch {
                    busy = true
                    runCatching { AnnouncementRepository(state.api()).edit(announceRepo, "main", a.id, title, body, minV) }
                        .fold({ message = "已编辑：$title"; messageIsError = false; reloadAll() }, { message = "编辑失败：${it.message}"; messageIsError = true })
                    busy = false
                }
            }
        )
    }

    // ── 更新说明查看 / 编辑 ──
    notesEditing?.let { f ->
        NotesFileSheet(
            file = f,
            onDismiss = { notesEditing = null },
            onEdit = { text ->
                notesEditing = null
                state.notesDraft = text
                state.notesTargetMode = 1
                state.notesCustomVersion = f.version
                mode = 1
                message = "已载入 v${f.version} 的说明到编辑区；保存会覆盖开发仓里的文件" + if (f.released) "（该版本已发布，修改不会改变已推送的更新日志）" else ""
                messageIsError = false
            },
            onDelete = if (!f.released) ({ deleteNotesTarget = f; notesEditing = null; confirm = "deleteNotes" }) else null
        )
    }

    // ── 确认框 ──
    when (confirm) {
        "publish" -> {
            val title = state.draftTitle.trim()
            val minV = minMode.takeIf { it == 3 }?.let { state.announceMinCustom.trim().takeIf { v -> v.isNotBlank() && VERSION_RE.matches(v) } } ?: minVersion
            ConfirmDialog(
                title = "发布这条公告？",
                text = buildString {
                    append(title).append('\n')
                    append("推送到 ").append(announceRepo).append("（单个原子 commit）\n")
                    append("展示范围：").append(minLabel)
                },
                confirmLabel = "发布",
                busy = busy,
                onDismiss = { if (!busy) confirm = null },
                onConfirm = {
                    busy = true
                    scope.launch {
                        val outcome = runCatching {
                            val compressed = withContext(Dispatchers.IO) { state.draftImages.map { ImageKit.compress(context, it) } }
                            AnnouncementRepository(state.api()).publish(
                                draft = PublishDraft(title, state.draftBody.trim(), minV, compressed.map { it.readBytes() }, state.draftFiles.map { it.name to it.file.readBytes() }),
                                repo = announceRepo, branch = "main", onProgress = { progress = it }
                            )
                        }
                        busy = false; confirm = null; progress = ""
                        outcome.fold(
                            onSuccess = { r ->
                                SovereignPrefs.addHistory(context, SovereignPrefs.HistoryItem(System.currentTimeMillis(), "公告", title, true, r.commitUrl))
                                message = "已发布：$title → ${r.commitUrl}"; messageIsError = false
                                state.draftTitle = ""; state.draftBody = ""; state.draftImages = emptyList(); state.draftFiles = emptyList(); state.announceMinMode = 0
                                ImageKit.clearCache(context); historyNonce++; reloadAll()
                            },
                            onFailure = { e ->
                                SovereignPrefs.addHistory(context, SovereignPrefs.HistoryItem(System.currentTimeMillis(), "公告", title, false, null))
                                message = "发布失败：${e.message}"; messageIsError = true; historyNonce++
                            }
                        )
                    }
                }
            )
        }
        "publishNotes" -> {
            ConfirmDialog(
                title = if (notesDeferred) "缓发布到 v$notesVersion？" else "发送并触发发版 v$notesVersion？",
                text = if (notesDeferred)
                    "把 ${bullets.size} 条要点写入 $toolsRepo 的 docs/release-notes/v$notesVersion.md（提交带 [skip release]，不发版）。"
                else
                    "把 ${bullets.size} 条要点写入 $toolsRepo 的 docs/release-notes/v$notesVersion.md，并直推主干 —— Auto Release 会立即开始构建并发布 v$notesVersion。",
                confirmLabel = if (notesDeferred) "缓发布" else "发送",
                busy = busy,
                onDismiss = { if (!busy) confirm = null },
                onConfirm = {
                    busy = true
                    scope.launch {
                        val outcome = runCatching { ReleaseNotesRepository(state.api()).publish(toolsRepo, notesVersion.orEmpty(), bullets, notesDeferred) }
                        busy = false; confirm = null
                        outcome.fold(
                            onSuccess = { r ->
                                SovereignPrefs.addHistory(context, SovereignPrefs.HistoryItem(System.currentTimeMillis(), "更新日志", "v$notesVersion", true, r.htmlUrl))
                                message = (if (notesDeferred) "已缓发布到 v$notesVersion" else "已发送，发版已触发：v$notesVersion") + " → " + r.htmlUrl
                                messageIsError = false
                                state.notesDraft = ""; state.notesTargetMode = 0
                                historyNonce++; reloadAll()
                                if (!notesDeferred) { OpsCache.runs = null; state.opsRepo = toolsRepo; state.opsTab = com.abyss.sovereign.OpsTab.Runs }
                            },
                            onFailure = { e ->
                                SovereignPrefs.addHistory(context, SovereignPrefs.HistoryItem(System.currentTimeMillis(), "更新日志", "v$notesVersion", false, null))
                                message = "提交失败：${e.message}"; messageIsError = true; historyNonce++
                            }
                        )
                    }
                }
            )
        }
        "delete" -> {
            val target = deleteTarget ?: return
            ConfirmDialog(
                title = "删除公告「${target.title}」？",
                text = "将从 index.json 移除该条目，并删除其 ${target.images.size} 张配图与 ${target.files.size} 个附件（单个原子 commit，不可撤销）。",
                confirmLabel = "删除", danger = true, busy = busy,
                onDismiss = { if (!busy) { confirm = null; deleteTarget = null } },
                onConfirm = {
                    busy = true
                    scope.launch {
                        val r = runCatching { AnnouncementRepository(state.api()).delete(announceRepo, "main", target.id) }
                        busy = false; confirm = null; deleteTarget = null
                        r.fold({ message = "已删除：${target.title}"; messageIsError = false; reloadAll() }, { message = "删除失败：${it.message}"; messageIsError = true })
                    }
                }
            )
        }
        "deleteNotes" -> {
            val f = deleteNotesTarget ?: return
            ConfirmDialog(
                title = "删除 v${f.version} 的说明文件？",
                text = "从开发仓移除 ${f.path}；该版本尚未发布，发版时将回退为自动抽取要点。",
                confirmLabel = "删除", danger = true, busy = busy,
                onDismiss = { if (!busy) { confirm = null; deleteNotesTarget = null } },
                onConfirm = {
                    busy = true
                    scope.launch {
                        val r = runCatching { state.api().commitFiles(toolsRepo, "main", "docs(release-notes): 移除 v${f.version} 说明（via Abyss Sovereign） [skip release]", emptyList(), deletions = listOf(f.path)) }
                        busy = false; confirm = null; deleteNotesTarget = null
                        r.fold({ message = "已删除 v${f.version} 的说明"; messageIsError = false; reloadAll() }, { message = "删除失败：${it.message}"; messageIsError = true })
                    }
                }
            )
        }
    }
}

/** 配图缩略图（inSampleSize 解码；右上 ✕ 移除并删缓存文件）。 */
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
        val shape = RoundedCornerShape(14.dp)
        if (bitmap != null) {
            Image(bitmap = bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(88.dp).clip(shape), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.size(88.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant))
        }
        Box(
            modifier = Modifier.align(Alignment.TopEnd).size(24.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.Close, contentDescription = "移除配图", modifier = Modifier.size(14.dp), tint = Color.White) }
    }
}

/** 效果预览：1:1 模拟主 App 升级首启的两步（① 作者公告 → ② 更新日志）。 */
@Composable
private fun PreviewSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    nextVersion: String,
    showAnnouncement: Boolean,
    announcementTitle: String,
    announcementBody: String,
    imageCount: Int,
    minVersion: String?,
    changelogVersion: String,
    changelogBullets: List<String>
) {
    var step by remember { mutableIntStateOf(0) }
    GlassSheet(visible = visible, onDismiss = onDismiss, title = "效果预览", subtitle = "主 App 升级后首启：作者公告 →「下一步」→ 更新日志", actions = {
        if (step == 0) {
            GlassButton(onClick = { step = 1 }, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f), enabled = changelogBullets.isNotEmpty() || !showAnnouncement) {
                Text("下一步 · 更新日志", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
            }
        } else {
            GlassButton(onClick = onDismiss, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                Text("完成", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
            }
        }
    }) {
        GlassSegmentBar(backdrop = LocalBackdrop.current, options = listOf("① 作者公告", "② 更新日志"), selected = step, onSelect = { step = it })
        if (step == 0) {
            if (!showAnnouncement) {
                EmptyHint("这次没有新的作者公告（用户点「下一步」直接看更新日志）")
            } else {
                Text(announcementTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = OnBackground())
                HintText(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + (minVersion?.let { " · 仅向 ≥ v$it 展示" } ?: ""))
                SpacerH(10.dp)
                Text(announcementBody, style = MaterialTheme.typography.bodyLarge, color = OnBackground())
                if (imageCount > 0) {
                    SpacerH(12.dp)
                    HintText("配图 $imageCount 张（发布后自动压缩为最长边 ≤1600px 的 JPEG，弹窗内图廊展示）")
                }
            }
        } else {
            if (changelogBullets.isEmpty()) {
                EmptyHint("v$nextVersion 还没有更新说明 —— 发版时流水线会从提交历史自动抽取要点")
            } else {
                Text("v$changelogVersion 更新内容", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                SpacerH(8.dp)
                changelogBullets.forEach { Text("•  $it", style = MaterialTheme.typography.bodyLarge, color = OnBackground(), modifier = Modifier.padding(vertical = 3.dp)) }
            }
        }
    }
}

/** 公告详情（玻璃浮层）。 */
@Composable
private fun AnnouncementSheet(announcement: Announcement, repo: String, onDismiss: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    GlassSheet(
        visible = true, onDismiss = onDismiss, title = announcement.title,
        subtitle = listOfNotNull(announcement.date, announcement.minAppVersion?.let { "仅 ≥ v$it" }).joinToString(" · "),
        actions = {
            GlassButton(onClick = onEdit, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp) {
                Icon(Icons.Outlined.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                SpacerW(6.dp); Text("编辑", style = MaterialTheme.typography.labelLarge, color = OnBackground())
            }
            GlassButton(onClick = onDelete, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.error, fill = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)) {
                Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                SpacerW(6.dp); Text("删除", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            }
        }
    ) {
        Text(announcement.body, style = MaterialTheme.typography.bodyLarge, color = OnBackground())
        if (announcement.images.isNotEmpty()) {
            SectionTitle("配图（${announcement.images.size}）")
            announcement.images.forEach { path ->
                ListRow(title = path, icon = Icons.Outlined.Visibility, onClick = { openUrl(context, "https://raw.githubusercontent.com/$repo/main/$path") })
            }
        }
        if (announcement.files.isNotEmpty()) {
            SectionTitle("附件（${announcement.files.size}）")
            announcement.files.forEach { f ->
                ListRow(title = f.name, subtitle = formatBytes(f.sizeBytes), icon = Icons.Outlined.AttachFile, onClick = { openUrl(context, "https://raw.githubusercontent.com/$repo/main/${f.path}") })
            }
        }
    }
}

/** 编辑公告（玻璃浮层）。 */
@Composable
private fun EditAnnouncementSheet(initial: Announcement, repo: String, onDismiss: () -> Unit, onSave: (String, String, String?) -> Unit) {
    var title by remember { mutableStateOf(initial.title) }
    var body by remember { mutableStateOf(initial.body) }
    var minV by remember { mutableStateOf(initial.minAppVersion.orEmpty()) }
    GlassSheet(visible = true, onDismiss = onDismiss, title = "编辑公告", subtitle = repo, actions = {
        GlassButton(
            onClick = { onSave(title.trim(), body.trim(), minV.trim().takeIf { it.isNotBlank() }) },
            backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp,
            enabled = title.isNotBlank() && body.isNotBlank() && (minV.isBlank() || VERSION_RE.matches(minV.trim())),
            tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        ) { Text("保存", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold) }
    }) {
        BareTextField(value = title, onValueChange = { title = it }, label = "标题", singleLine = true)
        BareTextField(value = body, onValueChange = { body = it }, label = "正文", minLines = 6)
        BareTextField(value = minV, onValueChange = { minV = it }, label = "最低版本（留空 = 全部）", singleLine = true, supporting = "如 0.12.280")
    }
}

/** 更新说明文件（玻璃浮层）。 */
@Composable
private fun NotesFileSheet(file: ReleaseNotesRepository.NotesFile, onDismiss: () -> Unit, onEdit: (String) -> Unit, onDelete: (() -> Unit)?) {
    GlassSheet(visible = true, onDismiss = onDismiss, title = "v${file.version} 发布要点", subtitle = (if (file.released) "已发布" else "待发布") + " · ${file.path}", actions = {
        GlassButton(onClick = { onEdit(file.bullets.joinToString("\n")) }, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp) {
            Icon(Icons.Outlined.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            SpacerW(6.dp); Text("载入编辑", style = MaterialTheme.typography.labelLarge, color = OnBackground())
        }
        if (onDelete != null) {
            GlassButton(onClick = onDelete, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.error, fill = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)) {
                Text("删除", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            }
        }
    }) {
        if (file.bullets.isEmpty()) EmptyHint("没有要点") else file.bullets.forEach { Text("•  $it", style = MaterialTheme.typography.bodyLarge, color = OnBackground(), modifier = Modifier.padding(vertical = 3.dp)) }
    }
}
