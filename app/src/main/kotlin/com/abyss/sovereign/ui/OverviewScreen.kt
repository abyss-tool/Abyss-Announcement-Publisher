package com.abyss.sovereign.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.outlined.OpenInNew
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
import androidx.compose.ui.graphics.ImageBitmap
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
import com.abyss.sovereign.data.ChannelHealth
import com.abyss.sovereign.data.ChannelVersion
import com.abyss.sovereign.data.OrgRepo
import com.abyss.sovereign.data.OrgRepository
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.ui.glass.GlassBanner
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassDivider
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

/** 快捷操作（总览页）：全部是 workflow_dispatch，必须经确认对话框。 */
private enum class QuickAction(val repo: String, val workflow: String, val title: String, val subtitle: String, val inputs: Map<String, String>) {
    SignRegistry(SovereignPrefs.DEFAULT_TOOLS_REPO, "anur-registry-sign.yml", "重签模块注册表", "Abyss-Tools · Sign Anur Registry（签名产物需回到「模块」页回写）", mapOf("registry_ref" to "main")),
    OrgPage("abyss-tool/abyss-tool.github.io", "pages.yml", "重建组织主页", "abyss-tool.github.io · Pages", emptyMap()),
    SyncPlugins("abyss-tool/Abyss-Plugins", "sync-index.yml", "同步插件索引", "Abyss-Plugins · Sync Index", emptyMap()),
    ReadmeMetrics(SovereignPrefs.DEFAULT_TOOLS_REPO, "readme-metrics.yml", "刷新仓库指标", "Abyss-Tools · README 仓库指标", emptyMap())
}

