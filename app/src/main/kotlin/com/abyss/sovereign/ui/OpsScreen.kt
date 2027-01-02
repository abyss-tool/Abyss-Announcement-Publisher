package com.abyss.sovereign.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.OpsTab
import com.abyss.sovereign.ui.glass.GlassBanner
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.SpacerH

/** 运维页的内存缓存（45 秒内切页签不重拉；刷新按钮强制重拉）。 */
object OpsCache {
    @Volatile var runs: Pair<Long, List<com.abyss.sovereign.data.WorkflowRun>>? = null
    @Volatile var pulls: Pair<Long, List<com.abyss.sovereign.data.IssueItem>>? = null
    @Volatile var issues: Pair<Long, List<com.abyss.sovereign.data.IssueItem>>? = null
    @Volatile var releases: Pair<Long, List<com.abyss.sovereign.data.Release>>? = null
    @Volatile var feedback: Pair<Long, List<com.abyss.sovereign.data.IssueItem>>? = null

    fun <T> fresh(pair: Pair<Long, List<T>>?, ttlMs: Long = 45_000): List<T>? =
        pair?.takeIf { System.currentTimeMillis() - it.first < ttlMs }?.second
}

/**
 * 运维页：一条玻璃分段条切换六个子页签；仓库过滤是一个选择器字段（不是一排芯片）。
 * 所有写操作都在各页签内经确认后只发一次。
 */
@Composable
fun OpsScreen(state: AppState) {
    val backdrop = LocalBackdrop.current
    var showDispatch by remember { mutableStateOf(false) }
    var showRepoPicker by remember { mutableStateOf(false) }

    LaunchedEffect(state.token, state.org) {
        if (state.ready) runCatching { state.ensureRepos() }
    }

    val tabs = OpsTab.entries.map { it.label }
    val repos = state.repos.orEmpty().filter { !it.archived }.sortedBy { it.name }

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
                title = "运维",
                subtitle = state.opsRepo?.let { "仓库：$it" } ?: "全组织 · ${state.org}",
                trailing = {
                    GlassIconButton(onClick = { showDispatch = true }, backdrop = backdrop, icon = Icons.Outlined.Bolt, contentDescription = "触发工作流", tint = MaterialTheme.colorScheme.primary, size = 40.dp)
                    GlassIconButton(onClick = { showRepoPicker = true }, backdrop = backdrop, icon = Icons.Outlined.FolderOpen, contentDescription = "选择仓库", size = 40.dp)
                }
            )
        }

        if (!state.ready) {
            GlassBanner(
                backdrop = backdrop, icon = Icons.Outlined.Warning, iconTint = MaterialTheme.colorScheme.error,
                title = "尚未配置 GitHub 令牌", actionLabel = "去设置",
                onAction = { state.screen = com.abyss.sovereign.Screen.Settings }
            )
            return@Column
        }

        GlassEntrance(delayMillis = 30) {
            GlassSegmentBar(backdrop = backdrop, options = tabs, selected = state.opsTab.ordinal, onSelect = { state.opsTab = OpsTab.entries[it] })
        }

        // 仓库过滤：选择器字段（null = 全部仓库）
        GlassEntrance(delayMillis = 60) {
            GlassSelectField(
                backdrop = backdrop,
                label = "仓库范围",
                value = state.opsRepo?.substringAfter('/') ?: "全部仓库（${repos.size}）",
                onClick = { showRepoPicker = true }
            )
        }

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

    PickerSheet(
        visible = showRepoPicker, title = "仓库范围",
        items = listOf<String?>(null) + repos.map { it.fullName },
        itemTitle = { it?.substringAfter('/') ?: "全部仓库（${repos.size}）" },
        itemSubtitle = { it?.let { full -> repos.firstOrNull { r -> r.fullName == full }?.description?.take(60) } },
        selectedItem = state.opsRepo,
        onPick = { state.opsRepo = it }, onDismiss = { showRepoPicker = false }
    )

    if (showDispatch) {
        DispatchSheet(state = state, onDismiss = { showDispatch = false })
    }
}
