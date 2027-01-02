package com.abyss.sovereign.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.abyss.sovereign.OpsTab
import com.abyss.sovereign.Screen
import com.abyss.sovereign.data.ActionsRepository
import com.abyss.sovereign.data.WorkflowMeta
import kotlinx.coroutines.launch

/**
 * 通用「触发工作流」弹层：选仓库 → 选可手动触发的工作流 → 填 ref 与动态输入 → 确认 → 只发一次。
 * 输入表单直接按工作流 YAML 的 workflow_dispatch.inputs 渲染（choice → 芯片；boolean → 真/假；其余 → 文本框）。
 * 弹层是独立窗口，内部全部使用 Material 3 原生组件。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DispatchSheet(state: AppState, onDismiss: () -> Unit, presetRepo: String? = null) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val repos = remember(state.repos) { state.repos.orEmpty().filter { !it.archived }.sortedBy { it.name } }
    var repo by remember { mutableStateOf(presetRepo ?: state.opsRepo ?: repos.firstOrNull()?.fullName ?: "abyss-tool/Abyss-Tools") }
    var workflows by remember { mutableStateOf<Load<List<WorkflowMeta>>>(Load.Idle) }
    var selected by remember { mutableStateOf<WorkflowMeta?>(null) }
    var ref by remember { mutableStateOf("main") }
    var inputs by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var confirming by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(repo) {
        workflows = Load.Loading
        selected = null
        workflows = runCatching { ActionsRepository(state.api()).workflows(repo) }
            .fold({ list ->
                ref = repos.firstOrNull { it.fullName == repo }?.defaultBranch ?: "main"
                Load.Ready(list.sortedWith(compareByDescending<WorkflowMeta> { it.dispatchable }.thenBy { it.workflow.name }))
            }, { Load.Failed(it.message ?: "读取工作流失败") })
    }
    LaunchedEffect(selected) {
        inputs = selected?.inputs?.associate { it.name to it.default } ?: emptyMap()
    }

    ModalBottomSheet(
        onDismissRequest = { if (!submitting) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SheetTitle("触发工作流")
            HintText("workflow_dispatch · 变更只发送一次；成功后跳到该仓运行列表")

            SheetTitle("仓库")
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repos.forEach { r -> M3Chip(selected = repo == r.fullName, label = r.name, onClick = { repo = r.fullName }) }
            }

            SheetTitle("工作流")
            when (val l = workflows) {
                is Load.Loading, is Load.Idle -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("读取中…", style = MaterialTheme.typography.bodySmall)
                }
                is Load.Failed -> Text(l.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                is Load.Ready -> {
                    if (l.data.isEmpty()) Text("该仓库没有工作流", style = MaterialTheme.typography.bodySmall)
                    l.data.forEach { wf ->
                        val on = selected == wf
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (wf.dispatchable) {
                                Icon(Icons.Outlined.Bolt, contentDescription = "可手动触发", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                            }
                            M3Chip(
                                selected = on,
                                enabled = wf.dispatchable,
                                label = wf.workflow.name + if (!wf.dispatchable) "（仅自动触发）" else "",
                                onClick = { selected = if (on) null else wf },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            val wf = selected
            if (wf != null) {
                SheetTitle("参数")
                OutlinedTextField(
                    value = ref,
                    onValueChange = { ref = it.trim() },
                    label = { Text("ref（分支 / 标签 / 提交）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                wf.inputs.forEach { input ->
                    when {
                        input.isChoice -> {
                            Column {
                                Text(input.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                if (input.description.isNotBlank()) Text(input.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                Spacer(Modifier.height(6.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    input.options.forEach { opt ->
                                        M3Chip(selected = (inputs[input.name] ?: input.default) == opt, label = opt, onClick = { inputs = inputs + (input.name to opt) })
                                    }
                                }
                            }
                        }
                        input.isBoolean -> {
                            Column {
                                Text(input.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("true", "false").forEach { v ->
                                        M3Chip(selected = (inputs[input.name] ?: input.default) == v, label = if (v == "true") "是" else "否", onClick = { inputs = inputs + (input.name to v) })
                                    }
                                }
                            }
                        }
                        else -> OutlinedTextField(
                            value = inputs[input.name] ?: "",
                            onValueChange = { inputs = inputs + (input.name to it) },
                            label = { Text(input.name + if (input.required) " *" else "") },
                            supportingText = if (input.description.isNotBlank()) ({ Text(input.description) }) else null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                val missing = wf.inputs.filter { it.required && (inputs[it.name] ?: "").isBlank() }
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Button(
                    onClick = { confirming = true },
                    enabled = !submitting && ref.isNotBlank() && missing.isEmpty(),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    if (submitting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (submitting) "触发中…" else "确认触发「${wf.workflow.name}」")
                }
                if (missing.isNotEmpty()) Text("必填项未填：${missing.joinToString { it.name }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            TextButton(onClick = { openUrl(context, "https://github.com/$repo/actions") }) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("在 GitHub 打开 Actions")
            }
        }
    }

    if (confirming && selected != null) {
        val wf = selected!!
        val lines = wf.inputs.map { "  ${it.name} = ${inputs[it.name] ?: it.default.ifBlank { "（空）" }}" }
        ConfirmDialog(
            title = "触发「${wf.workflow.name}」？",
            text = buildString {
                append(repo).append(" @ ").append(ref).append('\n')
                append("事件 workflow_dispatch")
                if (lines.isNotEmpty()) append('\n').append(lines.joinToString("\n"))
            },
            confirmLabel = "触发",
            busy = submitting,
            onDismiss = { if (!submitting) confirming = false },
            onConfirm = {
                submitting = true
                error = null
                scope.launch {
                    val r = runCatching {
                        ActionsRepository(state.api()).dispatch(repo, wf.workflow.fileName, ref, inputs)
                    }
                    submitting = false
                    confirming = false
                    r.fold(
                        onSuccess = {
                            OpsCache.runs = null
                            state.showToast("已触发：${wf.workflow.name}")
                            state.opsRepo = repo
                            state.opsTab = OpsTab.Runs
                            state.screen = Screen.Ops
                            onDismiss()
                        },
                        onFailure = { error = "触发失败：${it.message}" }
                    )
                }
            }
        )
    }
}

