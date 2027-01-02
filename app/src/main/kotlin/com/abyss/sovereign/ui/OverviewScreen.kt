package com.abyss.sovereign.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.OpsTab
import com.abyss.sovereign.Screen
import com.abyss.sovereign.data.Announcement
import com.abyss.sovereign.data.AnnouncementRepository
import com.abyss.sovereign.data.ActionsRepository
import com.abyss.sovereign.data.ChannelVersion
import com.abyss.sovereign.data.OrgRepo
import com.abyss.sovereign.data.OrgRepository
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.data.WorkflowRun
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.data.runsAcross
import com.abyss.sovereign.ui.glass.GlassBanner
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 快捷操作（总览页）：全部是 workflow_dispatch，必须经确认对话框。 */
private enum class QuickAction(val repo: String, val workflow: String, val title: String, val subtitle: String, val inputs: Map<String, String>) {
    SignRegistry(SovereignPrefs.DEFAULT_TOOLS_REPO, "anur-registry-sign.yml", "重签模块注册表", "Sign Anur Registry", mapOf("registry_ref" to "main")),
    OrgPage("abyss-tool/abyss-tool.github.io", "pages.yml", "重建组织主页", "Pages", emptyMap()),
    SyncPlugins("abyss-tool/Abyss-Plugins", "sync-index.yml", "同步插件索引", "Sync Index", emptyMap()),
    ReadmeMetrics(SovereignPrefs.DEFAULT_TOOLS_REPO, "readme-metrics.yml", "刷新仓库指标", "README 指标", emptyMap())
}

/**
 * 总览页：身份 · 组织脉搏（含近 7 天运行图）· 深渊工具发布通道 · 快捷操作 · 仓库 · 最新公告。
 * 一屏只有 5～6 张玻璃面；列表行两行；数字用大字。
 */
