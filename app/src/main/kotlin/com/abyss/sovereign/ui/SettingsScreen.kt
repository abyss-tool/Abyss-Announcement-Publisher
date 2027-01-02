package com.abyss.sovereign.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.AppState
import com.abyss.sovereign.data.BackgroundStore
import com.abyss.sovereign.data.DiagnosticsRepository
import com.abyss.sovereign.data.SelfUpdate
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.ui.glass.BackgroundStyle
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassEntrance
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.GlassTextField
import com.abyss.sovereign.ui.glass.GradientPresets
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 设置页 —— 令牌与组织（组织可选）· 安全（启动锁定）· 权限体检 · 软件更新（单仓库补丁）· 背景与玻璃 · 快捷入口。
 */
@Composable
fun SettingsScreen(state: AppState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GlassEntrance(delayMillis = 0) { ScreenHeader("设置", "令牌 · 安全 · 体检 · 更新 · 背景") }
        GlassEntrance(delayMillis = 40) { TokenCard(state) }
        GlassEntrance(delayMillis = 80) { SecurityCard(state) }
        GlassEntrance(delayMillis = 120) { DiagnosticsCard(state) }
        GlassEntrance(delayMillis = 160) { UpdateCard(state) }
        GlassEntrance(delayMillis = 200) { BackgroundCard(state) }
        GlassEntrance(delayMillis = 240) { LinksCard(state) }
    }
}

// ── 令牌与组织 ─────────────────────────────────────────────────────────────