@Composable
fun OverviewScreen(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val org = state.org
    val releaseRepo = SovereignPrefs.DEFAULT_RELEASE_REPO
    val announceRepo = SovereignPrefs.announcementsRepo(context)

    var reposLoad by remember { mutableStateOf<Load<List<OrgRepo>>>(Load.Idle) }
    var counts by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var channel by remember { mutableStateOf<ChannelVersion?>(null) }
    var health by remember { mutableStateOf<ChannelHealth?>(null) }
    var failures by remember { mutableStateOf<Int?>(null) }
    var latestAnnounce by remember { mutableStateOf<Announcement?>(null) }
    var hideArchived by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf<QuickAction?>(null) }
    var dispatching by remember { mutableStateOf(false) }
    var avatar by remember { mutableStateOf<ImageBitmap?>(null) }

    fun reload() {
        if (!state.ready) {
            reposLoad = Load.Ready(emptyList())
            return
        }
        scope.launch {
            reposLoad = Load.Loading
            val api = state.api()
            val orgRepo = OrgRepository(api, org)
            coroutineScope {
                val repos = async { runCatching { state.ensureRepos(refresh = true) } }
                val cnt = async { runCatching { orgRepo.openCounts() } }
                val ch = async { runCatching { orgRepo.channelVersion(releaseRepo) } }
                val hh = async { runCatching { orgRepo.channelHealth(releaseRepo) } }
                val an = async { runCatching { AnnouncementRepository(api).list(announceRepo) } }
                val list = repos.await().getOrElse { reposLoad = Load.Failed(it.message ?: "无法读取组织仓库"); return@coroutineScope }
                val fl = async { runCatching { orgRepo.recentFailures(list) } }
                counts = cnt.await().getOrNull()
                channel = ch.await().getOrNull()
                health = hh.await().getOrNull()
                latestAnnounce = an.await().getOrNull()?.firstOrNull()
                failures = fl.await().getOrNull()
                reposLoad = Load.Ready(list)
            }
        }
    }

    LaunchedEffect(state.token, state.org) { reload() }
    LaunchedEffect(state.identity?.avatarUrl) {
        val url = state.identity?.avatarUrl
        avatar = if (url.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching { java.net.URL(url).openStream().use { it.readBytes() } }
                .map { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
                .getOrNull()
        }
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
            ScreenHeader(
                "Abyss Sovereign",
                "掌管 $org" + (state.identity?.let { " · @${it.login}" } ?: "")
            )
        }

        if (!state.ready) {
            GlassEntrance {
                GlassBanner(
                    backdrop = backdrop,
                    icon = Icons.Outlined.Warning,
                    iconTint = MaterialTheme.colorScheme.error,
                    title = "尚未配置 GitHub 令牌",
                    subtitle = "所有组织操作都经由令牌进行；令牌只存本机 Keystore",
                    actionLabel = "去设置",
                    onAction = { state.screen = Screen.Settings }
                )
            }
        }

        // ── 身份卡 ──
        state.identity?.let { id ->
            GlassEntrance(delayMillis = 40) {
                GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(48.dp).clip(CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = avatar
                            if (bmp != null) {
                                Image(bmp, contentDescription = id.login, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        SpacerW(12.dp)
                        Column(Modifier.weight(1f)) {
                            Text(
                                "@${id.login}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            HintText(
                                if (id.scopes.isEmpty()) "fine-grained 令牌 · 权限由令牌配置决定"
                                else "${id.scopes.size} 项 scope：" + id.scopes.take(5).joinToString(" · ") + if (id.scopes.size > 5) " …" else ""
                            )
                        }
                    }
                    SpacerH(8.dp)
                    HintText("API 配额剩余 ${id.rateRemaining} / ${id.rateLimit}（每小时）")
                }
            }
        }

        // ── 组织脉搏 ──
        val repos = (reposLoad as? Load.Ready<*>)?.data as? List<OrgRepo> ?: emptyList()
        val visibleRepos = if (hideArchived) repos.filter { !it.archived } else repos
        GlassEntrance(delayMillis = 80) {
            GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                CardHeader(
                    title = "组织脉搏",
                    subtitle = "开放数来自 Search API；失败运行为最近 24 小时、逐仓最近 10 条",
                    busy = reposLoad is Load.Loading,
                    actions = {
                        GlassIconButton(onClick = { reload() }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp)
                    }
                )
                SpacerH(10.dp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StatTile("仓库", repos.size.toString())
                    StatTile("开放 PR", counts?.first?.toString() ?: "…")
                    StatTile("开放 Issue", counts?.second?.toString() ?: "…")
                    StatTile("24h 失败", failures?.toString() ?: "…")
                }
            }
        }

        // ── 发布通道 ──
        GlassEntrance(delayMillis = 120) {
            GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                CardHeader(
                    title = "深渊工具发布通道",
                    subtitle = releaseRepo,
                    actions = {
                        GlassIconButton(
                            onClick = { state.opsRepo = releaseRepo; state.opsTab = OpsTab.Releases; state.screen = Screen.Ops },
                            backdrop = backdrop, icon = Icons.Outlined.NewReleases, contentDescription = "通道详情", size = 38.dp
                        )
                    }
                )
                SpacerH(8.dp)
                val ch = channel
                if (ch == null) {
                    HintText(if (state.ready) "通道清单不可用（仓库不可达或令牌无权）" else "配置令牌后显示")
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.NewReleases, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        SpacerW(8.dp)
                        Text(
                            "v${ch.versionName}（code ${ch.versionCode}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        SpacerW(8.dp)
                        health?.let { h ->
                            val ok = h.verdict == "HEALTHY"
                            Icon(
                                if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.Warning,
                                contentDescription = null,
                                tint = if (ok) androidx.compose.ui.graphics.Color(0xFF2FA779) else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            SpacerW(4.dp)
                            Text(h.verdict, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    SpacerH(6.dp)
                    HintText(
                        buildString {
                            append("发布于 ${relativeTime(ch.publishedAt)} · 完整包 ${formatBytes(ch.apkSize)}")
                            ch.patchFromTag?.let { append(" · 差分 $it → ${ch.tag}（${formatBytes(ch.patchSize)}）") } ?: append(" · 无差分")
                        }
                    )
                }
            }
        }

        // ── 最新作者公告 ──
        GlassEntrance(delayMillis = 160) {
            GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                CardHeader(
                    title = "最新作者公告",
                    subtitle = announceRepo,
                    actions = {
                        GlassIconButton(
                            onClick = { state.screen = Screen.Announce },
                            backdrop = backdrop, icon = Icons.Outlined.Campaign, contentDescription = "写公告", size = 38.dp
                        )
                    }
                )
                SpacerH(8.dp)
                val a = latestAnnounce
                if (a == null) {
                    HintText(if (state.ready) "内容仓尚无公告" else "配置令牌后显示")
                } else {
                    Text(a.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
                    SpacerH(2.dp)
                    HintText("${a.date} · ${a.body.replace('\n', ' ').take(80)}${if (a.body.length > 80) "…" else ""}")
                }
            }
        }

        // ── 快捷操作 ──
        if (state.ready) {
            GlassEntrance(delayMillis = 200) {
                GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                    SectionTitle("快捷操作")
                    SpacerH(2.dp)
                    HintText("都是 workflow_dispatch；触发后会跳到该仓的运行列表")
                    SpacerH(6.dp)
                    QuickAction.entries.forEachIndexed { index, action ->
                        ListRow(
                            icon = when (action) {
                                QuickAction.SignRegistry -> Icons.Outlined.Schema
                                QuickAction.OrgPage -> Icons.Outlined.AccountTree
                                QuickAction.SyncPlugins -> Icons.Outlined.Insights
                                QuickAction.ReadmeMetrics -> Icons.Outlined.Insights
                            },
                            title = action.title,
                            subtitle = action.subtitle,
                            onClick = { confirm = action }
                        )
                        if (index < QuickAction.entries.size - 1) GlassDivider()
                    }
                }
            }
        }

        // ── 仓库清单 ──
        GlassEntrance(delayMillis = 240) {
            GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                CardHeader(
                    title = "仓库（${visibleRepos.size}）",
                    subtitle = "点进去看该仓的运行 / PR / Issue / Release",
                    busy = reposLoad is Load.Loading,
                    actions = {
                        GlassChip(
                            backdrop = backdrop,
                            selected = hideArchived,
                            label = "隐藏已归档",
                            onClick = { hideArchived = !hideArchived }
                        )
                    }
                )
                SpacerH(6.dp)
                when (val l = reposLoad) {
                    is Load.Failed -> HintText(l.message)
                    is Load.Ready -> visibleRepos.forEachIndexed { index, r ->
                        ListRow(
                            icon = Icons.Outlined.Folder,
                            iconTint = if (r.archived) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                            title = r.name + if (r.isPrivate) " · 私有" else "",
                            subtitle = listOfNotNull(r.description.take(60).takeIf { it.isNotBlank() }, r.language).joinToString(" · "),
                            mono = "最近推送 ${relativeTime(r.pushedAt)}" + if (r.openIssues > 0) " · 议题 ${r.openIssues}" else "",
                            dim = r.archived,
                            onClick = {
                                state.opsRepo = r.fullName
                                state.opsTab = OpsTab.Runs
                                state.screen = Screen.Ops
                            }
                        )
                        if (index < visibleRepos.size - 1) GlassDivider()
                    }
                    else -> HintText("加载中…")
                }
            }
        }

        SpacerH(6.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(onClick = { openUrl(context, "https://github.com/$org") }, backdrop = backdrop, height = 42.dp) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                SpacerW(6.dp)
                Text("GitHub 组织页", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }

    // ── 快捷操作确认 ──
    confirm?.let { action ->
        ConfirmDialog(
            title = "触发「${action.title}」？",
            text = "${action.repo} · ${action.workflow}\n${action.subtitle}",
            confirmLabel = "触发",
            busy = dispatching,
            onDismiss = { if (!dispatching) confirm = null },
            onConfirm = {
                dispatching = true
                scope.launch {
                    val result = runCatching { ActionsRepository(state.api()).dispatch(action.repo, action.workflow, "main", action.inputs) }
                    dispatching = false
                    confirm = null
                    result.fold(
                        onSuccess = {
                            state.showToast("已触发：${action.title}")
                            state.opsRepo = action.repo
                            state.opsTab = OpsTab.Runs
                            state.screen = Screen.Ops
                        },
                        onFailure = { state.showToast("触发失败：${it.message}") }
                    )
                }
            }
        )
    }
}

@Composable
private fun StatTile(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
    }
}
