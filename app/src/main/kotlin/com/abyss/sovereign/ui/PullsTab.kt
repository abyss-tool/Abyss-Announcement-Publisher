package com.abyss.sovereign.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Comment
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import com.abyss.sovereign.data.CheckState
import com.abyss.sovereign.data.IssueItem
import com.abyss.sovereign.data.PullDetail
import com.abyss.sovereign.data.PullRepository
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassDivider
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 合并请求页签：全组织开放 PR（Search API）→ 详情（可合并性 + 检查状态）→ 评论 / 合并 / 关闭。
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

    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(
            title = "开放合并请求（$total）",
            subtitle = "Search API · 当前 ${scoped.size} 条",
            busy = load is Load.Loading,
            actions = {
                GlassChip(backdrop = backdrop, selected = hideBots, label = "隐藏机器人", onClick = { hideBots = !hideBots })
                SpacerW(8.dp)
                GlassIconButton(onClick = { reload(true) }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp)
            }
        )
        SpacerH(6.dp)
        when (val l = load) {
            is Load.Failed -> HintText(l.message)
            is Load.Ready -> if (shown.isEmpty()) HintText("没有开放 PR") else shown.forEachIndexed { index, pr ->
                ListRow(
                    icon = Icons.Outlined.MergeType,
                    title = pr.title,
                    subtitle = "${pr.repo} #${pr.number} · ${pr.user}" + (if (pr.labels.isNotEmpty()) " · ${pr.labels.joinToString(",") { "#$it" }}" else ""),
                    mono = "更新 ${relativeTime(pr.updatedAt)}" + (if (pr.comments > 0) " · ${pr.comments} 评论" else ""),
                    onClick = { detail = pr }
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

    detail?.let { pr ->
        PullDetailSheet(state = state, item = pr, onDismiss = { detail = null }, onChanged = { reload(true) })
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PullDetailSheet(state: AppState, item: IssueItem, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
                val d = async { runCatching { pulls.pull(item.repo, item.number) } }
                d.await().fold({ detail ->
                    val checks = runCatching { pulls.checks(item.repo, detail.headSha) }.getOrDefault(CheckState(0, 0, 0, 0, 0))
                    Load.Ready(detail to checks)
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
            if (item.labels.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.labels.forEach { M3Chip(selected = false, label = "#$it", onClick = {}, enabled = false) }
                }
            }
            if (item.body.isNotBlank()) {
                SheetTitle("描述")
                Text(item.body.take(2000), style = MaterialTheme.typography.bodySmall)
            }

            SheetTitle("可合并性与检查")
            when (val l = info) {
                is Load.Idle, is Load.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    SpacerW(10.dp)
                    Text("读取中…", style = MaterialTheme.typography.bodySmall)
                }
                is Load.Failed -> Text(l.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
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
                    Text(
                        "$gateLabel · ${d.headRef} → ${d.baseRef} · ${d.commits} 提交 · +${d.additions} / -${d.deletions}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Mono("head ${d.headSha.take(10)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val cv = statusVisual(if (c.pending > 0) "in_progress" else "completed", when { c.failed > 0 -> "failure"; c.pending > 0 -> null; else -> "success" })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(cv.icon, contentDescription = null, tint = cv.tint, modifier = Modifier.size(18.dp))
                        SpacerW(8.dp)
                        Text("检查 ${c.passed} 通过 · ${c.failed} 失败 · ${c.pending} 待定", style = MaterialTheme.typography.bodySmall)
                    }
                    if (d.mergeGate == "OK" && !green) {
                        HintText("等检查全绿后才能在这里合并")
                    }
                }
            }

            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            SheetTitle("评论")
            OutlinedTextField(
                value = comment,
                onValueChange = { comment = it },
                label = { Text("写评论（可选）") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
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
                OutlinedButton(onClick = { confirm = "close" }, enabled = !busy) { Text("关闭 PR") }
                Button(onClick = { confirm = "merge" }, enabled = canMerge && !busy, modifier = Modifier.height(42.dp)) {
                    Icon(Icons.Outlined.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
                    SpacerW(6.dp)
                    Text("合并（squash）", fontWeight = FontWeight.SemiBold)
                }
            }
            if (detail != null && detail.mergeGate == "OK" && !green) {
                HintText("合并按钮在检查全绿后可用")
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
            danger = action == "close",
            busy = busy,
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
                    busy = false
                    confirm = null
                    r.fold(
                        onSuccess = { outcome ->
                            if (outcome is PullRepository.MergeOutcome) {
                                message = if (outcome.merged) "已合并：${outcome.sha?.take(10) ?: ""}" else "GitHub 拒绝合并：${outcome.message}"
                                state.showToast(if (outcome.merged) "已合并 #${item.number}" else "合并被拒")
                                if (outcome.merged) { OpsCache.pulls = null; onChanged() }
                            } else {
                                message = "已完成"
                                state.showToast("已完成")
                                comment = ""
                                refresh()
                            }
                        },
                        onFailure = { message = "失败：${it.message}" }
                    )
                }
            }
        )
    }
}
