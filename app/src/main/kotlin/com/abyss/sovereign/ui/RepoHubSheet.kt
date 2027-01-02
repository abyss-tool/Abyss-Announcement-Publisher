package com.abyss.sovereign.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RocketLaunch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.OpsTab
import com.abyss.sovereign.Screen
import com.abyss.sovereign.data.ActionsRepository
import com.abyss.sovereign.data.ReleaseRepository
import com.abyss.sovereign.data.RepoEntry
import com.abyss.sovereign.data.WorkflowRun
import com.abyss.sovereign.data.objects
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 仓库中心（玻璃浮层）：一个仓库的信息、入口（运行 / PR / 议题 / Release / 触发工作流）、
 * Secrets 名单、最近运行，以及文件浏览 → 查看 → 编辑 → 提交（直推默认分支，或新分支 + PR）。
 */
@Composable
fun RepoHubSheet(state: AppState, repo: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val meta = state.repos?.firstOrNull { it.fullName == repo }
    val branch = meta?.defaultBranch ?: "main"
    var mode by remember { mutableIntStateOf(0) } // 0 信息 1 文件 2 查看 3 编辑
    var dirPath by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<Load<List<RepoEntry>>>(Load.Idle) }
    var current by remember { mutableStateOf<RepoEntry?>(null) }
    var fileText by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf("") }
    var commitMessage by remember { mutableStateOf("") }
    var prMode by remember { mutableIntStateOf(0) } // 0 直推 1 新分支 + PR
    var newBranch by remember { mutableStateOf("") }
    var secrets by remember { mutableStateOf<List<String>?>(null) }
    var latestRelease by remember { mutableStateOf<String?>(null) }
    var runs by remember { mutableStateOf<List<WorkflowRun>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var showDispatch by remember { mutableStateOf(false) }

    fun openDir(path: String) {
        dirPath = path
        scope.launch {
            entries = Load.Loading
            entries = runCatching { state.api().listDir(repo, branch, path).sortedWith(compareByDescending<RepoEntry> { it.isDir }.thenBy { it.name.lowercase() }) }
                .fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "读取失败") })
        }
    }

    fun openFile(entry: RepoEntry) {
        current = entry
        fileText = null
        mode = 2
        scope.launch {
            fileText = if (entry.size > 900_000) null else runCatching { state.api().readFile(repo, branch, entry.path) }.getOrNull()
        }
    }

    LaunchedEffect(repo) {
        scope.launch {
            coroutineScope {
                val s = async { runCatching { state.api().repoSecretNames(repo) }.getOrNull() }
                val r = async { runCatching { ReleaseRepository(state.api()).releases(repo, 1).firstOrNull()?.tagName }.getOrNull() }
                val w = async { runCatching { state.api().get("repos/$repo/actions/runs", mapOf("per_page" to "5")).optJSONArray("workflow_runs")?.objects()?.map { WorkflowRun.from(repo, it) } }.getOrNull() }
                secrets = s.await(); latestRelease = r.await(); runs = w.await()
            }
        }
    }

    val goOps: (OpsTab) -> Unit = { tab ->
        state.opsRepo = repo; state.opsTab = tab; state.screen = Screen.Ops; onDismiss()
    }

    GlassSheet(
        visible = true, onDismiss = onDismiss,
        title = if (mode == 0) repo.substringAfter('/') else if (mode == 1) (dirPath.ifBlank { "/" }) else current?.path ?: "",
        subtitle = when (mode) {
            0 -> meta?.description?.take(80) ?: repo
            1 -> "$repo · 分支 $branch"
            else -> "$repo · $branch"
        },
        actions = {
            when (mode) {
                0 -> {
                    GlassButton(onClick = { mode = 1; openDir("") }, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                        SpacerW(6.dp); Text("浏览文件", color = OnBackground(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                    GlassButton(onClick = { showDispatch = true }, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp) {
                        Icon(Icons.Outlined.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        SpacerW(6.dp); Text("触发工作流", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
                    }
                }
                1 -> GlassButton(onClick = { mode = 0 }, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp) {
                    Text("返回仓库信息", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
                }
                2 -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassButton(onClick = { mode = 1 }, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp) { Text("返回", color = OnBackground(), style = MaterialTheme.typography.labelLarge) }
                    if (fileText != null && meta?.archived != true) {
                        GlassButton(onClick = { editText = fileText.orEmpty(); commitMessage = ""; newBranch = "sovereign/${current?.name?.substringBeforeLast('.') ?: "edit"}"; mode = 3 }, backdrop = LocalBackdrop.current, modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                            Icon(Icons.Outlined.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                            SpacerW(6.dp); Text("编辑", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassButton(onClick = { mode = 2 }, backdrop = LocalBackdrop.current, enabled = !busy, modifier = Modifier.weight(1f), height = 46.dp) { Text("取消", color = OnBackground(), style = MaterialTheme.typography.labelLarge) }
                    GlassButton(onClick = { confirm = true }, backdrop = LocalBackdrop.current, enabled = !busy && commitMessage.isNotBlank() && (prMode == 0 || newBranch.isNotBlank()), modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                        Icon(Icons.Outlined.RocketLaunch, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                        SpacerW(6.dp); Text(if (prMode == 0) "提交到 $branch" else "新建分支并开 PR", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    ) {
        when (mode) {
            0 -> {
                DataRow("默认分支", branch)
                DataRow("语言", meta?.language ?: "—")
                DataRow("最近推送", relativeTime(meta?.pushedAt.orEmpty()))
                DataRow("开放议题", meta?.openIssues?.toString() ?: "—")
                DataRow("最新 Release", latestRelease ?: "—")
                if (meta?.isPrivate == true) DataRow("可见性", "私有")
                if (meta?.archived == true) DataRow("状态", "已归档（只读）")
                SpacerH(6.dp)
                GlassSegmentBar(backdrop = LocalBackdrop.current, options = listOf("运行", "PR", "议题", "Release"), selected = -1, onSelect = { goOps(OpsTab.entries[it]) })
                SpacerH(6.dp)
                SectionTitle("最近运行")
                val list = runs
                when {
                    list == null -> LoadLine()
                    list.isEmpty() -> EmptyHint("没有运行记录")
                    else -> list.take(5).forEach { r ->
                        val v = statusVisual(r.status, r.conclusion)
                        ListRow(title = r.displayTitle.ifBlank { r.workflowName }, subtitle = "${r.workflowName} · ${relativeTime(r.createdAt)} · ${v.label}", icon = v.icon, iconTint = v.tint, onClick = { state.opsRepo = repo; state.opsTab = OpsTab.Runs; state.screen = Screen.Ops; onDismiss() })
                    }
                }
                SectionTitle("Secrets 名单")
                HintText(secrets?.joinToString(" · ")?.ifBlank { "（无）" } ?: "读取中…")
                MessageLine(message, isError = true)
                ListRow(title = "在 GitHub 打开仓库", icon = Icons.Outlined.OpenInNew, onClick = { openUrl(context, "https://github.com/$repo") })
            }
            1 -> {
                when (val l = entries) {
                    is Load.Failed -> ErrorLine(l.message) { openDir(dirPath) }
                    is Load.Ready -> if (l.data.isEmpty()) EmptyHint("空目录") else l.data.forEach { e ->
                        ListRow(
                            title = e.name,
                            subtitle = if (e.isDir) "目录" else formatBytes(e.size),
                            icon = if (e.isDir) Icons.Outlined.Folder else Icons.Outlined.Description,
                            onClick = { if (e.isDir) openDir(e.path) else openFile(e) }
                        )
                    }
                    else -> LoadLine()
                }
                if (dirPath.isNotBlank()) {
                    SpacerH(6.dp)
                    ListRow(title = "返回上一级", icon = Icons.Outlined.Folder, onClick = { openDir(dirPath.substringBeforeLast('/', "")) })
                }
            }
            2 -> {
                when {
                    fileText == null && (current?.size ?: 0L) > 900_000L -> EmptyHint("文件过大或为二进制，不预览")
                    fileText == null -> LoadLine()
                    else -> Text(fileText.orEmpty().take(20000), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = OnBackground())
                }
            }
            else -> {
                MessageLine(message, isError = true)
                BareTextField(value = editText, onValueChange = { editText = it }, label = "文件内容", minLines = 12)
                BareTextField(value = commitMessage, onValueChange = { commitMessage = it }, label = "提交说明", singleLine = true)
                SpacerH(6.dp)
                GlassSegmentBar(backdrop = LocalBackdrop.current, options = listOf("直接提交到 $branch", "新分支 + PR"), selected = prMode, onSelect = { prMode = it })
                if (prMode == 1) {
                    SpacerH(6.dp)
                    BareTextField(value = newBranch, onValueChange = { newBranch = it }, label = "新分支名", singleLine = true, supporting = "从 $branch 分支拉出；提交后自动开 PR")
                }
            }
        }
    }

    if (confirm) {
        ConfirmDialog(
            title = if (prMode == 0) "提交到 $branch？" else "新建分支并开 PR？",
            text = "${current?.path}\n「${commitMessage.take(80)}」" + if (prMode == 0) "\n\n直推默认分支会触发该仓库的 push 工作流。" else "\n\n分支 $newBranch → $branch",
            confirmLabel = "提交", busy = busy,
            onDismiss = { if (!busy) confirm = false },
            onConfirm = {
                busy = true
                scope.launch {
                    val api = state.api()
                    val targetBranch = if (prMode == 0) branch else newBranch.trim()
                    val result = runCatching {
                        if (prMode == 1) api.createBranch(repo, branch, targetBranch)
                        val commit = api.commitFiles(repo, targetBranch, commitMessage.trim(), listOf(com.abyss.sovereign.data.FileUpload(current?.path.orEmpty(), editText.toByteArray(Charsets.UTF_8))))
                        if (prMode == 1) api.createPull(repo, commitMessage.trim().lines().first(), targetBranch, branch, "经由 Abyss Sovereign 编辑 ${current?.path}\n\n$commit")
                        commit.htmlUrl
                    }
                    busy = false; confirm = false
                    result.fold({
                        message = null
                        state.showToast("已提交")
                        mode = 1; openDir(dirPath)
                        OpsCache.pulls = null
                    }, { message = "提交失败：${it.message}" })
                }
            }
        )
    }

    if (showDispatch) {
        DispatchSheet(state = state, onDismiss = { showDispatch = false }, presetRepo = repo)
    }
}
