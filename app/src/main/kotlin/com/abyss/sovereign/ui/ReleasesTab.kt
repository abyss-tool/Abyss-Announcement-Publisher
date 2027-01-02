package com.abyss.sovereign.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.data.ChannelHealth
import com.abyss.sovereign.data.ChannelVersion
import com.abyss.sovereign.data.OrgRepository
import com.abyss.sovereign.data.Release
import com.abyss.sovereign.data.ReleaseRepository
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.data.strings
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassDivider
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 发布页签：深渊工具发布通道（version.json / channel-health.json / patches.json 只读摘要）
 * + 全组织最近 Release + 手动发布入口（Auto Release 随主干合并自动进行，这里是兜底）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReleasesTab(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val releaseRepo = SovereignPrefs.DEFAULT_RELEASE_REPO
    val toolsRepo = SovereignPrefs.DEFAULT_TOOLS_REPO
    var channel by remember { mutableStateOf<ChannelVersion?>(null) }
    var health by remember { mutableStateOf<ChannelHealth?>(null) }
    var patchLegs by remember { mutableStateOf<Int?>(null) }
    var notes by remember { mutableStateOf<List<String>>(emptyList()) }
    var releases by remember { mutableStateOf<Load<List<Release>>>(Load.Idle) }
    var detail by remember { mutableStateOf<Release?>(null) }
    var dispatchFor by remember { mutableStateOf<String?>(null) }

    fun reload(force: Boolean) {
        scope.launch {
            val api = state.api()
            coroutineScope {
                val ch = async { runCatching { OrgRepository(api, state.org).channelVersion(releaseRepo) }.getOrNull() }
                val hh = async { runCatching { OrgRepository(api, state.org).channelHealth(releaseRepo) }.getOrNull() }
                val pj = async { runCatching { api.readFile(releaseRepo, "main", "patches.json")?.let { JSONObject(it).optJSONArray("aggregates")?.length() } }.getOrNull() }
                val cl = async { runCatching { api.readFile(releaseRepo, "main", "changelog.json")?.let { raw -> JSONObject(raw).optJSONObject("latest")?.optJSONArray("notes")?.strings() } }.getOrNull() }
                val rl = async {
                    if (!force) OpsCache.fresh(OpsCache.releases)?.let { return@async it }
                    val repos = runCatching { state.ensureRepos() }.getOrElse { emptyList() }.filter { !it.archived }.map { it.fullName }
                    ReleaseRepository(api).recentAcross(repos, 3).also { OpsCache.releases = System.currentTimeMillis() to it }
                }
                channel = ch.await(); health = hh.await(); patchLegs = pj.await(); notes = cl.await().orEmpty()
                releases = Load.Ready(rl.await())
            }
        }
    }

    LaunchedEffect(state.token, state.org) { reload(false) }

    // ── 通道摘要 ──
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(
            title = "深渊工具发布通道",
            subtitle = releaseRepo,
            actions = { GlassIconButton(onClick = { reload(true) }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp) }
        )
        SpacerH(8.dp)
        val ch = channel
        if (ch == null) {
            HintText("通道清单不可用（仓库不可达或令牌无权）")
        } else {
            val ok = health?.verdict == "HEALTHY"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.NewReleases, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                SpacerW(8.dp)
                Text("v${ch.versionName}（code ${ch.versionCode}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, color = MaterialTheme.colorScheme.onBackground)
                SpacerW(8.dp)
                Icon(if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.Warning, contentDescription = null, tint = if (ok) androidx.compose.ui.graphics.Color(0xFF2FA779) else MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                SpacerW(4.dp)
                Text(health?.verdict ?: "—", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
            }
            SpacerH(6.dp)
            HintText(
                listOfNotNull(
                    "通道 ${ch.channel.ifBlank { "—" }}",
                    "发布于 ${relativeTime(ch.publishedAt)}",
                    "完整包 ${formatBytes(ch.apkSize)}",
                    ch.patchFromTag?.let { "差分 $it → ${ch.tag}（${formatBytes(ch.patchSize)}）" },
                    health?.let { "交付 ${it.delivery}" },
                    patchLegs?.let { "补丁可达 $it 条边" },
                    health?.skipReason?.let { "跳过原因：$it" }
                ).joinToString(" · ")
            )
            if (notes.isNotEmpty()) {
                SpacerH(8.dp)
                SectionTitle("更新要点")
                notes.take(6).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            SpacerH(10.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(onClick = { openUrl(context, "https://github.com/$releaseRepo/releases/tag/${ch.tag}") }, backdrop = backdrop, height = 42.dp, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    SpacerW(6.dp)
                    Text("发布页", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                }
                GlassButton(onClick = { openUrl(context, "https://github.com/$releaseRepo/blob/main/changelog.json") }, backdrop = backdrop, height = 42.dp, modifier = Modifier.weight(1f)) {
                    Text("changelog.json", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }

    // ── 手动发布入口 ──
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        SectionTitle("手动触发发布")
        SpacerH(4.dp)
        HintText("深渊工具的发布随主干合并自动进行（Auto Release）；下面的入口是兜底：Release 可填更新要点 / 通道 / 交付方式，插件仓可用 Patch Release 指定目标版本。")
        SpacerH(10.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(onClick = { dispatchFor = toolsRepo }, backdrop = backdrop, height = 42.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                Icon(Icons.Outlined.RocketLaunch, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                SpacerW(6.dp)
                Text("深渊工具 Release…", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
            }
            val pluginRepos = state.repos.orEmpty().filter { !it.archived && it.name.startsWith("abyss-plugin-") }
            if (pluginRepos.isNotEmpty()) {
                GlassButton(onClick = { dispatchFor = (state.opsRepo ?: pluginRepos.first().fullName) }, backdrop = backdrop, height = 42.dp) {
                    Icon(Icons.Outlined.RocketLaunch, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    SpacerW(6.dp)
                    Text("插件补丁发布…", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }

    // ── 最近 Release ──
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(title = "最近 Release", subtitle = "逐仓最新 3 个" + (state.opsRepo?.let { " · $it" } ?: ""))
        SpacerH(6.dp)
        val all = (releases as? Load.Ready<*>)?.data as? List<Release> ?: emptyList()
        val scoped = all.filter { state.opsRepo == null || it.repo == state.opsRepo }
        when (val l = releases) {
            is Load.Failed -> HintText(l.message)
            is Load.Ready -> if (scoped.isEmpty()) HintText("没有 Release") else scoped.take(20).forEachIndexed { index, r ->
                ListRow(
                    icon = Icons.Outlined.NewReleases,
                    title = "${r.tagName}" + (if (r.prerelease) " · 预发布" else "") + (if (r.draft) " · 草稿" else ""),
                    subtitle = "${r.repo} · ${r.name.take(60)}",
                    mono = "${relativeTime(r.publishedAt)} · ${r.assets.size} 个资产",
                    onClick = { detail = r }
                )
                if (index < minOf(scoped.size, 20) - 1) GlassDivider()
            }
            else -> HintText("加载中…")
        }
    }

    detail?.let { r ->
        ReleaseDetailSheet(release = r, onDismiss = { detail = null })
    }

    dispatchFor?.let { preset ->
        DispatchSheet(state = state, onDismiss = { dispatchFor = null }, presetRepo = preset)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReleaseDetailSheet(release: Release, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(release.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            HintText("${release.repo} · ${release.tagName} · ${relativeTime(release.publishedAt)}")
            if (release.body.isNotBlank()) {
                SheetTitle("说明")
                Text(release.body.take(3000), style = MaterialTheme.typography.bodySmall)
            }
            SheetTitle("资产（${release.assets.size}）")
            release.assets.forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(a.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        HintText(formatBytes(a.size))
                    }
                    OutlinedButton(onClick = { openUrl(context, a.downloadUrl) }) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("下载")
                    }
                }
            }
            OutlinedButton(onClick = { openUrl(context, release.htmlUrl) }) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                SpacerW(6.dp)
                Text("在 GitHub 打开")
            }
        }
    }
}