@Composable
private fun TokenCard(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var org by remember { mutableStateOf(state.org) }
    var token by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var orgs by remember { mutableStateOf<List<String>?>(null) }
    var showOrgPicker by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val hasSaved = remember { state.ready }

    // 已有令牌时顺手拉一次「这枚令牌能看到哪些组织」，供选择器使用（失败静默，仍可手填）
    LaunchedEffect(state.ready) {
        if (state.ready && orgs == null) orgs = runCatching { state.api().myOrgs() }.getOrNull()
    }

    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(
            title = "令牌与组织",
            subtitle = if (hasSaved) "已保存令牌（Keystore 加密）· 输入新值即替换" else "尚未保存令牌",
            actions = {
                GlassIconButton(onClick = { showGuide = true }, backdrop = backdrop, icon = Icons.Outlined.HelpOutline, contentDescription = "令牌需要哪些权限", size = 38.dp)
            }
        )
        SpacerH(10.dp)
        GlassSelectField(
            backdrop = backdrop,
            label = "组织",
            value = org,
            onClick = { showOrgPicker = true },
            supporting = "点开从这枚令牌可见的组织里选"
        )
        SpacerH(10.dp)
        GlassTextField(
            backdrop = backdrop,
            value = org,
            onValueChange = { org = it },
            modifier = Modifier.fillMaxWidth(),
            label = "或手动填写组织名（org login）",
            singleLine = true
        )
        SpacerH(10.dp)
        // 普通键盘（不触发安全键盘 —— 安全键盘禁粘贴）；遮蔽仅做视觉转换
        GlassTextField(
            backdrop = backdrop,
            value = token,
            onValueChange = { token = it; testResult = null },
            modifier = Modifier.fillMaxWidth(),
            label = if (hasSaved) "新的 GitHub 令牌（留空 = 沿用已保存）" else "GitHub 令牌（classic ghp_ / fine-grained 皆可）",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            trailing = {
                Row {
                    TextButton(onClick = {
                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                        if (pasted.isNotEmpty()) { token = pasted; testResult = null } else Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                    }) { Text("粘贴") }
                    TextButton(onClick = { showToken = !showToken }) { Text(if (showToken) "隐藏" else "显示") }
                }
            }
        )
        SpacerH(6.dp)
        HintText("令牌仅存本机 Keystore（allowBackup=false，无云备份）；绝不写入日志或任何提交。泄露可随时在 GitHub 撤销。")
        SpacerH(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(
                onClick = {
                    val o = org.trim()
                    if (o.isBlank()) { Toast.makeText(context, "组织不能为空", Toast.LENGTH_SHORT).show(); return@GlassButton }
                    SovereignPrefs.saveOrg(context, o)
                    state.org = o
                    if (token.isNotBlank()) state.saveToken(token)
                    token = ""
                    state.repos = null
                    state.showToast("已保存")
                },
                backdrop = backdrop,
                enabled = org.isNotBlank(),
                modifier = Modifier.weight(1f),
                height = 46.dp,
                tint = MaterialTheme.colorScheme.primary,
                fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            ) {
                Text("保存", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
            GlassButton(
                onClick = {
                    if (!state.ready && token.isBlank()) {
                        testResult = "请先填入令牌并保存"
                    } else {
                        testing = true
                        testResult = null
                        scope.launch {
                            val api = com.abyss.sovereign.data.GitHubClient(token.trim().ifBlank { state.token })
                            testResult = runCatching { api.identity() }
                                .fold(
                                    { id -> state.identity = id; "✅ @${id.login}" + (if (id.scopes.isEmpty()) " · fine-grained 令牌" else " · scope：" + id.scopes.joinToString(" ")) + " · 配额 ${id.rateRemaining}/${id.rateLimit}" },
                                    { "❌ ${it.message}" }
                                )
                            testing = false
                        }
                    }
                },
                backdrop = backdrop,
                enabled = !testing,
                modifier = Modifier.weight(1f),
                height = 46.dp
            ) {
                if (testing) {
                    CircularProgressIndicator(modifier = Modifier.height(16.dp).width(16.dp), strokeWidth = 2.dp)
                    SpacerW(6.dp)
                }
                Text(if (testing) "测试中…" else "测试连接", style = MaterialTheme.typography.labelLarge, color = OnBackground())
            }
        }
        if (state.ready) {
            SpacerH(8.dp)
            GlassButton(
                onClick = { confirmClear = true },
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth(),
                height = 42.dp,
                tint = MaterialTheme.colorScheme.error,
                fill = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
            ) {
                Text("清除已保存的令牌", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
            }
        }
        testResult?.let {
            SpacerH(8.dp)
            Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = OnBackground())
        }
    }

    PickerSheet(
        visible = showOrgPicker,
        title = "选择组织",
        items = (orgs ?: emptyList()).ifEmpty { listOf(state.org) }.distinct(),
        itemTitle = { it },
        selectedItem = org,
        onPick = { org = it },
        onDismiss = { showOrgPicker = false }
    )

    GlassSheet(
        visible = showGuide,
        onDismiss = { showGuide = false },
        title = "令牌需要哪些权限",
        subtitle = "Classic 与 Fine-grained 两套写法"
    ) {
        SectionTitle("Classic（ghp_ 开头）")
        HintText("repo（仓库读写：提交公告 / 更新日志 / 合并 / Issue）")
        HintText("workflow（触发 / 重跑工作流，读取运行日志）")
        HintText("admin:org（成员 / 组织 Secrets 名单；不需要可不勾）")
        HintText("只读的 public_repo 不够 —— 任何写操作都会 403。")
        SectionTitle("Fine-grained（github_pat_ 开头）")
        HintText("Organization permissions：Actions Read & write · Members Read（可选）")
        HintText("Repository access：All repositories（或至少勾选 Abyss-Announcements、Abyss-Tools、Abyss-Modules、Abyss-Feedback）")
        HintText("Permissions：Contents Read & write · Issues Read & write · Pull requests Read & write · Workflows Read & write · Metadata Read-only")
        HintText("拿不准就先「保存」再到「权限体检」逐项看哪些能通。")
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "清除已保存的令牌？",
            text = "会从本机 Keystore 删除令牌；公告 / 运维 / 发布功能在下一次填入新令牌前都不可用。",
            confirmLabel = "清除", danger = true, busy = false,
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                state.saveToken("")
                testResult = "已清除令牌"
            }
        )
    }
}

// ── 安全：启动锁定 ─────────────────────────────────────────────────────────

@Composable
private fun SecurityCard(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    var locked by remember { mutableStateOf(SovereignPrefs.appLock(context)) }
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(title = "安全 · 启动锁定", subtitle = "开启后每次冷启动先验证设备锁屏凭据（指纹 / 图案 / 密码）")
        SpacerH(10.dp)
        GlassSegmentBar(
            backdrop = backdrop,
            options = listOf("关闭", "开启"),
            selected = if (locked) 1 else 0,
            onSelect = { i ->
                locked = i == 1
                SovereignPrefs.saveAppLock(context, locked)
                state.showToast(if (locked) "下次启动将要求解锁" else "已关闭启动锁定")
            }
        )
        if (locked) {
            SpacerH(8.dp)
            HintText("依赖系统锁屏：设备没有设置锁屏时，这道门会直接放行。")
        }
    }
}

// ── 权限体检 ───────────────────────────────────────────────────────────────

