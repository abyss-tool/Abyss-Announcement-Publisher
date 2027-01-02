package com.abyss.sovereign.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.OpsTab
import com.abyss.sovereign.data.IssueItem
import com.abyss.sovereign.data.Release
import com.abyss.sovereign.data.WorkflowRun
import com.abyss.sovereign.ui.glass.GlassBanner
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW

/** 运维页的内存缓存（45 秒内切页签不重拉；下拉 / 刷新按钮强制重拉）。 */
object OpsCache {
    @Volatile var runs: Pair<Long, List<WorkflowRun>>? = null
    @Volatile var pulls: Pair<Long, List<IssueItem>>? = null
    @Volatile var issues: Pair<Long, List<IssueItem>>? = null
    @Volatile var releases: Pair<Long, List<Release>>? = null
    @Volatile var feedback: Pair<Long, List<IssueItem>>? = null

    fun <T> fresh(pair: Pair<Long, List<T>>?, ttlMs: Long = 45_000): List<T>? =
        pair?.takeIf { System.currentTimeMillis() - it.first < ttlMs }?.second
}

/**
 * 运维页 —— 组织的日常操控台：六个子页签（运行 / 合并请求 / 议题 / 发布 / 反馈 / 模块）
 * + 仓库过滤。所有写操作都在各页签内经确认对话框后只发一次。
 */
@Composable
fun OpsScreen(state: AppState) {
    val backdrop = LocalBackdrop.current
    var showDispatch by remember { mutableStateOf(false) }

    // 进入页面时仓库清单就位（过滤器 + 聚合查询都要用）
    LaunchedEffect(state.token, state.org) {
        if (state.ready) runCatching { state.ensureRepos() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassEntrance(delayMillis = 0) {
            ScreenHeader("运维", state.opsRepo?.let { "仓库过滤：$it" } ?: "全组织 · ${state.org}")
        }

        if (!state.ready) {
            GlassBanner(
                backdrop = backdrop,
                icon = Icons.Outlined.Bolt,
                iconTint = MaterialTheme.colorScheme.error,
                title = "尚未配置 GitHub 令牌",
                actionLabel = "去设置",
                onAction = { state.screen = com.abyss.sovereign.Screen.Settings }
            )
            return@Column
        }

        // ── 子页签 ──
        GlassEntrance(delayMillis = 30) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OpsTab.entries.forEach { tab ->
                    GlassChip(
                        backdrop = backdrop,
                        selected = state.opsTab == tab,
                        label = tab.label,
                        onClick = { state.opsTab = tab }
                    )
                }
            }
        }

        // ── 仓库过滤（全部 + 组织内未归档仓库）──
        val repos = state.repos.orEmpty().filter { !it.archived }
        GlassEntrance(delayMillis = 60) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip(backdrop = backdrop, selected = state.opsRepo == null, label = "全部仓库", onClick = { state.opsRepo = null })
                repos.forEach { r ->
                    GlassChip(backdrop = backdrop, selected = state.opsRepo == r.name || state.opsRepo == r.fullName, label = r.name, onClick = { state.opsRepo = r.fullName })
                }
            }
        }

        // ── 触发工作流入口 ──
        GlassEntrance(delayMillis = 90) {
            GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    SpacerW(10.dp)
                    Column(Modifier.weight(1f)) {
                        Text("手动触发工作流", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
                        HintText("选仓库 → 选工作流 → 填输入 → 确认触发（workflow_dispatch）")
                    }
                }
                SpacerH(10.dp)
                com.abyss.sovereign.ui.glass.GlassButton(
                    onClick = { showDispatch = true },
                    backdrop = backdrop,
                    height = 42.dp,
                    tint = MaterialTheme.colorScheme.primary,
                    fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                ) {
                    Text("触发工作流…", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(0.dp))

        when (state.opsTab) {
            OpsTab.Runs -> RunsTab(state)
            OpsTab.Pulls -> PullsTab(state)
            OpsTab.Issues -> IssuesTab(state)
            OpsTab.Releases -> ReleasesTab(state)
            OpsTab.Feedback -> FeedbackTab(state)
            OpsTab.Modules -> ModulesTab(state)
        }
        SpacerH(6.dp)
    }

    if (showDispatch) {
        DispatchSheet(state, onDismiss = { showDispatch = false })
    }
}
