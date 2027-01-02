package com.abyss.sovereign.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Comment
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Sync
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.data.FeedbackRepository
import com.abyss.sovereign.data.IssueItem
import com.abyss.sovereign.data.PullRepository
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassDivider
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.launch

/** 反馈页签：Abyss-Feedback 收件箱 —— 主 App「设置 → 反馈」自动提交的 Issue（含环境信息与诊断日志）。 */
@Composable
fun FeedbackTab(state: AppState) {
    val backdrop = LocalBackdrop.current
    val scope = rememberCoroutineScope()
    val repo = SovereignPrefs.DEFAULT_FEEDBACK_REPO
    var load by remember { mutableStateOf<Load<List<IssueItem>>>(Load.Idle) }
    var showClosed by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<IssueItem?>(null) }

    fun reload(force: Boolean) {
        if (!force && !showClosed) OpsCache.fresh(OpsCache.feedback)?.let { load = Load.Ready(it); return }
        scope.launch {
            load = Load.Loading
            runCatching { FeedbackRepository(PullRepository(state.api(), state.org)).list(repo, if (showClosed) "closed" else "open") }
                .fold({ if (!showClosed) OpsCache.feedback = System.currentTimeMillis() to it; load = Load.Ready(it) },
                    { load = Load.Failed(it.message ?: "读取失败") })
        }
    }

    LaunchedEffect(state.token, showClosed) { reload(false) }

    val list = (load as? Load.Ready<*>)?.data as? List<IssueItem> ?: emptyList()

    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(
            title = "用户反馈（${if (showClosed) "已关闭" else "待处理"}）",
            subtitle = "$repo · App 内「设置 → 反馈」自动提交",
            busy = load is Load.Loading,
            actions = {
                GlassChip(backdrop = backdrop, selected = showClosed, label = "看已关闭", onClick = { showClosed = !showClosed })
                SpacerW(8.dp)
                GlassIconButton(onClick = { reload(true) }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp)
            }
        )
        SpacerH(6.dp)
        when (val l = load) {
            is Load.Failed -> HintText(l.message)
            is Load.Ready -> if (list.isEmpty()) HintText(if (showClosed) "没有已关闭的反馈" else "收件箱是空的 🎉") else list.forEachIndexed { index, fb ->
                ListRow(
                    icon = Icons.Outlined.Feedback,
                    iconTint = if (fb.labels.any { it.equals("bug", ignoreCase = true) }) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    title = fb.title,
                    subtitle = "${fb.user} · ${fb.labels.joinToString(",") { "#$it" }.ifBlank { "未分类" }}",
                    mono = "${relativeTime(fb.createdAt)}" + (if (fb.comments > 0) " · ${fb.comments} 回复" else ""),
                    onClick = { detail = fb }
                )
                if (index < list.size - 1) GlassDivider()
            }
            else -> HintText("加载中…")
        }
    }

    detail?.let { fb ->
        FeedbackDetailSheet(state = state, item = fb, repo = repo, onDismiss = { detail = null }, onChanged = { reload(true) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedbackDetailSheet(state: AppState, item: IssueItem, repo: String, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feedback = remember { FeedbackRepository(PullRepository(state.api(), state.org)) }
    var reply by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, String?>?>(null) } // (action, canned reason)

    // 正文分段：用户描述 / 环境 / 诊断日志 / 崩溃
    val sections = remember(item.body) { splitFeedbackBody(item.body) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 780.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            HintText("#${item.number} · ${item.user} · ${relativeTime(item.createdAt)} · ${item.labels.joinToString(",") { "#$it" }.ifBlank { "未分类" }}")
            sections.forEach { (heading, body) ->
                if (body.isNotBlank()) {
                    SheetTitle(heading)
                    Text(body.take(3500), style = MaterialTheme.typography.bodySmall)
                }
            }

            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            SheetTitle("回复")
            OutlinedTextField(
                value = reply,
                onValueChange = { reply = it },
                label = { Text("回复内容（会作为评论发布）") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { openUrl(context, item.htmlUrl) }) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    SpacerW(6.dp)
                    Text("GitHub")
                }
                if (item.state == "open") {
                    OutlinedButton(onClick = { confirm = "reply" to null }, enabled = reply.isNotBlank() && !busy) {
                        Icon(Icons.Outlined.Comment, contentDescription = null, modifier = Modifier.size(16.dp))
                        SpacerW(6.dp)
                        Text("回复")
                    }
                    OutlinedButton(onClick = { confirm = "mark-bug" to null }, enabled = !busy) { Text("标为 bug") }
                    OutlinedButton(onClick = { confirm = "mark-enh" to null }, enabled = !busy) { Text("标为建议") }
                    OutlinedButton(onClick = { confirm = "close" to null }, enabled = !busy) { Text(if (reply.isBlank()) "关闭" else "回复并关闭") }
                } else {
                    OutlinedButton(onClick = { confirm = "reopen" to null }, enabled = !busy) { Text("重新打开") }
                }
            }
        }
    }

    confirm?.let { (action, _) ->
        ConfirmDialog(
            title = when (action) {
                "reply" -> "发表回复？"
                "mark-bug" -> "标记为 bug？"
                "mark-enh" -> "标记为功能建议？"
                "close" -> "关闭这条反馈？"
                else -> "重新打开？"
            },
            text = "#${item.number} ${item.title}" + if (action == "reply" || action == "close") "\n\n${reply.take(300)}" else "",
            confirmLabel = when (action) { "reply" -> "发表"; "mark-bug" -> "标记"; "mark-enh" -> "标记"; "close" -> "关闭"; else -> "重开" },
            danger = action == "close",
            busy = busy,
            onDismiss = { if (!busy) confirm = null },
            onConfirm = {
                busy = true
                scope.launch {
                    val r = runCatching {
                        when (action) {
                            "reply" -> feedback.reply(repo, item.number, reply.trim())
                            "mark-bug" -> { feedback.ensureLabel(repo, "bug", "d73a4a"); feedback.setLabels(repo, item.number, (item.labels + "bug").distinct()) }
                            "mark-enh" -> { feedback.ensureLabel(repo, "enhancement", "a2eeef"); feedback.setLabels(repo, item.number, (item.labels + "enhancement").distinct()) }
                            "close" -> feedback.close(repo, item.number, reply.trim().ifBlank { null })
                            "reopen" -> feedback.reopen(repo, item.number)
                            else -> Unit
                        }
                    }
                    busy = false
                    confirm = null
                    r.fold(
                        onSuccess = {
                            state.showToast("已完成")
                            OpsCache.feedback = null
                            reply = ""
                            if (action == "close" || action == "reopen") onDismiss() else onChanged()
                        },
                        onFailure = { message = "失败：${it.message}" }
                    )
                }
            }
        )
    }
}

/** 把反馈 Issue 正文按「## 标题」切成 (标题, 内容) 段，去掉隐藏标记行。 */
fun splitFeedbackBody(body: String): List<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>()
    var heading = "描述"
    val sb = StringBuilder()
    body.lineSequence().forEach { line ->
        if (line.startsWith("<!--")) return@forEach
        if (line.startsWith("## ")) {
            out += heading to sb.toString().trim()
            heading = line.removePrefix("## ").trim()
            sb.setLength(0)
        } else {
            sb.appendLine(line)
        }
    }
    out += heading to sb.toString().trim()
    return out
}
