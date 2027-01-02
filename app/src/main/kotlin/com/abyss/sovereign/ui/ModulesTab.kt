package com.abyss.sovereign.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Sync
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.data.ActionsRepository
import com.abyss.sovereign.data.GitHubClient
import com.abyss.sovereign.data.IssueItem
import com.abyss.sovereign.data.ModulesRepository
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassDivider
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 注册表重签流程的状态 —— 自带作用域，切走页签也不会中断（签名运行可能要跑几分钟）。
 */
object RegistrySignFlow {
    var running by mutableStateOf(false)
    var progress by mutableStateOf("")
    var result by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun start(api: GitHubClient, registryRef: String) {
        if (running) return
        running = true; progress = "准备…"; result = null; error = null
        scope.launch {
            runCatching { ModulesRepository(api, ActionsRepository(api)).resignRegistry(registryRef) { progress = it } }
                .fold(
                    { url -> result = url ?: "签名与 main 上的一致，无需回写"; progress = "完成" },
                    { e -> error = e.message ?: "未知错误"; progress = "失败" }
                )
            running = false
        }
    }
}

/**
 * 模块页签：anurjs 官方注册表（Abyss-Modules）—— 索引总览、一键重签并回写、投稿 PR / Issue。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModulesTab(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val modulesRepo = SovereignPrefs.DEFAULT_MODULES_REPO
    var registry by remember { mutableStateOf<Load<ModulesRepository.RegistrySummary>>(Load.Idle) }
    var submissions by remember { mutableStateOf<Load<List<IssueItem>>>(Load.Idle) }
    var registryRef by remember { mutableStateOf("main") }
    var limit by remember { mutableIntStateOf(30) }
    var confirm by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            registry = Load.Loading
            submissions = Load.Loading
            val api = state.api()
            registry = runCatching { ModulesRepository(api, ActionsRepository(api)).registry(modulesRepo, registryRef) }
                .fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "读取注册表失败") })
            submissions = runCatching { ModulesRepository(api, ActionsRepository(api)).submissions(modulesRepo) }
                .fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "读取失败") })
        }
    }

    LaunchedEffect(state.token) { reload() }

    // ── 注册表 ──
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(
            title = "模块注册表",
            subtitle = "$modulesRepo · registry.json",
            busy = registry is Load.Loading,
            actions = { GlassIconButton(onClick = { reload() }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp) }
        )
        SpacerH(8.dp)
        when (val l = registry) {
            is Load.Failed -> HintText(l.message)
            is Load.Loading -> HintText("读取中…")
            is Load.Ready -> {
                val r = l.data
                HintText("registryVersion ${r.registryVersion} · 生成于 ${r.generatedAt.take(10)} · ${r.modules.size} 个模块 · 官方 ${r.officialCount} · 内置 ${r.builtinCount}")
                SpacerH(6.dp)
                r.modules.take(limit).forEachIndexed { index, m ->
                    ListRow(
                        icon = Icons.Outlined.Extension,
                        iconTint = if (m.official) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        title = "${m.name} · ${m.id}",
                        subtitle = "v${m.version} · ${m.kind} · ${m.category} · 风险 ${m.risk}" + (if (m.builtin) " · 内置" else "") + (if (m.official) " · 官方" else "") + (if (m.author.isNotBlank()) " · ${m.author}" else ""),
                        mono = m.capabilities.take(4).joinToString(" · "),
                        onClick = { openUrl(context, "https://github.com/abyss-tool/Abyss-Modules/blob/main/entries/${m.id}.json") }
                    )
                    if (index < minOf(r.modules.size, limit) - 1) GlassDivider()
                }
                if (r.modules.size > limit) {
                    SpacerH(8.dp)
                    GlassButton(onClick = { limit += 30 }, backdrop = backdrop, height = 38.dp, modifier = Modifier.fillMaxWidth()) {
                        Text("显示更多（还有 ${r.modules.size - limit} 个）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            else -> HintText("加载中…")
        }
    }

    // ── 重签索引 ──
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        SectionTitle("重签索引并回写")
        SpacerH(4.dp)
        HintText(
            "签名钥只在 Abyss-Tools 的 Actions secret 里，Abyss-Modules 没有。这里把跨仓手工链路收成一步：" +
                "触发 Sign Anur Registry → 等运行结束 → 下载签名产物 → 把 registry.json.minisig 以单个 commit 回写到 $modulesRepo main。" +
                "改过 registry.json / entries 后必须重签，否则 App 端 fail-closed 整个仓库不可用。"
        )
        SpacerH(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("签名 ref：", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onBackground)
            listOf("main", "master").forEach { ref ->
                GlassChip(backdrop = backdrop, selected = registryRef == ref, label = ref, onClick = { registryRef = ref })
            }
        }
        SpacerH(10.dp)
        when {
            RegistrySignFlow.running -> Column {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = androidx.compose.foundation.layout.size(18.dp), strokeWidth = 2.dp)
                    SpacerW(10.dp)
                    Text(RegistrySignFlow.progress.ifBlank { "进行中…" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onBackground)
                }
                SpacerH(4.dp)
                HintText("可以切到别的页面，流程会继续；签名运行通常 1～2 分钟。")
            }
            RegistrySignFlow.error != null -> {
                Text(RegistrySignFlow.error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                SpacerH(8.dp)
                GlassButton(onClick = { confirm = true }, backdrop = backdrop, height = 42.dp) { Text("重试", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface) }
            }
            RegistrySignFlow.result != null -> {
                Icon(Icons.Outlined.Schema, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = androidx.compose.foundation.layout.size(18.dp))
                SpacerH(4.dp)
                Text(RegistrySignFlow.result.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SpacerH(8.dp)
                GlassButton(onClick = { openUrl(context, "https://github.com/$modulesRepo/commits/main") }, backdrop = backdrop, height = 42.dp) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = androidx.compose.foundation.layout.size(16.dp))
                    SpacerW(6.dp)
                    Text("查看提交历史", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                }
                SpacerH(8.dp)
                GlassButton(onClick = { RegistrySignFlow.result = null; confirm = true }, backdrop = backdrop, height = 42.dp) { Text("再签一次", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface) }
            }
            else -> {
                GlassButton(
                    onClick = { confirm = true },
                    backdrop = backdrop,
                    height = 44.dp,
                    tint = MaterialTheme.colorScheme.primary,
                    fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                ) {
                    Icon(Icons.Outlined.Schema, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = androidx.compose.foundation.layout.size(18.dp))
                    SpacerW(6.dp)
                    Text("重签并回写", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // ── 投稿 ──
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(title = "投稿与待处理", subtitle = "Abyss-Modules 的开放 PR / Issue（投稿机器人 submit-bot）")
        SpacerH(6.dp)
        when (val l = submissions) {
            is Load.Failed -> HintText(l.message)
            is Load.Loading -> HintText("读取中…")
            is Load.Ready -> if (l.data.isEmpty()) HintText("没有待处理的投稿") else l.data.forEachIndexed { index, s ->
                ListRow(
                    icon = if (s.isPr) Icons.Outlined.Schema else Icons.Outlined.Extension,
                    title = (if (s.isPr) "PR" else "Issue") + " #${s.number} · ${s.title}",
                    subtitle = "${s.user} · ${s.labels.joinToString(",") { "#$it" }.ifBlank { "无标签" }}",
                    mono = "更新 ${relativeTime(s.updatedAt)}",
                    onClick = { openUrl(context, s.htmlUrl) }
                )
                if (index < l.data.size - 1) GlassDivider()
            }
            else -> HintText("加载中…")
        }
        SpacerH(6.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(onClick = { openUrl(context, "https://github.com/$modulesRepo/actions") }, backdrop = backdrop, height = 40.dp) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = androidx.compose.foundation.layout.size(16.dp))
                SpacerW(6.dp)
                Text("Actions", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            GlassButton(onClick = { openUrl(context, "https://github.com/$modulesRepo") }, backdrop = backdrop, height = 40.dp) {
                Text("仓库主页", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }

    if (confirm) {
        ConfirmDialog(
            title = "重签模块注册表？",
            text = "将触发 Abyss-Tools 的「Sign Anur Registry」（registry_ref=$registryRef），运行完成后把签名回写到 $modulesRepo main。",
            confirmLabel = "开始",
            busy = RegistrySignFlow.running,
            onDismiss = { confirm = false },
            onConfirm = {
                confirm = false
                RegistrySignFlow.start(state.api(), registryRef)
            }
        )
    }
}
