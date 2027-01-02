package com.abyss.sovereign.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Comment
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.data.IssueItem
import com.abyss.sovereign.data.PullRepository
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassDivider
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.launch

/**
 * 议题页签：全组织开放 Issue（Search API，默认隐藏依赖更新机器人的噪音）→ 详情 → 评论 / 关闭 / 重开 / 标签。
 */
@Composable
fun IssuesTab(state: AppState) {
    val backdrop = LocalBackdrop.current
    val scope = rememberCoroutineScope()
    var load by remember { mutableStateOf<Load<List<IssueItem>>>(Load.Idle) }
    var total by remember { mutableIntStateOf(0) }
    var limit by remember { mutableIntStateOf(40) }
    var hideDeps by remember { mutableStateOf(true) }
    var detail by remember { mutableStateOf<IssueItem?>(null) }

    fun reload(force: Boolean) {
        if (!force) OpsCache.fresh(OpsCache.issues)?.let { load = Load.Ready(it); return }
        scope.launch {
            load = Load.Loading
            runCatching { PullRepository(state.api(), state.org).search("is:issue is:open", perPage = 100) }
                .fold({ (t, list) -> total = t; OpsCache.issues = System.currentTimeMillis() to list; load = Load.Ready(list) },
                    { load = Load.Failed(it.message ?: "读取失败") })
        }
    }

    LaunchedEffect(state.token, state.org) { reload(false) }

    val all = (load as? Load.Ready<*>)?.data as? List<IssueItem> ?: emptyList()
    val repoFilter = state.opsRepo
    val scoped = all.filter { (repoFilter == null || it.repo == repoFilter) && (!hideDeps || !it.isDependabot) }
    val shown = scoped.take(limit)

    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(
            title = "开放议题（$total）",
            subtitle = "Search API · 当前 ${scoped.size} 条",
            busy = load is Load.Loading,
            actions = {
                GlassChip(backdrop = backdrop, selected = hideDeps, label = "隐藏依赖更新", onClick = { hideDeps = !hideDeps })
                SpacerW(8.dp)
                GlassIconButton(onClick = { reload(true) }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp)
            }
        )
        SpacerH(6.dp)
        when (val l = load) {
            is Load.Failed -> HintText(l.message)
            is Load.Ready -> if (shown.isEmpty()) HintText("没有开放议题") else shown.forEachIndexed { index, issue ->
                ListRow(
                    icon = Icons.Outlined.Warning,
                    iconTint = if (issue.labels.any { it.equals("bug", ignoreCase = true) }) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    title = issue.title,
                    subtitle = "${issue.repo} #${issue.number} · ${issue.user}" + (if (issue.labels.isNotEmpty()) " · ${issue.labels.joinToString(",") { "#$it" }}" else ""),
                    mono = "更新 ${relativeTime(issue.updatedAt)}" + (if (issue.comments > 0) " · ${issue.comments} 评论" else ""),
                    onClick = { detail = issue }
                )
                if (index < shown.size - 1) GlassDivider()
            }
            else -> HintText("加载中…")
        }
        if (scoped.size > shown.size) {
            SpacerH(8.dp)
            GlassButton(onClick = { limit += 40 }, backdrop = backdrop, height = 38.dp, modifier = Modifier.fillMaxWidth()) {
                Text("加载更多（还有 ${scoped.size - shown.size} 条）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }

    detail?.let { issue ->
        IssueDetailSheet(state = state, item = issue, onDismiss = { detail = null }, onChanged = { reload(true) })
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun IssueDetailSheet(state: AppState, item: IssueItem, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pulls = remember { PullRepository(state.api(), state.org) }
    var comments by remember(item.number) { mutableStateOf<Load<List<Pair<String, String>>>>(Load.Idle) }
    var labels by remember { mutableStateOf<List<String>>(emptyList()) }
    var comment by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) } // close / reopen / comment

    LaunchedEffect(item.number) {
        comments = runCatching { pulls.comments(item.repo, item.number) }.fold({ Load.Ready(it) }, { Load.Failed("") })
        labels = runCatching { pulls.labels(item.repo) }.getOrDefault(emptyList())
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 760.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            HintText("${item.repo} #${item.number} · ${item.user} · 创建 ${relativeTime(item.createdAt)} · 更新 ${relativeTime(item.updatedAt)}")
            if (item.body.isNotBlank()) {
                SheetTitle("正文")
                Text(item.body.take(4000), style = MaterialTheme.typography.bodySmall)
            }
            val list = (comments as? Load.Ready<*>)?.data as? List<Pair<String, String>>
            if (!list.isNullOrEmpty()) {
                SheetTitle("评论（${list.size}）")
                list.takeLast(10).forEach { (user, body) ->
                    Text("$user：", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(body.take(600), style = MaterialTheme.typography.bodySmall)
                }
            }

            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            SheetTitle("回复")
            OutlinedTextField(
                value = comment,
                onValueChange = { comment = it },
                label = { Text("写评论") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            if (labels.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    labels.forEach { name ->
                        val on = name in item.labels
                        M3Chip(
                            selected = on,
                            label = name,
                            onClick = {
                                val next = if (on) item.labels - name else item.labels + name
                                scope.launch {
                                    busy = true
                                    runCatching { pulls.updateIssue(item.repo, item.number, labels = next) }
                                        .fold({ state.showToast("标签已更新") }, { message = "标签更新失败：${it.message}" })
                                    busy = false
                                    onChanged()
                                }
                            },
                            enabled = !busy
                        )
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { openUrl(context, item.htmlUrl) }) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    SpacerW(6.dp)
                    Text("GitHub")
                }
                OutlinedButton(onClick = { confirm = "comment" }, enabled = comment.isNotBlank() && !busy) {
                    Icon(Icons.Outlined.Comment, contentDescription = null, modifier = Modifier.size(16.dp))
                    SpacerW(6.dp)
                    Text("发表评论")
                }
                OutlinedButton(onClick = { confirm = if (item.state == "open") "close" else "reopen" }, enabled = !busy) {
                    Text(if (item.state == "open") "关闭议题" else "重新打开")
                }
            }
        }
    }

    confirm?.let { action ->
        ConfirmDialog(
            title = when (action) { "close" -> "关闭这个议题？"; "reopen" -> "重新打开？"; else -> "发表评论？" },
            text = when (action) { "comment" -> comment.take(300); else -> "${item.repo} #${item.number} · ${item.title}" },
            confirmLabel = when (action) { "close" -> "关闭"; "reopen" -> "重开"; else -> "发表" },
            danger = action == "close",
            busy = busy,
            onDismiss = { if (!busy) confirm = null },
            onConfirm = {
                busy = true
                scope.launch {
                    val r = runCatching {
                        when (action) {
                            "close" -> pulls.updateIssue(item.repo, item.number, state = "closed")
                            "reopen" -> pulls.updateIssue(item.repo, item.number, state = "open")
                            else -> pulls.comment(item.repo, item.number, comment.trim())
                        }
                    }
                    busy = false
                    confirm = null
                    r.fold(
                        onSuccess = {
                            message = "已完成"
                            state.showToast("已完成")
                            if (action != "comment") { OpsCache.issues = null; onDismiss() } else comment = ""
                        },
                        onFailure = { message = "失败：${it.message}" }
                    )
                }
            }
        )
    }
}
