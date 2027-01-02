package com.abyss.sovereign.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Replay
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.data.ActionsRepository
import com.abyss.sovereign.data.Job
import com.abyss.sovereign.data.WorkflowRun
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.data.runsAcross
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 运行页签：全组织最近的工作流运行（逐仓最近 10 条合并），按状态过滤；
 * 点开看作业与步骤，可就地查看失败日志尾部、重跑、重跑失败作业、取消。
 */
@Composable
fun RunsTab(state: AppState) {
    val backdrop = LocalBackdrop.current
    val scope = rememberCoroutineScope()
    var runs by remember { mutableStateOf<Load<List<WorkflowRun>>>(Load.Idle) }
    var filter by remember { mutableIntStateOf(0) } // 0 全部 1 进行中 2 失败 3 成功
    var limit by remember { mutableIntStateOf(40) }
    var detail by remember { mutableStateOf<WorkflowRun?>(null) }

    fun reload(force: Boolean) {
        if (!force) OpsCache.fresh(OpsCache.runs)?.let { runs = Load.Ready(it); return }
        scope.launch {
            runs = Load.Loading
            val repos = runCatching { state.ensureRepos() }.getOrElse { emptyList() }.filter { !it.archived }.map { it.fullName }
            val list = runCatching { runsAcross(state.api(), repos, 10) }
                .getOrElse { runs = Load.Failed(it.message ?: "读取失败"); return@launch }
            OpsCache.runs = System.currentTimeMillis() to list
            runs = Load.Ready(list)
        }
    }

    LaunchedEffect(state.token, state.org) { reload(false) }

    val all = (runs as? Load.Ready<*>)?.data as? List<WorkflowRun> ?: emptyList()
    val repoFilter = state.opsRepo
    val scoped = all.filter { repoFilter == null || it.repo == repoFilter }
    val filtered = scoped.filter {
        when (filter) {
            1 -> it.active
            2 -> it.failed
            3 -> it.status == "completed" && it.conclusion == "success"
            else -> true
        }
    }
    val shown = filtered.take(limit)

    GlassEntrance(delayMillis = 90) {
        GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
            CardHeader(
                title = "最近运行",
                subtitle = "逐仓最近 10 条 · ${filtered.size} 条",
                busy = runs is Load.Loading,
                actions = { GlassIconButton(onClick = { reload(true) }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp) }
            )
            SpacerH(8.dp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("全部", "进行中", "失败", "成功").forEachIndexed { i, label ->
                    GlassChip(backdrop = backdrop, selected = filter == i, label = label, onClick = { filter = i; limit = 40 })
                }
            }
            SpacerH(4.dp)
            when (val l = runs) {
                is Load.Failed -> ErrorLine(l.message) { reload(true) }
                is Load.Loading -> LoadLine("汇总 ${state.org} 各仓库的运行…")
                is Load.Ready -> if (shown.isEmpty()) EmptyHint("没有符合条件的运行") else shown.forEachIndexed { index, run ->
                    val v = statusVisual(run.status, run.conclusion)
                    ListRow(
                        title = run.displayTitle.ifBlank { run.workflowName },
                        subtitle = "${run.repo.substringAfter('/')} · ${run.workflowName} · ${relativeTime(run.updatedAt)} · ${v.label}",
                        icon = v.icon, iconTint = v.tint,
                        onClick = { detail = run }
                    )
                    if (index < shown.size - 1) Divider()
                }
                else -> LoadLine()
            }
            if (filtered.size > shown.size) {
                SpacerH(8.dp)
                GlassButton(onClick = { limit += 40 }, backdrop = backdrop, height = 40.dp, modifier = Modifier.fillMaxWidth()) {
                    Text("加载更多（还有 ${filtered.size - shown.size} 条）", style = MaterialTheme.typography.labelLarge, color = OnBackground())
                }
            }
        }
    }

    detail?.let { run ->
        RunDetailSheet(state = state, run = run, onDismiss = { detail = null }, onChanged = { reload(true) })
    }
}