@Composable
private fun DiagnosticsCard(state: AppState) {
    val backdrop = LocalBackdrop.current
    val scope = rememberCoroutineScope()
    var checks by remember { mutableStateOf<List<DiagnosticsRepository.Check>?>(null) }
    var running by remember { mutableStateOf(false) }
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(title = "权限体检", subtitle = "用只读调用探测这枚令牌在组织里实际能做什么", busy = running)
        SpacerH(6.dp)
        val list = checks
        if (list == null) {
            HintText("逐项检查：身份与配额 · 组织仓库 · 成员 / Secrets 名单 · Actions · 工作流 · 发布通道 · PR 搜索。")
        } else {
            val passed = list.count { it.ok }
            DataRow("结果", "$passed / ${list.size} 项通过")
            SpacerH(4.dp)
            list.forEach { c ->
                ListRow(
                    title = c.name,
                    subtitle = c.detail,
                    icon = if (c.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                    iconTint = if (c.ok) Color(0xFF2FA779) else MaterialTheme.colorScheme.error
                )
                Divider()
            }
        }
        SpacerH(8.dp)
        GlassButton(
            onClick = {
                running = true
                scope.launch {
                    checks = runCatching {
                        DiagnosticsRepository(state.api()).run(state.org, SovereignPrefs.DEFAULT_TOOLS_REPO, SovereignPrefs.DEFAULT_RELEASE_REPO)
                    }.getOrElse { listOf(DiagnosticsRepository.Check("体检中断", false, it.message ?: "未知错误")) }
                    running = false
                }
            },
            backdrop = backdrop,
            enabled = state.ready && !running,
            modifier = Modifier.fillMaxWidth(),
            height = 46.dp,
            tint = MaterialTheme.colorScheme.primary,
            fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        ) {
            if (running) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            else SpacerW(0.dp)
            Text(
                if (running) "体检中…" else if (checks == null) "开始体检" else "重新体检",
                color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold
            )
        }
    }
}

