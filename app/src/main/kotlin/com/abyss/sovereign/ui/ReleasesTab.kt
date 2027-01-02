package com.abyss.sovereign.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.data.ActionsRepository
import com.abyss.sovereign.data.ChannelRepository
import com.abyss.sovereign.data.OrgRepository
import com.abyss.sovereign.data.Release
import com.abyss.sovereign.data.ReleaseRepository
import com.abyss.sovereign.data.SelfUpdate
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.File

/**
 * 发布页签：深渊工具发布通道（版本 / 健康 / 差分腿）、补发差分、手动交付、安装最新版，
 * 手动发布入口，以及全组织最近 Release（可编辑说明）。
 */
@Composable
fun ReleasesTab(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val releaseRepo = SovereignPrefs.DEFAULT_RELEASE_REPO
    val toolsRepo = SovereignPrefs.DEFAULT_TOOLS_REPO
    var version by remember { mutableStateOf<String?>(null) }
    var versionCode by remember { mutableStateOf(0) }
    var downloadUrl by remember { mutableStateOf("") }
    var downloadSize by remember { mutableStateOf(0L) }
    var downloadSha by remember { mutableStateOf("") }
    var apkSizeLabel by remember { mutableStateOf("") }
    var health by remember { mutableStateOf<ChannelRepository.Health?>(null) }
    var patches by remember { mutableStateOf<ChannelRepository.PatchIndex?>(null) }
    var releases by remember { mutableStateOf<Load<List<Release>>>(Load.Idle) }
    var detail by remember { mutableStateOf<Release?>(null) }
    var dispatchFor by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) } // repair / deliver
    var deliveryMode by remember { mutableIntStateOf(0) }
    var installing by remember { mutableStateOf<Float?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun reload(force: Boolean) {
        scope.launch {
            val api = state.api()
            val channel = ChannelRepository(api, ActionsRepository(api))
            coroutineScope {
                val v = async { runCatching { OrgRepository(api, state.org).channelVersion(releaseRepo) }.getOrNull() }
                val h = async { runCatching { channel.health(releaseRepo) }.getOrNull() }
                val p = async { runCatching { channel.patchIndex(releaseRepo) }.getOrNull() }
                val rl = async {
                    if (!force) OpsCache.fresh(OpsCache.releases)?.let { return@async it }
                    val repos = runCatching { state.ensureRepos() }.getOrElse { emptyList() }.filter { !it.archived }.map { it.fullName }
                    ReleaseRepository(api).recentAcross(repos, 3).also { OpsCache.releases = System.currentTimeMillis() to it }
                }
                v.await()?.let { version = it.versionName; versionCode = it.versionCode; downloadUrl = it.downloadUrl; downloadSize = it.apkSize; downloadSha = it.downloadSha256; apkSizeLabel = formatBytes(it.apkSize) }
                health = h.await(); patches = p.await(); releases = Load.Ready(rl.await())
            }
        }
    }

    LaunchedEffect(state.token, state.org) { reload(false) }

    // ── 通道与补丁 ──
    GlassEntrance(delayMillis = 90) {
        GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
            CardHeader(
                title = "通道与补丁", subtitle = releaseRepo,
                actions = { GlassIconButton(onClick = { reload(true) }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp) }
            )
            SpacerH(6.dp)
            DataRow("最新版本", version?.let { "v$it（code $versionCode）" } ?: "读取中…")
            DataRow("通道健康", health?.let { "${it.verdict} · 交付 ${it.delivery}" } ?: "—")
            DataRow("差分腿", patches?.let { "${it.aggregates.size} 条聚合腿 · ${it.directCount} 条直达 v${version.orEmpty()}" } ?: "—")
            health?.skipReason?.let { HintText("跳过原因：$it") }
            SpacerH(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(onClick = { confirm = "repair" }, backdrop = backdrop, modifier = Modifier.weight(1f), height = 46.dp) {
                    Icon(Icons.Outlined.Sync, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    SpacerW(6.dp); Text("补发差分", color = OnBackground(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                }
                GlassButton(
                    onClick = { installing = 0f }, backdrop = backdrop, enabled = downloadUrl.isNotBlank() && installing == null, modifier = Modifier.weight(1f), height = 46.dp,
                    tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                ) {
                    if (installing != null) Text("下载中 ${(installing ?: 0f).times(100).toInt()}%", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    else {
                        Icon(Icons.Outlined.NewReleases, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                        SpacerW(6.dp); Text("安装最新版 $apkSizeLabel", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
            installing?.let { p ->
                SpacerH(8.dp)
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary)
            }
            SpacerH(10.dp)
            SectionTitle("手动交付（Auto Release）")
            HintText("对主干当前内容重新交付一次：auto = 按产物诚实降级；patch = 缺差分即红灯拒发；full = 显式整包")
            SpacerH(8.dp)
            GlassSegmentBar(backdrop = backdrop, options = listOf("auto", "patch", "full"), selected = deliveryMode, onSelect = { deliveryMode = it })
            SpacerH(8.dp)
            GlassButton(onClick = { confirm = "deliver" }, backdrop = backdrop, modifier = Modifier.fillMaxWidth(), height = 44.dp) {
                Text("以 ${listOf("auto", "patch", "full")[deliveryMode]} 模式触发 Auto Release", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
            }
            MessageLine(message, isError = message?.startsWith("失败") == true)
        }
    }

    // ── 手动发布入口 ──
    GlassEntrance(delayMillis = 130) {
        GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
            CardHeader(title = "手动发布", subtitle = "深渊工具的发布随主干合并自动进行；这里是兜底入口")
            SpacerH(8.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(onClick = { dispatchFor = toolsRepo }, backdrop = backdrop, modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                    Icon(Icons.Outlined.RocketLaunch, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                    SpacerW(6.dp); Text("深渊工具 Release", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                val pluginRepos = state.repos.orEmpty().filter { !it.archived && it.name.startsWith("abyss-plugin-") }
                if (pluginRepos.isNotEmpty()) {
                    GlassButton(onClick = { dispatchFor = state.opsRepo?.takeIf { it.startsWith("abyss-plugin-") } ?: pluginRepos.first().fullName }, backdrop = backdrop, modifier = Modifier.weight(1f), height = 46.dp) {
                        Icon(Icons.Outlined.RocketLaunch, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        SpacerW(6.dp); Text("插件补丁发布", color = OnBackground(), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }

    // ── 最近 Release ──
    GlassEntrance(delayMillis = 170) {
        GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
            CardHeader(title = "最近 Release", subtitle = "逐仓最新 3 个 · 点开可编辑说明" + (state.opsRepo?.let { " · $it" } ?: ""))
            SpacerH(4.dp)
            val all = (releases as? Load.Ready<*>)?.data as? List<Release> ?: emptyList()
            val scoped = all.filter { state.opsRepo == null || it.repo == state.opsRepo }
            when (val l = releases) {
                is Load.Failed -> ErrorLine(l.message) { reload(true) }
                is Load.Ready -> if (scoped.isEmpty()) EmptyHint("没有 Release") else scoped.take(20).forEachIndexed { index, r ->
                    ListRow(
                        title = "${r.repo.substringAfter('/')} · ${r.tagName}" + (if (r.prerelease) " · 预发布" else ""),
                        subtitle = "${r.name.take(50)} · ${relativeTime(r.publishedAt)} · ${r.assets.size} 个资产",
                        icon = Icons.Outlined.NewReleases,
                        onClick = { detail = r }
                    )
                    if (index < minOf(scoped.size, 20) - 1) Divider()
                }
                else -> LoadLine()
            }
        }
    }

    detail?.let { r ->
        ReleaseDetailSheet(state = state, release = r, onDismiss = { detail = null }, onChanged = { reload(true) })
    }
    dispatchFor?.let { preset ->
        DispatchSheet(state = state, onDismiss = { dispatchFor = null }, presetRepo = preset)
    }

    when (confirm) {
        "repair" -> ConfirmDialog(
            title = "补发差分？",
            text = "对通道现值最新版 v${version.orEmpty()} 重建差分腿（Delta Repair）：不重发 APK、不动更新日志，只补差分资产并重签清单。",
            confirmLabel = "补发", busy = false,
            onDismiss = { confirm = null },
            onConfirm = {
                confirm = null
                scope.launch {
                    runCatching { ChannelRepository(state.api(), ActionsRepository(state.api())).deltaRepair(toolsRepo, version.orEmpty()) }
                        .fold({ message = "已触发补发差分（Delta Repair）"; state.opsRepo = toolsRepo }, { message = "失败：${it.message}" })
                }
            }
        )
        "deliver" -> ConfirmDialog(
            title = "以 ${listOf("auto", "patch", "full")[deliveryMode]} 模式手动交付？",
            text = "触发 $toolsRepo 的 Auto Release（workflow_dispatch）：会重新构建并发布一次当前主干。",
            confirmLabel = "触发", busy = false,
            onDismiss = { confirm = null },
            onConfirm = {
                confirm = null
                scope.launch {
                    runCatching { ChannelRepository(state.api(), ActionsRepository(state.api())).autoRelease(toolsRepo, listOf("auto", "patch", "full")[deliveryMode]) }
                        .fold({ message = "已触发 Auto Release"; OpsCache.runs = null; state.opsRepo = toolsRepo }, { message = "失败：${it.message}" })
                }
            }
        )
    }

    // 安装最新版：下载 → SHA-256 对账 → 拉起系统安装器
    LaunchedEffect(installing) {
        if (installing == 0f) {
            val out = File(SelfUpdate.workDir(context), "abyss-tools-latest.apk")
            SelfUpdate.downloadToFile(downloadUrl, out, downloadSize, downloadSha) { b, t -> installing = (b.toFloat() / t.coerceAtLeast(1)).coerceIn(0f, 1f) }
                .fold(
                    { ready -> installing = null; if (!SelfUpdate.installApk(context, ready)) Toast.makeText(context, "请授予「未知来源应用」安装权限后重试", Toast.LENGTH_LONG).show() },
                    { e -> installing = null; message = "下载失败：${e.message}" }
                )
        }
    }
}

/** Release 详情（玻璃浮层）：说明可编辑，资产可下载。 */
@Composable
private fun ReleaseDetailSheet(state: AppState, release: Release, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val backdrop = LocalBackdrop.current
    val scope = rememberCoroutineScope()
    var body by remember { mutableStateOf(release.body) }
    var editing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    GlassSheet(
        visible = true, onDismiss = onDismiss, title = release.name.ifBlank { release.tagName },
        subtitle = "${release.repo} · ${relativeTime(release.publishedAt)}",
        actions = {
            GlassButton(onClick = { openUrl(context, release.htmlUrl) }, backdrop = backdrop, height = 46.dp) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                SpacerW(6.dp); Text("GitHub", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
            }
            if (editing) {
                GlassButton(
                    onClick = {
                        busy = true
                        scope.launch {
                            runCatching { state.api().editRelease(release.repo, release.id, name = null, body = body) }
                                .fold({ message = "说明已更新"; editing = false; onChanged() }, { message = "失败：${it.message}" })
                            busy = false
                        }
                    },
                    backdrop = backdrop, enabled = !busy, modifier = Modifier.weight(1f), height = 46.dp,
                    tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                ) { Text("保存说明", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
            } else {
                GlassButton(onClick = { editing = true }, backdrop = backdrop, height = 46.dp) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    SpacerW(6.dp); Text("编辑说明", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    ) {
        if (editing) {
            BareTextField(value = body, onValueChange = { body = it }, label = "Release 说明（Markdown）", minLines = 10)
        } else if (release.body.isNotBlank()) {
            Text(release.body.take(3000), style = MaterialTheme.typography.bodyMedium, color = OnBackground())
        }
        MessageLine(message, isError = message?.startsWith("失败") == true)
        if (!editing) {
            SectionTitle("资产（${release.assets.size}）")
            release.assets.forEach { a ->
                ListRow(title = a.name, subtitle = formatBytes(a.size), icon = Icons.Outlined.OpenInNew, onClick = { openUrl(context, a.downloadUrl) })
            }
        }
    }
}