@Composable
private fun RunDetailSheet(state: AppState, run: WorkflowRun, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backdrop = LocalBackdrop.current
    val actions = remember { ActionsRepository(state.api()) }
    var live by remember { mutableStateOf(run) }
    var jobs by remember(run.id) { mutableStateOf<Load<List<Job>>>(Load.Idle) }
    var logJob by remember { mutableStateOf<Long?>(null) }
    var log by remember { mutableStateOf<String?>(null) }
    var logLoading by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        runCatching { actions.run(run.repo, run.id) }.getOrNull()?.let { live = it }
        jobs = runCatching { actions.jobs(run.repo, run.id) }.fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "读取作业失败") })
    }

    LaunchedEffect(run.id) {
        refresh()
        while (live.active) {
            delay(15_000)
            refresh()
        }
    }

    GlassSheet(
        visible = true, onDismiss = onDismiss,
        title = live.workflowName,
        subtitle = "${live.repo} · ${live.branch} · ${live.event} · 第 ${live.runAttempt} 次 · 发起 ${live.actor} · 更新 ${relativeTime(live.updatedAt)}",
        actions = {
            GlassButton(onClick = { openUrl(context, live.htmlUrl) }, backdrop = backdrop, height = 46.dp, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                SpacerW(6.dp); Text("GitHub", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
            }
            if (!live.active) {
                GlassButton(onClick = { confirm = "rerun" }, backdrop = backdrop, enabled = !busy, height = 46.dp, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Replay, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    SpacerW(6.dp); Text("重跑", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
                }
                if (live.failed) {
                    GlassButton(onClick = { confirm = "rerun-failed" }, backdrop = backdrop, enabled = !busy, height = 46.dp, modifier = Modifier.weight(1f), tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                        Text("重跑失败作业", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1)
                    }
                }
            } else {
                GlassButton(onClick = { confirm = "cancel" }, backdrop = backdrop, enabled = !busy, height = 46.dp, modifier = Modifier.weight(1f), tint = MaterialTheme.colorScheme.error, fill = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)) {
                    Icon(Icons.Outlined.Cancel, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                    SpacerW(6.dp); Text("取消运行", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    ) {
        val v = statusVisual(live.status, live.conclusion)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Icon(v.icon, contentDescription = null, tint = v.tint, modifier = Modifier.size(20.dp))
            SpacerW(8.dp)
            Text(v.label, style = MaterialTheme.typography.labelLarge, color = v.tint)
            SpacerW(10.dp)
            Text(live.displayTitle, style = MaterialTheme.typography.titleMedium, color = OnBackground())
        }
        MessageLine(message, isError = message?.startsWith("失败") == true)
        SectionTitle("作业与步骤")
        when (val l = jobs) {
            is Load.Idle, is Load.Loading -> LoadLine("读取作业…")
            is Load.Failed -> ErrorLine(l.message)
            is Load.Ready -> l.data.forEach { job ->
                val jv = statusVisual(job.status, job.conclusion)
                Column(Modifier.fillMaxWidth()) {
                    SpacerH(6.dp)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Icon(jv.icon, contentDescription = null, tint = jv.tint, modifier = Modifier.size(18.dp))
                        SpacerW(8.dp)
                        Text(job.name, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = OnBackground(), modifier = Modifier.weight(1f))
                        Text(jv.label, style = MaterialTheme.typography.labelMedium, color = jv.tint)
                    }
                    job.steps.forEach { step ->
                        val sv = statusVisual(step.status, step.conclusion)
                        Row(Modifier.fillMaxWidth().padding(start = 10.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Icon(sv.icon, contentDescription = null, tint = sv.tint, modifier = Modifier.size(14.dp))
                            SpacerW(8.dp)
                            Text(step.name, style = MaterialTheme.typography.bodySmall, color = if (step.conclusion == "failure") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        }
                    }
                    if (job.failed) {
                        GlassButton(onClick = {
                            logJob = job.id; log = null; logLoading = true
                            scope.launch {
                                log = runCatching { actions.jobLogTail(run.repo, job.id) }.getOrElse { "日志读取失败：${it.message}" }
                                logLoading = false
                            }
                        }, backdrop = backdrop, height = 40.dp) {
                            Icon(Icons.Outlined.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            SpacerW(6.dp); Text(if (logJob == job.id) "刷新日志尾部" else "查看日志尾部", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (logJob == job.id) {
                        when {
                            logLoading -> LoadLine("拉取日志…")
                            log != null -> Text(log.orEmpty(), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = OnBackground(), modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(max = 360.dp))
                        }
                    }
                    Divider(Modifier.padding(top = 8.dp))
                }
            }
        }
    }

    confirm?.let { action ->
        ConfirmDialog(
            title = when (action) { "rerun" -> "重跑整个运行？"; "rerun-failed" -> "只重跑失败的作业？"; else -> "取消这次运行？" },
            text = "${live.workflowName} · ${live.repo}\n${live.displayTitle}",
            confirmLabel = when (action) { "rerun" -> "重跑"; "rerun-failed" -> "重跑失败作业"; else -> "取消运行" },
            danger = action == "cancel", busy = busy,
            onDismiss = { if (!busy) confirm = null },
            onConfirm = {
                busy = true
                scope.launch {
                    val r = runCatching {
                        when (action) {
                            "rerun" -> actions.rerun(live.repo, live.id, false)
                            "rerun-failed" -> actions.rerun(live.repo, live.id, true)
                            else -> actions.cancel(live.repo, live.id)
                        }
                    }
                    busy = false; confirm = null
                    r.fold({
                        message = "已提交，几秒后刷新状态"
                        state.showToast("已发送")
                        delay(2500); refresh(); onChanged()
                    }, { message = "失败：${it.message}" })
                }
            }
        )
    }
}