// ── 软件更新（单仓库补丁更新）─────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateCard(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installed = remember { SelfUpdate.installed(context) }
    val setState: (UpdateUiState) -> Unit = { state.updateState = it }
    val stateValue = state.updateState

    fun check() {
        setState(UpdateUiState.Checking)
        scope.launch {
            val current = SelfUpdate.installed(context)
            val next = silentCheck(UpdateUiState.Idle, current)
            setState(if (next == UpdateUiState.Idle) UpdateUiState.Failed("无法获取 version.json —— 检查网络；或更新通道尚未自举（main 上还没有 version.json）") else next)
        }
    }

    fun downloadPatch(manifest: SelfUpdate.Manifest) {
        val patch = manifest.patch ?: run { setState(UpdateUiState.Failed("清单无补丁资产")); return }
        SelfUpdate.cleanWorkDir(context)
        setState(UpdateUiState.Working("准备下载补丁…"))
        scope.launch {
            val patchFile = File(SelfUpdate.workDir(context), "patch.vcdiff")
            SelfUpdate.downloadToFile(patch.url, patchFile, patch.sizeBytes, patch.sha256) { b, t -> setState(UpdateUiState.Downloading(true, b, t)) }
                .onSuccess {
                    setState(UpdateUiState.Working("设备上合成新 APK（VCDIFF）…"))
                    val sourceApk = File(context.applicationInfo.sourceDir)
                    val out = File(SelfUpdate.workDir(context), "update.apk")
                    SelfUpdate.applyPatch(sourceApk, it, out, manifest.download.sizeBytes, manifest.download.sha256) { decoded ->
                        val percent = if (manifest.download.sizeBytes > 0) (decoded * 100 / manifest.download.sizeBytes).toInt() else 0
                        setState(UpdateUiState.Working("合成新 APK…$percent%"))
                    }.onSuccess { setState(UpdateUiState.Ready(it)) }
                        .onFailure { setState(UpdateUiState.Failed("补丁合成失败：${it.message}")) }
                }
                .onFailure { setState(UpdateUiState.Failed("补丁下载失败：${it.message}")) }
        }
    }

    fun downloadFull(manifest: SelfUpdate.Manifest) {
        SelfUpdate.cleanWorkDir(context)
        setState(UpdateUiState.Working("准备下载完整包…"))
        scope.launch {
            val out = File(SelfUpdate.workDir(context), "update.apk")
            SelfUpdate.downloadToFile(manifest.download.url, out, manifest.download.sizeBytes, manifest.download.sha256) { b, t -> setState(UpdateUiState.Downloading(false, b, t)) }
                .onSuccess { setState(UpdateUiState.Ready(it)) }
                .onFailure { setState(UpdateUiState.Failed("下载失败：${it.message}")) }
        }
    }

    fun install(apk: File) {
        val ok = SelfUpdate.installApk(context, apk)
        if (!ok) Toast.makeText(context, "请授予「未知来源应用」安装权限后，再点「立即安装」", Toast.LENGTH_LONG).show()
    }

    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(title = "软件更新", subtitle = "单仓库补丁更新 · ${SelfUpdate.UPDATE_REPO}")
        DataRow("本机版本", "v${installed.versionName}（${installed.versionCode}）", mono = true)
        SpacerH(8.dp)
        AnimatedContent(
            targetState = stateValue,
            transitionSpec = {
                (fadeIn(spring(stiffness = 420f)) + slideInVertically(spring(dampingRatio = 0.85f, stiffness = 380f)) { it / 12 }) togetherWith fadeOut(spring(stiffness = 420f))
            },
            label = "updateState"
        ) { s ->
            when (s) {
                is UpdateUiState.Idle, is UpdateUiState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassButton(onClick = { check() }, backdrop = backdrop, enabled = s !is UpdateUiState.Checking, height = 44.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                        if (s is UpdateUiState.Checking) {
                            CircularProgressIndicator(modifier = Modifier.height(16.dp).width(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Text("检查中…", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
                        } else {
                            Text("检查更新", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    SpacerW(10.dp)
                    HintText("启动时已自动静默检查；失败不打扰")
                }
                is UpdateUiState.UpToDate -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = Color(0xFF2FA779))
                    SpacerW(8.dp)
                    Text("已是最新（v${installed.versionName}）", color = OnBackground(), style = MaterialTheme.typography.bodyMedium)
                }
                is UpdateUiState.Available -> {
                    val m = s.manifest
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            SpacerW(8.dp)
                            Text("新版本 v${m.versionName}（${m.versionCode}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = OnBackground())
                        }
                        m.notes?.let { notes -> SpacerH(6.dp); Text(notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        SpacerH(10.dp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (s.viaPatch && m.patch != null) {
                                GlassButton(onClick = { downloadPatch(m) }, backdrop = backdrop, height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                                    Text("增量更新（${SelfUpdate.mb(m.patch.sizeBytes)}）", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                }
                                GlassButton(onClick = { downloadFull(m) }, backdrop = backdrop, height = 46.dp) {
                                    Text("完整包 ${SelfUpdate.mb(m.download.sizeBytes)}", style = MaterialTheme.typography.labelLarge, color = OnBackground())
                                }
                            } else {
                                GlassButton(onClick = { downloadFull(m) }, backdrop = backdrop, height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                                    Text("下载完整包（${SelfUpdate.mb(m.download.sizeBytes)}）", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                }
                                GlassButton(onClick = { check() }, backdrop = backdrop, height = 46.dp) {
                                    Text("重新检查", style = MaterialTheme.typography.labelLarge, color = OnBackground())
                                }
                            }
                        }
                        if (!s.viaPatch) {
                            SpacerH(4.dp)
                            HintText("本机版本与补丁基底不匹配 —— 增量仅对上一版本可用，已自动回退全量。")
                        }
                    }
                }
                is UpdateUiState.Downloading -> {
                    val fraction = if (s.total > 0) (s.bytes.toFloat() / s.total).coerceIn(0f, 1f) else 0f
                    Column {
                        Text(
                            if (s.viaPatch) "下载补丁… ${SelfUpdate.mb(s.bytes)} / ${SelfUpdate.mb(s.total)}" else "下载完整包… ${SelfUpdate.mb(s.bytes)} / ${SelfUpdate.mb(s.total)}",
                            style = MaterialTheme.typography.bodySmall, color = OnBackground()
                        )
                        SpacerH(8.dp)
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(8.dp), color = MaterialTheme.colorScheme.primary)
                        SpacerH(6.dp)
                        HintText("SHA-256 终局对账。")
                    }
                }
                is UpdateUiState.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                    SpacerW(10.dp)
                    Text(s.label, style = MaterialTheme.typography.bodyMedium, color = OnBackground())
                }
                is UpdateUiState.Ready -> Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Build, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        SpacerW(8.dp)
                        Text("产物就绪（${SelfUpdate.mb(s.apk.length())}）· SHA-256 已对账", style = MaterialTheme.typography.bodyMedium, color = OnBackground())
                    }
                    SpacerH(10.dp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(onClick = { install(s.apk) }, backdrop = backdrop, height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                            Text("立即安装", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                        GlassButton(onClick = { check() }, backdrop = backdrop, height = 46.dp) {
                            Text("重新检查", style = MaterialTheme.typography.labelLarge, color = OnBackground())
                        }
                    }
                }
                is UpdateUiState.Failed -> Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        SpacerW(8.dp)
                        Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    SpacerH(8.dp)
                    GlassButton(onClick = { check() }, backdrop = backdrop, height = 44.dp) {
                        Text("重试", style = MaterialTheme.typography.labelLarge, color = OnBackground())
                    }
                }
            }
        }
    }
}

// ── 背景与玻璃 ─────────────────────────────────────────────────────────────

@Composable
private fun BackgroundCard(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf(state.bgStyle) }
    var importing by remember { mutableStateOf(false) }

    fun pick(style: BackgroundStyle) {
        current = style
        state.bgStyle = style
        SovereignPrefs.saveBackgroundStyle(context, style.key)
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { BackgroundStore.saveImage(context, uri) }
            importing = false
            if (ok) pick(BackgroundStyle.Image) else Toast.makeText(context, "图片导入失败 —— 换一张试试", Toast.LENGTH_SHORT).show()
        }
    }

    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(title = "背景与玻璃", subtitle = "液态玻璃的折射与流光随背景自动调色")
        SpacerH(10.dp)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            GradientPresets.all.forEach { preset ->
                val selected = when (val c = current) {
                    is BackgroundStyle.Preset -> c.presetKey == preset.key
                    BackgroundStyle.Abyss -> preset.key == GradientPresets.Abyss.key
                    BackgroundStyle.Image -> false
                }
                val targetStyle = if (preset.key == GradientPresets.Abyss.key) BackgroundStyle.Abyss else BackgroundStyle.Preset(preset.key)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(preset.blobsLight[0], preset.blobsLight[1], preset.blobsLight[2])))
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                shape = CircleShape
                            )
                            .clickable(enabled = true) { pick(targetStyle) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = "已选" + preset.label, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                    SpacerH(4.dp)
                    Text(preset.label, style = MaterialTheme.typography.labelSmall, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                }
            }
        }
        SpacerH(12.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(
                onClick = { imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                backdrop = backdrop,
                enabled = !importing,
                height = 44.dp,
                tint = MaterialTheme.colorScheme.primary,
                fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            ) {
                if (importing) CircularProgressIndicator(modifier = Modifier.height(16.dp).width(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Text(if (importing) "导入中…" else "从相册选背景图", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
            if (current is BackgroundStyle.Image) {
                GlassButton(onClick = { BackgroundStore.clear(context); pick(BackgroundStyle.Abyss) }, backdrop = backdrop, height = 44.dp) {
                    Text("移除图片", style = MaterialTheme.typography.labelLarge, color = OnBackground())
                }
            }
        }
        SpacerH(6.dp)
        HintText(
            if (current is BackgroundStyle.Image) "已启用自定义背景 —— 玻璃的表面色 / 流光 / 折射强度已按背景主色与对比度自动调谐"
            else "选图片或点色卡即换背景；玻璃的折射、流光与色温会随背景实时变化"
        )
    }
}

// ── 快捷入口 ───────────────────────────────────────────────────────────────

@Composable
private fun LinksCard(state: AppState) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        CardHeader(title = "快捷入口", subtitle = "令牌 · 组织 · 仓库 · 发布通道")
        SpacerH(4.dp)
        val links = listOf(
            "创建 Token（classic）" to "https://github.com/settings/tokens/new?scopes=repo,workflow",
            "创建 Token（fine-grained）" to "https://github.com/settings/personal-access-tokens/new",
            "组织 ${state.org}" to "https://github.com/${state.org}",
            "Abyss Sovereign 仓库" to "https://github.com/${SelfUpdate.UPDATE_REPO}",
            "Sovereign Releases（自更新产物）" to "https://github.com/${SelfUpdate.UPDATE_REPO}/releases",
            "Sovereign version.json" to SelfUpdate.MANIFEST_URL,
            "作者公告内容仓" to "https://github.com/${SovereignPrefs.DEFAULT_ANNOUNCEMENTS_REPO}",
            "用户反馈仓" to "https://github.com/${SovereignPrefs.DEFAULT_FEEDBACK_REPO}",
            "发布通道（version.json）" to "https://github.com/${SovereignPrefs.DEFAULT_RELEASE_REPO}/blob/main/version.json"
        )
        links.forEachIndexed { index, (label, url) ->
            ListRow(title = label, icon = Icons.Outlined.OpenInNew, onClick = { openUrl(context, url) })
            if (index < links.size - 1) Divider()
        }
    }
}
