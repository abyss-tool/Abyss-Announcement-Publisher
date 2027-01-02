package com.abyss.sovereign.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Comment
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Sync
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
import com.abyss.sovereign.data.IssueItem
import com.abyss.sovereign.data.PullRepository
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.GlassTextField
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.launch

/**
 * 议题页签：全组织开放 Issue（默认隐藏依赖更新机器人的噪音）→ 详情 → 评论 / 关闭 / 重开 / 标签；可新建议题。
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
    var creating by remember { mutableStateOf(false) }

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

    GlassEntrance(delayMillis = 90) {
        GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
            CardHeader(
                title = "开放议题（$total）",
                subtitle = "当前 ${scoped.size} 条",
                busy = load is Load.Loading,
                actions = {
                    GlassIconButton(onClick = { creating = true }, backdrop = backdrop, icon = Icons.Outlined.Add, contentDescription = "新建议题", size = 38.dp)
                    GlassIconButton(onClick = { reload(true) }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp)
                }
            )
            SpacerH(8.dp)
            GlassSegmentBar(backdrop = backdrop, options = listOf("全部", "隐藏依赖更新"), selected = if (hideDeps) 1 else 0, onSelect = { hideDeps = it == 1 })
            SpacerH(4.dp)
            when (val l = load) {
                is Load.Failed -> ErrorLine(l.message) { reload(true) }
                is Load.Ready -> if (shown.isEmpty()) EmptyHint("没有开放议题") else shown.forEachIndexed { index, issue ->
                    ListRow(
                        title = issue.title,
                        subtitle = "${issue.repo} #${issue.number} · ${issue.user} · 更新 ${relativeTime(issue.updatedAt)}" + (if (issue.comments > 0) " · ${issue.comments} 评论" else ""),
                        icon = Icons.Outlined.BugReport,
                        iconTint = if (issue.labels.any { it.equals("bug", ignoreCase = true) }) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        onClick = { detail = issue }
                    )
                    if (index < shown.size - 1) Divider()
                }
                else -> LoadLine()
            }
            if (scoped.size > shown.size) {
                SpacerH(8.dp)
                GlassButton(onClick = { limit += 40 }, backdrop = backdrop, height = 40.dp, modifier = Modifier.fillMaxWidth()) {
                    Text("加载更多（还有 ${scoped.size - shown.size} 条）", style = MaterialTheme.typography.labelLarge, color = OnBackground())
                }
            }
        }
    }

    detail?.let { issue ->
        IssueDetailSheet(state = state, item = issue, onDismiss = { detail = null }, onChanged = { reload(true) })
    }
    if (creating) {
        NewIssueSheet(state = state, repo = state.opsRepo, onDismiss = { creating = false; reload(false) })
    }
}

@Composable
private fun IssueDetailSheet(state: AppState, item: IssueItem, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backdrop = LocalBackdrop.current
    val pulls = remember { PullRepository(state.api(), state.org) }
    var comments by remember(item.number) { mutableStateOf<Load<List<Pair<String, String>>>>(Load.Idle) }
    var labels by remember { mutableStateOf<List<String>>(emptyList()) }
    var comment by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) } // close / reopen / comment
    var currentLabels by remember { mutableStateOf(item.labels) }

    LaunchedEffect(item.number) {
        comments = runCatching { pulls.comments(item.repo, item.number) }.fold({ Load.Ready(it) }, { Load.Failed("") })
        labels = runCatching { pulls.labels(item.repo) }.getOrDefault(emptyList())
    }

    GlassSheet(
        visible = true, onDismiss = onDismiss, title = item.title,
        subtitle = "${item.repo} #${item.number} · ${item.user} · 更新 ${relativeTime(item.updatedAt)}",
        actions = {
            GlassButton(onClick = { openUrl(context, item.htmlUrl) }, backdrop = backdrop, height = 46.dp) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                SpacerW(6.dp); Text("GitHub", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
            }
            GlassButton(onClick = { confirm = "comment" }, backdrop = backdrop, enabled = comment.isNotBlank() && !busy, height = 46.dp, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.Comment, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                SpacerW(6.dp); Text("发表评论", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
            }
            GlassButton(
                onClick = { confirm = if (item.state == "open") "close" else "reopen" }, backdrop = backdrop, enabled = !busy, height = 46.dp,
                tint = if (item.state == "open") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                fill = (if (item.state == "open") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary).copy(alpha = 0.14f)
            ) {
                Text(if (item.state == "open") "关闭" else "重开", style = MaterialTheme.typography.labelLarge, color = if (item.state == "open") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        }
    ) {
        if (item.body.isNotBlank()) {
            SectionTitle("正文")
            Text(item.body.take(4000), style = MaterialTheme.typography.bodyMedium, color = OnBackground())
        }
        val list = (comments as? Load.Ready<*>)?.data as? List<Pair<String, String>>
        if (!list.isNullOrEmpty()) {
            SectionTitle("评论（${list.size}）")
            list.takeLast(10).forEach { (user, body) ->
                Text(user, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                Text(body.take(600), style = MaterialTheme.typography.bodySmall, color = OnBackground())
                SpacerH(6.dp)
            }
        }
        if (labels.isNotEmpty()) {
            SectionTitle("标签")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                labels.take(8).forEach { name ->
                    val on = name in currentLabels
                    GlassChip(backdrop = backdrop, selected = on, label = name, onClick = {
                        val next = if (on) currentLabels - name else currentLabels + name
                        currentLabels = next
                        scope.launch {
                            busy = true
                            runCatching { pulls.updateIssue(item.repo, item.number, labels = next) }.fold({ state.showToast("标签已更新") }, { message = "标签更新失败：${it.message}" })
                            busy = false; onChanged()
                        }
                    })
                }
            }
        }
        MessageLine(message, isError = message?.startsWith("失败") == true)
        SectionTitle("回复")
        GlassTextField(backdrop = backdrop, value = comment, onValueChange = { comment = it }, modifier = Modifier.fillMaxWidth(), label = "写评论", minLines = 3)
    }

    confirm?.let { action ->
        ConfirmDialog(
            title = when (action) { "close" -> "关闭这个议题？"; "reopen" -> "重新打开？"; else -> "发表评论？" },
            text = when (action) { "comment" -> comment.take(300); else -> "${item.repo} #${item.number} · ${item.title}" },
            confirmLabel = when (action) { "close" -> "关闭"; "reopen" -> "重开"; else -> "发表" },
            danger = action == "close", busy = busy,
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
                    busy = false; confirm = null
                    r.fold({
                        message = "已完成"; state.showToast("已完成")
                        if (action != "comment") { OpsCache.issues = null; onDismiss() } else comment = ""
                    }, { message = "失败：${it.message}" })
                }
            }
        )
    }
}

