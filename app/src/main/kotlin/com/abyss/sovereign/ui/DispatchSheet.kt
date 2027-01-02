package com.abyss.sovereign.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.OpenInNew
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
import com.abyss.sovereign.OpsTab
import com.abyss.sovereign.Screen
import com.abyss.sovereign.data.ActionsRepository
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.data.WorkflowMeta
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.launch

/**
 * 通用「触发工作流」玻璃浮层：选仓库（选择器）→ 选可手动触发的工作流 → 填 ref 与动态输入 → 确认 → 只发一次。
 * 输入表单按工作流 YAML 的 workflow_dispatch.inputs 渲染（choice → 分段条；boolean → 分段条；其余 → 文本框）。
 */
@Composable
fun DispatchSheet(state: AppState, onDismiss: () -> Unit, presetRepo: String? = null) {
    val backdrop = LocalBackdrop.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val repos = remember(state.repos) { state.repos.orEmpty().filter { !it.archived }.sortedBy { it.name } }
    var repo by remember { mutableStateOf(presetRepo ?: state.opsRepo ?: SovereignPrefs.DEFAULT_TOOLS_REPO) }
    var showRepoPicker by remember { mutableStateOf(false) }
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
    LaunchedEffect(selected) { inputs = selected?.inputs?.associate { it.name to it.default } ?: emptyMap() }

    GlassSheet(
        visible = true, onDismiss = { if (!submitting) onDismiss() },
        title = "触发工作流", subtitle = "workflow_dispatch · 变更只发送一次",
        actions = {
            val wf = selected
            val missing = wf?.inputs?.filter { it.required && (inputs[it.name] ?: "").isBlank() } ?: emptyList()
            GlassButton(onClick = { openUrl(context, "https://github.com/$repo/actions") }, backdrop = backdrop, height = 46.dp, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                SpacerW(6.dp); Text("Actions 页", color = OnBackground(), style = MaterialTheme.typography.labelLarge)
            }
            GlassButton(
                onClick = { confirming = true }, backdrop = backdrop, modifier = Modifier.weight(2f), height = 46.dp,
                enabled = wf != null && !submitting && ref.isNotBlank() && missing.isEmpty(),
                tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            ) {
                Icon(Icons.Outlined.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                SpacerW(6.dp)
                Text(if (submitting) "触发中…" else "触发「${wf?.workflow?.name ?: ""}」", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    ) {
        GlassSelectField(backdrop = backdrop, label = "仓库", value = repo, onClick = { showRepoPicker = true })
        SectionTitle("工作流")
        when (val l = workflows) {
            is Load.Idle, is Load.Loading -> LoadLine("读取工作流…")
            is Load.Failed -> ErrorLine(l.message)
            is Load.Ready -> {
                if (l.data.isEmpty()) EmptyHint("该仓库没有工作流")
                l.data.forEach { wf ->
                    val on = selected == wf
                    ListRow(
                        title = wf.workflow.name,
                        subtitle = if (wf.dispatchable) "可手动触发" + (if (wf.inputs.isNotEmpty()) " · ${wf.inputs.size} 个输入" else "") else "仅自动触发",
                        icon = if (wf.dispatchable) Icons.Outlined.Bolt else Icons.Outlined.OpenInNew,
                        iconTint = if (wf.dispatchable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        dim = !wf.dispatchable || on,
                        onClick = { if (wf.dispatchable) selected = if (on) null else wf }
                    )
                    Divider()
                }
            }
        }
        val wf = selected
        if (wf != null) {
            SectionTitle("参数")
            BareTextField(value = ref, onValueChange = { ref = it.trim() }, label = "ref（分支 / 标签 / 提交）", singleLine = true)
            wf.inputs.forEach { input ->
                when {
                    input.isChoice -> Column {
                        Text(input.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = OnBackground())
                        if (input.description.isNotBlank()) HintText(input.description)
                        SpacerH(6.dp)
                        GlassSegmentBar(backdrop = backdrop, options = input.options, selected = input.options.indexOf(inputs[input.name] ?: input.default).coerceAtLeast(0), onSelect = { inputs = inputs + (input.name to input.options[it]) })
                    }
                    input.isBoolean -> Column {
                        Text(input.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = OnBackground())
                        SpacerH(6.dp)
                        GlassSegmentBar(backdrop = backdrop, options = listOf("是", "否"), selected = if ((inputs[input.name] ?: input.default) == "false") 1 else 0, onSelect = { inputs = inputs + (input.name to if (it == 0) "true" else "false") })
                    }
                    else -> BareTextField(
                        value = inputs[input.name] ?: "",
                        onValueChange = { inputs = inputs + (input.name to it) },
                        label = input.name + if (input.required) " *" else "",
                        supporting = input.description.takeIf { it.isNotBlank() },
                        singleLine = true
                    )
                }
            }
            val missing = wf.inputs.filter { it.required && (inputs[it.name] ?: "").isBlank() }
            if (missing.isNotEmpty()) HintText("必填项未填：${missing.joinToString { it.name }}")
        }
        MessageLine(error, isError = true)
    }

    PickerSheet(
        visible = showRepoPicker, title = "选择仓库",
        items = repos, itemTitle = { it.fullName }, itemSubtitle = { it.description.take(60) },
        selectedItem = repos.firstOrNull { it.fullName == repo },
        onPick = { repo = it.fullName }, onDismiss = { showRepoPicker = false }
    )

    if (confirming && selected != null) {
        val wf = selected!!
        ConfirmDialog(
            title = "触发「${wf.workflow.name}」？",
            text = buildString {
                append(repo).append(" @ ").append(ref).append('\n')
                wf.inputs.forEach { append("  ").append(it.name).append(" = ").append(inputs[it.name] ?: it.default.ifBlank { "（空）" }).append('\n') }
            },
            confirmLabel = "触发", busy = submitting,
            onDismiss = { if (!submitting) confirming = false },
            onConfirm = {
                submitting = true; error = null
                scope.launch {
                    val r = runCatching { ActionsRepository(state.api()).dispatch(repo, wf.workflow.fileName, ref, inputs) }
                    submitting = false; confirming = false
                    r.fold({
                        OpsCache.runs = null
                        state.showToast("已触发：${wf.workflow.name}")
                        state.opsRepo = repo; state.opsTab = OpsTab.Runs; state.screen = Screen.Ops
                        onDismiss()
                    }, { error = "触发失败：${it.message}" })
                }
            }
        )
    }
}

