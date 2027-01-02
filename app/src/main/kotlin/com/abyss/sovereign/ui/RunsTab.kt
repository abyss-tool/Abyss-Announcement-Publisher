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
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.abyss.sovereign.data.ActionsRepository
import com.abyss.sovereign.data.Job
import com.abyss.sovereign.data.WorkflowRun
import com.abyss.sovereign.data.relativeTime
import com.abyss.sovereign.data.runsAcross
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassDivider
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 运行页签：全组织最近的工作流运行（逐仓最近 10 条合并），按状态 / 仓库过滤；
 * 点开看作业与步骤，可就地查看失败日志尾部、重跑、重跑失败作业、取消。
 */
@Composable
fun RunsTab(state: AppState) {
    val backdrop = LocalBackdrop.current
    val scope = rememberCoroutineScope()
    var runs by remember { mutableStateOf<Load<List<WorkflowRun>>>(Load.Idle) }
    var filter by remember { mutableStateOf("all") }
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
            "active" -> it.active
            "failed" -> it.failed
            "success" -> it.status == "completed" && it.conclusion == "success"
            else -> true
        }
    }
    val shown = filtered.take(limit)

    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(
            title = "最近运行",
            subtitle = "逐仓最近 10 条 · 当前 ${filtered.size} 条" + (repoFilter?.let { " · $it" } ?: ""),
            busy = runs is Load.Loading,
            actions = { GlassIconButton(onClick = { reload(true) }, backdrop = backdrop, icon = Icons.Outlined.Sync, contentDescription = "刷新", size = 38.dp) }
        )
        SpacerH(8.dp)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("all" to "全部", "active" to "进行中", "failed" to "失败", "success" to "成功").forEach { (key, label) ->
                GlassChip(backdrop = backdrop, selected = filter == key, label = label, onClick = { filter = key; limit = 40 })
            }
        }
        SpacerH(6.dp)
        when (val l = runs) {
            is Load.Failed -> HintText(l.message)
            is Load.Loading -> HintText("汇总 ${state.org} 各仓库的运行…")
            is Load.Ready -> if (shown.isEmpty()) HintText("没有符合条件的运行") else shown.forEachIndexed { index, run ->
                val v = statusVisual(run.status, run.conclusion)
                ListRow(
                    icon = v.icon,
                    iconTint = v.tint,
                    title = run.displayTitle.ifBlank { run.workflowName },
                    subtitle = "${run.repo.substringAfter('/')} · ${run.workflowName} · ${run.event}",
                    mono = "${relativeTime(run.updatedAt)} · ${run.actor}" + (if (run.runAttempt > 1) " · 第 ${run.runAttempt} 次" else ""),
                    onClick = { detail = run }
                )
                if (index < shown.size - 1) GlassDivider()
            }
            else -> HintText("加载中…")
        }
        if (filtered.size > shown.size) {
            SpacerH(8.dp)
            GlassButton(onClick = { limit += 40 }, backdrop = backdrop, height = 38.dp, modifier = Modifier.fillMaxWidth()) {
                Text("加载更多（还有 ${filtered.size - shown.size} 条）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }

    detail?.let { run ->
        RunDetailSheet(state = state, run = run, onDismiss = { detail = null }, onChanged = { reload(true) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RunDetailSheet(state: AppState, run: WorkflowRun, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
        // 进行中的运行：弹层打开期间每 15 秒刷新，直到结束
        while (live.active) {
            delay(15_000)
            refresh()
        }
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
            val v = statusVisual(live.status, live.conclusion)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(v.icon, contentDescription = null, tint = v.tint, modifier = Modifier.size(22.dp))
                SpacerW(10.dp)
                Column(Modifier.weight(1f)) {
                    Text(live.workflowName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    HintText("${v.label} · ${live.repo} · ${live.branch} · ${live.event}")
                }
            }
            Text(live.displayTitle, style = MaterialTheme.typography.bodyMedium)
            HintText("run ${live.id} · 第 ${live.runAttempt} 次 · 发起 ${live.actor} · 创建 ${relativeTime(live.createdAt)} · 更新 ${relativeTime(live.updatedAt)}")
            HintText("head ${live.headSha.take(10)}")

            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { openUrl(context, live.htmlUrl) }) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    SpacerW(6.dp)
                    Text("GitHub")
                }
                if (!live.active) {
                    OutlinedButton(onClick = { confirm = "rerun" }, enabled = !busy) {
                        Icon(Icons.Outlined.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                        SpacerW(6.dp)
                        Text("重跑")
                    }
                    if (live.failed) {
                        OutlinedButton(onClick = { confirm = "rerun-failed" }, enabled = !busy) {
                            Icon(Icons.Outlined.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                            SpacerW(6.dp)
                            Text("重跑失败作业")
                        }
                    }
                } else {
                    OutlinedButton(onClick = { confirm = "cancel" }, enabled = !busy) {
                        Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                        SpacerW(6.dp)
                        Text("取消运行")
                    }
                }
            }

            SheetTitle("作业与步骤")
            when (val l = jobs) {
                is Load.Idle, is Load.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    SpacerW(10.dp)
                    Text("读取中…", style = MaterialTheme.typography.bodySmall)
                }
                is Load.Failed -> Text(l.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                is Load.Ready -> l.data.forEach { job ->
                    val jv = statusVisual(job.status, job.conclusion)
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(jv.icon, contentDescription = null, tint = jv.tint, modifier = Modifier.size(18.dp))
                            SpacerW(8.dp)
                            Text(job.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(jv.label, style = MaterialTheme.typography.labelSmall, color = jv.tint)
                        }
                        job.steps.forEach { step ->
                            val sv = statusVisual(step.status, step.conclusion)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, top = 3.dp, bottom = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(sv.icon, contentDescription = null, tint = sv.tint, modifier = Modifier.size(14.dp))
                                SpacerW(8.dp)
                                Text(
                                    step.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (step.conclusion == "failure") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (job.failed) {
                            TextButton(onClick = {
                                logJob = job.id
                                log = null
                                logLoading = true
                                scope.launch {
                                    log = runCatching { actions.jobLogTail(run.repo, job.id) }
                                        .getOrElse { "日志读取失败：${it.message}" }
                                    logLoading = false
                                }
                            }) {
                                Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                SpacerW(6.dp)
                                Text(if (logJob == job.id) "刷新日志尾部" else "查看日志尾部")
                            }
                        }
                        if (logJob == job.id) {
                            when {
                                logLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    SpacerW(8.dp)
                                    Text("拉取日志…", style = MaterialTheme.typography.labelSmall)
                                }
                                log != null -> MonoBlock(log.orEmpty(), maxLines = 400)
                            }
                        }
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    }
                }
            }
        }
    }

    confirm?.let { action ->
        ConfirmDialog(
            title = when (action) {
                "rerun" -> "重跑整个运行？"
                "rerun-failed" -> "只重跑失败的作业？"
                else -> "取消这次运行？"
            },
            text = "${live.workflowName} · ${live.repo}\n${live.displayTitle}",
            confirmLabel = when (action) { "rerun" -> "重跑"; "rerun-failed" -> "重跑失败作业"; else -> "取消运行" },
            danger = action == "cancel",
            busy = busy,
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
                    busy = false
                    confirm = null
                    r.fold(
                        onSuccess = { message = "已提交（GitHub 会在几秒内刷新状态）"; state.showToast("已发送：$action"); delay(2500); refresh(); onChanged() },
                        onFailure = { message = "失败：${it.message}" }
                    )
                }
            }
        )
    }
}

