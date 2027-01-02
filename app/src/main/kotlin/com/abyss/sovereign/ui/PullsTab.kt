package com.abyss.sovereign.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Comment
import androidx.compose.material.icons.outlined.MergeType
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
import com.abyss.sovereign.data.CheckState
import com.abyss.sovereign.data.IssueItem
import com.abyss.sovereign.data.PullDetail
import com.abyss.sovereign.data.PullRepository
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.GlassTextField
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 合并请求页签：全组织开放 PR → 详情（可合并性 + 检查汇总）→ 评论 / 合并 / 关闭。
 * 合并闸门：可合并 + 非草稿 + 检查全绿才放开按钮；合并请求携带打开详情时的 head sha，只发一次。
 */
@Composable
fun PullsTab(state: AppState) {
    val backdrop = LocalBackdrop.current
    val scope = rememberCoroutineScope()
    var load by remember { mutableStateOf<Load<List<IssueItem>>>(Load.Idle) }
    var total by remember { mutableIntStateOf(0) }
    var limit by remember { mutableIntStateOf(40) }
    var hideBots by remember { mutableStateOf(true) }
    var detail by remember { mutableStateOf<IssueItem?>(null) }

    fun reload(force: Boolean) {
        if (!force) OpsCache.fresh(OpsCache.pulls)?.let { load = Load.Ready(it); return }
        scope.launch {
            load = Load.Loading
            runCatching { PullRepository(state.api(), state.org).search("is:pr is:open", perPage = 100) }
                .fold({ (t, list) -> total = t; OpsCache.pulls = System.currentTimeMillis() to list; load = Load.Ready(list) },
                    { load = Load.Failed(it.message ?: "读取失败") })
        }
    }

    LaunchedEffect(state.token, state.org) { reload(false) }

    val all = (load as? Load.Ready<*>)?.data as? List<IssueItem> ?: emptyList()
    val repoFilter = state.opsRepo
    val scoped = all.filter { (repoFilter == null || it.repo == repoFilter) && (!hideBots || !it.user.endsWith("[bot]")) }
    val shown = scoped.take(limit)

    GlassEntrance(delayMillis = 90) {
        GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
            CardHeader(
                title = "开放合并请求（$total）",
                subtitle = "当前 ${scoped.size} 条 · 点开查看检查状态并合并",
                busy = load is Load.Loading,
                actions = {
                    GlassIconButton(onClick = { reload(true) }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp)
                }
            )
            SpacerH(8.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip(backdrop = backdrop, selected = hideBots, label = "隐藏机器人", onClick = { hideBots = !hideBots })
            }
            SpacerH(4.dp)
            when (val l = load) {
                is Load.Failed -> ErrorLine(l.message) { reload(true) }
                is Load.Ready -> if (shown.isEmpty()) EmptyHint("没有开放 PR") else shown.forEachIndexed { index, pr ->
                    ListRow(
                        title = pr.title,
                        subtitle = "${pr.repo} #${pr.number} · ${pr.user} · 更新 ${relativeTime(pr.updatedAt)}" + (if (pr.labels.isNotEmpty()) " · ${pr.labels.joinToString(",") { "#$it" }}" else ""),
                        icon = Icons.Outlined.MergeType,
                        onClick = { detail = pr }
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

    detail?.let { pr ->
        PullDetailSheet(state = state, item = pr, onDismiss = { detail = null }, onChanged = { reload(true) })
    }
}

@Composable
private fun PullDetailSheet(state: AppState, item: IssueItem, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backdrop = LocalBackdrop.current
    val pulls = remember { PullRepository(state.api(), state.org) }
    var info by remember(item.number) { mutableStateOf<Load<Pair<PullDetail, CheckState>>>(Load.Idle) }
    var comment by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) } // merge / close / comment

    fun refresh() {
        scope.launch {
            info = Load.Loading
            info = coroutineScope {
                runCatching { pulls.pull(item.repo, item.number) }.fold({ d ->
                    val checks = runCatching { pulls.checks(item.repo, d.headSha) }.getOrDefault(CheckState(0, 0, 0, 0, 0))
                    Load.Ready(d to checks)
                }, { Load.Failed(it.message ?: "读取 PR 失败") })
            }
        }
    }
    LaunchedEffect(item.number) { refresh() }

    val pair = (info as? Load.Ready<*>)?.data as? Pair<PullDetail, CheckState>
    val detail = pair?.first
    val checks = pair?.second
    val green = checks != null && checks.failed == 0 && checks.pending == 0 && checks.passed > 0
    val canMerge = detail != null && detail.mergeGate == "OK" && green

    GlassSheet(
        visible = true, onDismiss = onDismiss, title = item.title,
        subtitle = "${item.repo} #${item.number} · ${item.user} · 更新 ${relativeTime(item.updatedAt)}",
        actions = {
            GlassButton(onClick = { openUrl(context, item.htmlUrl) }, backdrop = backdrop, height = 46.dp) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Text("GitHub", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
            }
            if (item.state == "open") {
                GlassButton(onClick = { confirm = "close" }, backdrop = backdrop, enabled = !busy, height = 46.dp, tint = MaterialTheme.colorScheme.error, fill = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)) {
                    Text("关闭", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                }
                GlassButton(onClick = { confirm = "merge" }, backdrop = backdrop, enabled = canMerge && !busy, modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                    Icon(Icons.Outlined.MergeType, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                    SpacerW(6.dp)
                    Text("合并（squash）", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    ) {
        if (item.labels.isNotEmpty()) HintText(item.labels.joinToString("  ") { "#$it" })
        if (item.body.isNotBlank()) {
            SectionTitle("描述")
            Text(item.body.take(2000), style = MaterialTheme.typography.bodyMedium, color = OnBackground())
        }
        SectionTitle("可合并性与检查")
        when (val l = info) {
            is Load.Idle, is Load.Loading -> LoadLine("读取 PR…")
            is Load.Failed -> ErrorLine(l.message) { refresh() }
            is Load.Ready -> {
                val d = l.data.first
                val c = l.data.second
                val gateLabel = when (d.mergeGate) {
                    "OK" -> "可合并"
                    "CONFLICT" -> "有冲突"
                    "BLOCKED" -> "被分支保护 / 审查阻塞"
                    "BEHIND" -> "落后于目标分支（需更新）"
                    "DRAFT" -> "草稿"
                    else -> "已合并"
                }
                DataRow("状态", gateLabel)
                DataRow("分支", "${d.headRef} → ${d.baseRef}")
                DataRow("变更", "${d.commits} 提交 · +${d.additions} / -${d.deletions}")
                SpacerH(6.dp)
                val cv = statusVisual(if (c.pending > 0) "in_progress" else "completed", when { c.failed > 0 -> "failure"; c.pending > 0 -> null; else -> "success" })
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Icon(cv.icon, contentDescription = null, tint = cv.tint, modifier = Modifier.size(18.dp))
                    SpacerW(8.dp)
                    Text("检查 ${c.passed} 通过 · ${c.failed} 失败 · ${c.pending} 待定", style = MaterialTheme.typography.bodyMedium, color = OnBackground())
                }
                if (d.mergeGate == "OK" && !green) HintText("等检查全绿后才能在这里合并")
            }
        }
        MessageLine(message, isError = message?.startsWith("失败") == true || message?.startsWith("GitHub 拒绝") == true)
        SectionTitle("评论")
        GlassTextField(backdrop = backdrop, value = comment, onValueChange = { comment = it }, modifier = Modifier.fillMaxWidth(), label = "写评论", minLines = 2)
        SpacerH(8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(onClick = { confirm = "comment" }, backdrop = backdrop, enabled = comment.isNotBlank() && !busy, height = 44.dp, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.Comment, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                SpacerW(6.dp); Text("发表评论", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
            }
        }
    }

    confirm?.let { action ->
        ConfirmDialog(
            title = when (action) { "merge" -> "合并这个 PR？"; "close" -> "关闭这个 PR？"; else -> "发表评论？" },
            text = when (action) {
                "merge" -> "#${item.number} ${item.title}\n${item.repo} · squash · head ${detail?.headSha?.take(10)}"
                "close" -> "#${item.number} ${item.title}"
                else -> comment.take(300)
            },
            confirmLabel = when (action) { "merge" -> "合并"; "close" -> "关闭"; else -> "发表" },
            danger = action == "close", busy = busy,
            onDismiss = { if (!busy) confirm = null },
            onConfirm = {
                val head = detail?.headSha
                if (action == "merge" && head == null) { confirm = null; return@ConfirmDialog }
                busy = true
                scope.launch {
                    val r = runCatching {
                        when (action) {
                            "merge" -> pulls.merge(item.repo, item.number, head!!, "squash")
                            "close" -> pulls.closePull(item.repo, item.number)
                            else -> pulls.comment(item.repo, item.number, comment.trim())
                        }
                    }
                    busy = false; confirm = null
                    r.fold({ outcome ->
                        if (outcome is PullRepository.MergeOutcome) {
                            message = if (outcome.merged) "已合并：${outcome.sha?.take(10) ?: ""}" else "GitHub 拒绝合并：${outcome.message}"
                            state.showToast(if (outcome.merged) "已合并 #${item.number}" else "合并被拒")
                            if (outcome.merged) { OpsCache.pulls = null; onChanged() }
                        } else {
                            message = "已完成"; state.showToast("已完成"); comment = ""; refresh()
                        }
                    }, { message = "失败：${it.message}" })
                }
            }
        )
    }
}

/** 新建议题（议题页签用）。 */
@Composable
fun NewIssueSheet(state: AppState, repo: String?, onDismiss: () -> Unit) {
    val backdrop = LocalBackdrop.current
    val scope = rememberCoroutineScope()
    var repoName by remember { mutableStateOf(repo ?: state.opsRepo ?: "abyss-tool/Abyss-Tools") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    GlassSheet(
        visible = true, onDismiss = { if (!busy) onDismiss() }, title = "新建议题", subtitle = "会在目标仓库开一个 Issue",
        actions = {
            GlassButton(
                onClick = {
                    busy = true
                    scope.launch {
                        val r = runCatching { state.api().createIssue(repoName.trim(), title.trim(), body.trim()) }
                        busy = false
                        r.fold({ url -> state.showToast("已创建：$url"); OpsCache.issues = null; onDismiss() }, { message = "创建失败：${it.message}" })
                    }
                },
                backdrop = backdrop, enabled = !busy && title.isNotBlank() && repoName.contains('/'), modifier = Modifier.weight(1f), height = 46.dp,
                tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                SpacerW(6.dp); Text("创建", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    ) {
        GlassTextField(backdrop = backdrop, value = repoName, onValueChange = { repoName = it }, modifier = Modifier.fillMaxWidth(), label = "仓库（owner/repo）", singleLine = true)
        GlassTextField(backdrop = backdrop, value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth(), label = "标题", singleLine = true)
        GlassTextField(backdrop = backdrop, value = body, onValueChange = { body = it }, modifier = Modifier.fillMaxWidth(), label = "正文（Markdown）", minLines = 6)
        MessageLine(message, isError = true)
    }
}