@Composable
fun OverviewScreen(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val org = state.org
    val releaseRepo = SovereignPrefs.DEFAULT_RELEASE_REPO
    val announceRepo = SovereignPrefs.announcementsRepo(context)

    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var counts by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var channel by remember { mutableStateOf<ChannelVersion?>(null) }
    var nextVersion by remember { mutableStateOf<String?>(null) }
    var healthVerdict by remember { mutableStateOf<String?>(null) }
    var failures24h by remember { mutableStateOf<Int?>(null) }
    var week by remember { mutableStateOf<Pair<List<Int>, List<Int>>?>(null) }
    var latestAnnounce by remember { mutableStateOf<Announcement?>(null) }
    var confirm by remember { mutableStateOf<QuickAction?>(null) }
    var dispatching by remember { mutableStateOf(false) }
    var showAllRepos by remember { mutableStateOf(false) }
    var hubRepo by remember { mutableStateOf<String?>(null) }
    var avatar by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

    fun reload() {
        if (!state.ready) return
        scope.launch {
            loading = true; error = null
            val api = state.api()
            val orgRepo = OrgRepository(api, org)
            coroutineScope {
                val repos = async { runCatching { state.ensureRepos(refresh = true) } }
                val cnt = async { runCatching { orgRepo.openCounts() } }
                val ch = async { runCatching { orgRepo.channelVersion(releaseRepo) } }
                val hh = async { runCatching { orgRepo.channelHealth(releaseRepo) } }
                val pos = async { runCatching { com.abyss.sovereign.data.ReleaseNotesRepository(api).position(SovereignPrefs.DEFAULT_TOOLS_REPO, releaseRepo) } }
                val an = async { runCatching { AnnouncementRepository(api).list(announceRepo) } }
                val list = repos.await().getOrElse { error = it.message ?: "无法读取组织仓库"; emptyList() }
                val runs = async { runCatching { runsAcross(api, list.filter { !it.archived }.map { it.fullName }, 30) } }
                counts = cnt.await().getOrNull()
                channel = ch.await().getOrNull()
                healthVerdict = hh.await().getOrNull()?.verdict
                nextVersion = pos.await().getOrNull()?.nextVersion
                latestAnnounce = an.await().getOrNull()?.firstOrNull()
                val all = runs.await().getOrDefault(emptyList())
                failures24h = all.count { it.failed && com.abyss.sovereign.data.isWithin(it.updatedAt, 24 * 60 * 60 * 1000L) }
                week = weekBuckets(all)
            }
            loading = false
        }
    }

    LaunchedEffect(state.token, state.org) { reload() }
    LaunchedEffect(state.identity?.avatarUrl) {
        val url = state.identity?.avatarUrl
        avatar = if (url.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching { java.net.URL(url).openStream().use { it.readBytes() } }.map { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull()
        }
    }

    val repos = state.repos.orEmpty()
    val active = repos.filter { !it.archived }.sortedByDescending { it.pushedAt }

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
            ScreenHeader(
                title = "Abyss Sovereign",
                subtitle = "掌管 $org" + (state.identity?.let { " · @${it.login}" + (if (it.scopes.isNotEmpty()) " · ${it.scopes.size} 项权限" else "") } ?: ""),
                trailing = {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        val bmp = avatar
                        if (bmp != null) Image(bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            )
        }

        if (!state.ready) {
            GlassEntrance {
                GlassBanner(
                    backdrop = backdrop, icon = Icons.Outlined.Warning, iconTint = MaterialTheme.colorScheme.error,
                    title = "尚未配置 GitHub 令牌", subtitle = "所有组织操作都经由令牌进行；令牌只存本机 Keystore",
                    actionLabel = "去设置", onAction = { state.screen = Screen.Settings }
                )
            }
        }

        // ── 组织脉搏 ──
        GlassEntrance(delayMillis = 40) {
            GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                CardHeader(
                    title = "组织脉搏",
                    subtitle = "失败运行为最近 24 小时；柱状图为近 7 天",
                    busy = loading,
                    actions = { GlassIconButton(onClick = { reload() }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp) }
                )
                error?.let { ErrorLine(it) { reload() } }
                SpacerH(10.dp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StatTile("活跃仓库", active.size.toString(), Modifier.weight(1f))
                    StatTile("开放 PR", counts?.first?.toString() ?: "…", Modifier.weight(1f))
                    StatTile("开放议题", counts?.second?.toString() ?: "…", Modifier.weight(1f))
                    StatTile("24h 失败", failures24h?.toString() ?: "…", Modifier.weight(1f), tint = if ((failures24h ?: 0) > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
                SpacerH(16.dp)
                week?.let { (ok, bad) -> WeekBars(ok, bad) }
            }
        }

        // ── 深渊工具 ──
        GlassEntrance(delayMillis = 80) {
            GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                CardHeader(
                    title = "深渊工具",
                    subtitle = releaseRepo,
                    actions = {
                        GlassIconButton(onClick = { state.opsRepo = releaseRepo; state.opsTab = OpsTab.Releases; state.screen = Screen.Ops }, backdrop = backdrop, icon = Icons.Outlined.NewReleases, contentDescription = "通道详情", size = 38.dp)
                    }
                )
                SpacerH(6.dp)
                val ch = channel
                if (ch == null) {
                    HintText(if (state.ready) "通道清单不可用" else "配置令牌后显示")
                } else {
                    DataRow("线上版本", "v${ch.versionName}（code ${ch.versionCode}）")
                    DataRow("下版预告", nextVersion?.let { "v$it" } ?: "…")
                    DataRow("通道健康", healthVerdict ?: "—")
                    HintText("发布于 ${relativeTime(ch.publishedAt)} · 完整包 ${formatBytes(ch.apkSize)}" + (ch.patchFromTag?.let { " · 差分 $it → ${ch.tag}" } ?: ""))
                }
                SpacerH(12.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(onClick = { state.screen = Screen.Publish }, backdrop = backdrop, modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                        Icon(Icons.Outlined.RocketLaunch, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                        SpacerW(6.dp)
                        Text("写更新日志", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                    GlassButton(onClick = { state.screen = Screen.Publish }, backdrop = backdrop, modifier = Modifier.weight(1f), height = 46.dp) {
                        Icon(Icons.Outlined.Campaign, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        SpacerW(6.dp)
                        Text("写作者公告", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
                    }
                }
                latestAnnounce?.let { a ->
                    SpacerH(10.dp)
                    ListRow(title = "最新公告：${a.title}", subtitle = "${a.date} · ${a.body.replace('\n', ' ').take(50)}${if (a.body.length > 50) "…" else ""}", onClick = { state.screen = Screen.Publish })
                }
            }
        }

        // ── 快捷操作（2×2）──
        if (state.ready) {
            GlassEntrance(delayMillis = 120) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("快捷操作")
                    HintText("都是手动触发的工作流；确认后只发送一次，并跳到该仓的运行列表")
                    QuickAction.entries.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { action ->
                                GlassButton(onClick = { confirm = action }, backdrop = backdrop, modifier = Modifier.weight(1f), height = 54.dp) {
                                    Icon(
                                        when (action) {
                                            QuickAction.SignRegistry -> Icons.Outlined.Schema
                                            QuickAction.OrgPage -> Icons.Outlined.AccountTree
                                            else -> Icons.Outlined.Insights
                                        },
                                        contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)
                                    )
                                    SpacerW(8.dp)
                                    Text(action.title, color = OnBackground(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, maxLines = 1)
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // ── 仓库 ──
        GlassEntrance(delayMillis = 160) {
            GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                CardHeader(title = "仓库", subtitle = "最近有推送的 6 个 · 点开进入仓库中心", actions = {
                    GlassIconButton(onClick = { showAllRepos = true }, backdrop = backdrop, icon = Icons.Outlined.Folder, contentDescription = "全部仓库", size = 38.dp)
                })
                SpacerH(4.dp)
                if (!state.ready) HintText("配置令牌后显示")
                else if (active.isEmpty()) HintText("加载中…")
                active.take(6).forEachIndexed { index, r ->
                    ListRow(
                        title = r.name,
                        subtitle = listOfNotNull(r.language, "推送 ${relativeTime(r.pushedAt)}", if (r.openIssues > 0) "议题 ${r.openIssues}" else null).joinToString(" · "),
                        icon = Icons.Outlined.Folder,
                        onClick = { hubRepo = r.fullName }
                    )
                    if (index < minOf(active.size, 6) - 1) Divider()
                }
                SpacerH(8.dp)
                GlassButton(onClick = { showAllRepos = true }, backdrop = backdrop, modifier = Modifier.fillMaxWidth(), height = 42.dp) {
                    Text("全部仓库（${repos.size}）", style = MaterialTheme.typography.labelLarge, color = OnBackground())
                }
            }
        }
        SpacerH(6.dp)
    }

    // ── 全部仓库选择 ──
    PickerSheet(
        visible = showAllRepos,
        title = "仓库",
        items = repos.sortedWith(compareByDescending<OrgRepo> { !it.archived }.thenByDescending { it.pushedAt }),
        itemTitle = { it.name },
        itemSubtitle = { listOfNotNull(it.description.take(50).takeIf { d -> d.isNotBlank() }, if (it.archived) "已归档" else null, "推送 ${relativeTime(it.pushedAt)}").joinToString(" · ") },
        onPick = { showAllRepos = false; hubRepo = it.fullName },
        onDismiss = { showAllRepos = false }
    )

    hubRepo?.let { full ->
        RepoHubSheet(state = state, repo = full, onDismiss = { hubRepo = null })
    }

    // ── 快捷操作确认 ──
    confirm?.let { action ->
        ConfirmDialog(
            title = "触发「${action.title}」？",
            text = "${action.repo} · ${action.workflow}\n${action.subtitle}",
            confirmLabel = "触发", busy = dispatching,
            onDismiss = { if (!dispatching) confirm = null },
            onConfirm = {
                dispatching = true
                scope.launch {
                    val result = runCatching { ActionsRepository(state.api()).dispatch(action.repo, action.workflow, "main", action.inputs) }
                    dispatching = false; confirm = null
                    result.fold(
                        onSuccess = {
                            state.showToast("已触发：${action.title}")
                            OpsCache.runs = null
                            state.opsRepo = action.repo; state.opsTab = OpsTab.Runs; state.screen = Screen.Ops
                        },
                        onFailure = { state.showToast("触发失败：${it.message}") }
                    )
                }
            }
        )
    }
}

/** 近 7 天（含今天）成功 / 失败运行数。 */
private fun weekBuckets(runs: List<WorkflowRun>): Pair<List<Int>, List<Int>> {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val ok = IntArray(7)
    val bad = IntArray(7)
    runs.forEach { r ->
        val t = runCatching { Instant.parse(r.createdAt).atZone(zone).toLocalDate() }.getOrNull() ?: return@forEach
        val idx = (today.toEpochDay() - t.toEpochDay()).toInt()
        if (idx in 0..6) {
            if (r.failed) bad[6 - idx]++ else if (r.conclusion == "success") ok[6 - idx]++
        }
    }
    return ok.toList() to bad.toList()
}

/** 近 7 天运行的堆叠柱状图：成功（主色）+ 失败（错误色），下方星期标签。 */
@Composable
private fun WeekBars(ok: List<Int>, bad: List<Int>) {
    val max = (ok.indices.maxOfOrNull { ok[it] + bad[it] } ?: 0).coerceAtLeast(1)
    val primary = MaterialTheme.colorScheme.primary
    val error = MaterialTheme.colorScheme.error
    val labels = listOf("一", "二", "三", "四", "五", "六", "日")
    val today = LocalDate.now().dayOfWeek.value
    Column {
        Canvas(Modifier.fillMaxWidth().height(72.dp)) {
            val w = size.width / 7f
            val barW = w * 0.52f
            val chartH = size.height
            for (i in 0 until 7) {
                val x = i * w + (w - barW) / 2f
                val okH = chartH * ok.getOrElse(i) { 0 } / max
                val badH = chartH * bad.getOrElse(i) { 0 } / max
                drawRoundRect(primary.copy(alpha = 0.85f), androidx.compose.ui.geometry.Offset(x, chartH - okH), androidx.compose.ui.geometry.Size(barW, okH), androidx.compose.ui.geometry.CornerRadius(barW / 3))
                if (badH > 0f) drawRoundRect(error.copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(x, chartH - okH - badH), androidx.compose.ui.geometry.Size(barW, badH), androidx.compose.ui.geometry.CornerRadius(barW / 3))
                if (ok.getOrElse(i) { 0 } + bad.getOrElse(i) { 0 } == 0) drawRoundRect(primary.copy(alpha = 0.12f), androidx.compose.ui.geometry.Offset(x, chartH - 3f), androidx.compose.ui.geometry.Size(barW, 3f), androidx.compose.ui.geometry.CornerRadius(1.5f))
            }
        }
        SpacerH(4.dp)
        Row(Modifier.fillMaxWidth()) {
            for (i in 0 until 7) {
                val label = labels[(today - 7 + i - 1).mod(7)]
                Text(if (i == 6) "今天" else label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = if (i == 6) MaterialTheme.colorScheme.primary else Outline(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

