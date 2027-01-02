package com.abyss.sovereign.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Comment
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.GlassTextField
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

    GlassEntrance(delayMillis = 90) {
        GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
            CardHeader(
                title = "用户反馈（${if (showClosed) "已关闭" else "待处理"} ${list.size}）",
                subtitle = "$repo · App 内「设置 → 反馈」自动提交",
                busy = load is Load.Loading,
                actions = { GlassIconButton(onClick = { reload(true) }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp) }
            )
            SpacerH(8.dp)
            GlassSegmentBar(backdrop = backdrop, options = listOf("待处理", "已关闭"), selected = if (showClosed) 1 else 0, onSelect = { showClosed = it == 1 })
            SpacerH(4.dp)
            when (val l = load) {
                is Load.Failed -> ErrorLine(l.message) { reload(true) }
                is Load.Ready -> if (list.isEmpty()) EmptyHint(if (showClosed) "没有已关闭的反馈" else "收件箱是空的") else list.forEachIndexed { index, fb ->
                    ListRow(
                        title = fb.title,
                        subtitle = "${fb.user} · ${fb.labels.joinToString(",") { "#$it" }.ifBlank { "未分类" }} · ${relativeTime(fb.createdAt)}" + (if (fb.comments > 0) " · ${fb.comments} 回复" else ""),
                        icon = Icons.Outlined.Feedback,
                        iconTint = if (fb.labels.any { it.equals("bug", ignoreCase = true) }) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        onClick = { detail = fb }
                    )
                    if (index < list.size - 1) Divider()
                }
                else -> LoadLine()
            }
        }
    }

    detail?.let { fb ->
        FeedbackDetailSheet(state = state, item = fb, repo = repo, onDismiss = { detail = null }, onChanged = { reload(true) })
    }
}

@Composable
private fun FeedbackDetailSheet(state: AppState, item: IssueItem, repo: String, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backdrop = LocalBackdrop.current
    val feedback = remember { FeedbackRepository(PullRepository(state.api(), state.org)) }
    var reply by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) } // reply / mark-bug / mark-enh / close / reopen
    val sections = remember(item.body) { splitFeedbackBody(item.body) }

    GlassSheet(
        visible = true, onDismiss = onDismiss, title = item.title,
        subtitle = "#${item.number} · ${item.user} · ${relativeTime(item.createdAt)} · ${item.labels.joinToString(",") { "#$it" }.ifBlank { "未分类" }}",
        actions = {
            GlassButton(onClick = { openUrl(context, item.htmlUrl) }, backdrop = backdrop, height = 46.dp) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                SpacerW(6.dp); Text("GitHub", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
            }
            if (item.state == "open") {
                GlassButton(onClick = { confirm = "mark-bug" }, backdrop = backdrop, enabled = !busy, height = 46.dp) { Text("标 bug", color = OnBackground(), style = MaterialTheme.typography.labelLarge) }
                GlassButton(onClick = { confirm = "mark-enh" }, backdrop = backdrop, enabled = !busy, height = 46.dp) { Text("标建议", color = OnBackground(), style = MaterialTheme.typography.labelLarge) }
                GlassButton(
                    onClick = { confirm = if (reply.isBlank()) "close" else "close" }, backdrop = backdrop, enabled = !busy, modifier = Modifier.weight(1f), height = 46.dp,
                    tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                ) {
                    Text(if (reply.isBlank()) "关闭" else "回复并关闭", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            } else {
                GlassButton(onClick = { confirm = "reopen" }, backdrop = backdrop, enabled = !busy, modifier = Modifier.weight(1f), height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                    Text("重新打开", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    ) {
        sections.forEach { (heading, body) ->
            if (body.isNotBlank()) {
                SectionTitle(heading)
                Text(body.take(3500), style = MaterialTheme.typography.bodySmall, color = OnBackground())
            }
        }
        MessageLine(message, isError = message?.startsWith("失败") == true)
        if (item.state == "open") {
            SectionTitle("回复")
            GlassTextField(backdrop = backdrop, value = reply, onValueChange = { reply = it }, modifier = Modifier.fillMaxWidth(), label = "回复内容（会作为评论发布）", minLines = 3)
            SpacerH(8.dp)
            GlassButton(onClick = { confirm = "reply" }, backdrop = backdrop, enabled = reply.isNotBlank() && !busy, height = 44.dp, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Comment, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                SpacerW(6.dp); Text("只回复", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
            }
        }
    }

    confirm?.let { action ->
        ConfirmDialog(
            title = when (action) {
                "reply" -> "发表回复？"; "mark-bug" -> "标记为 bug？"; "mark-enh" -> "标记为功能建议？"
                "close" -> if (reply.isBlank()) "关闭这条反馈？" else "回复并关闭？"; else -> "重新打开？"
            },
            text = "#${item.number} ${item.title}" + if (action == "reply" || (action == "close" && reply.isNotBlank())) "\n\n${reply.take(300)}" else "",
            confirmLabel = when (action) { "reply" -> "发表"; "mark-bug" -> "标记"; "mark-enh" -> "标记"; "close" -> "关闭"; else -> "重开" },
            danger = action == "close", busy = busy,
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
                    busy = false; confirm = null
                    r.fold({
                        state.showToast("已完成"); OpsCache.feedback = null; reply = ""
                        if (action == "close" || action == "reopen") onDismiss() else onChanged()
                    }, { message = "失败：${it.message}" })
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
