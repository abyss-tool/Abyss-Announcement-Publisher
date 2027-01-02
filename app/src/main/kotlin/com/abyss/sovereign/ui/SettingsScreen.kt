package com.abyss.sovereign.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
 * 设置页 —— 背景与玻璃 · 软件更新（单仓库补丁）· 令牌与组织 · 令牌指引 · 快捷入口。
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
        GlassEntrance(delayMillis = 0) {
            ScreenHeader("设置", "背景 · 令牌 · 软件更新")
        }
        GlassEntrance(delayMillis = 40) { BackgroundCard(state) }
        GlassEntrance(delayMillis = 80) { TokenCard(state) }
        GlassEntrance(delayMillis = 120) { UpdateCard(state) }
        GlassEntrance(delayMillis = 160) { TokenGuideCard() }
        GlassEntrance(delayMillis = 200) { LinksCard(state) }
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
        Text("背景与玻璃", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
        SpacerH(2.dp)
        Text("液态玻璃的折射与流光随背景自动调色", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        SpacerH(12.dp)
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
                    Text("移除图片", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        SpacerH(4.dp)
        Text(
            if (current is BackgroundStyle.Image) "已启用自定义背景 —— 玻璃的表面色 / 流光 / 折射强度已按背景主色与对比度自动调谐"
            else "选图片或点色卡即换背景；玻璃的折射、流光与色温会随背景实时变化",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )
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
    val hasSaved = remember { state.ready }

    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        Text("令牌与组织", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
        SpacerH(2.dp)
        Text(
            if (hasSaved) "已保存令牌（Keystore 加密）；输入新值即替换" else "尚未保存令牌",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline
        )
        SpacerH(10.dp)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassTextField(
                backdrop = backdrop,
                value = org,
                onValueChange = { org = it },
                modifier = Modifier.fillMaxWidth(),
                label = "组织（org login）",
                singleLine = true
            )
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
        }
        SpacerH(4.dp)
        Text("令牌仅存本机 Keystore（allowBackup=false 无云备份）；绝不写入日志 / 任何提交。泄露可随时在 GitHub 撤销。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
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
                height = 46.dp
            ) {
                if (testing) {
                    CircularProgressIndicator(modifier = Modifier.height(16.dp).width(16.dp), strokeWidth = 2.dp)
                    SpacerW(6.dp)
                }
                Text(if (testing) "测试中…" else "测试连接", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        if (state.ready) {
            SpacerH(6.dp)
            TextButton(onClick = {
                state.saveToken("")
                testResult = "已清除令牌"
            }) { Text("清除已保存的令牌", color = MaterialTheme.colorScheme.error) }
        }
        testResult?.let {
            SpacerH(8.dp)
            Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("软件更新", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
                Text("单仓库补丁更新 · ${SelfUpdate.UPDATE_REPO}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            Text("本机 v${installed.versionName}（${installed.versionCode}）", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.outline)
        }
        SpacerH(10.dp)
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
                    Text("启动时已自动静默检查；失败不打扰", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
                is UpdateUiState.UpToDate -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    SpacerW(8.dp)
                    Text("已是最新（v${installed.versionName}）", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyMedium)
                }
                is UpdateUiState.Available -> {
                    val m = s.manifest
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            SpacerW(8.dp)
                            Text("新版本 v${m.versionName}（${m.versionCode}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
                        }
                        m.notes?.let { notes -> SpacerH(6.dp); Text(notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        SpacerH(10.dp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (s.viaPatch && m.patch != null) {
                                GlassButton(onClick = { downloadPatch(m) }, backdrop = backdrop, height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                                    Text("增量更新（${SelfUpdate.mb(m.patch.sizeBytes)}）", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                }
                                GlassButton(onClick = { downloadFull(m) }, backdrop = backdrop, height = 46.dp) {
                                    Text("完整包 ${SelfUpdate.mb(m.download.sizeBytes)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                                }
                            } else {
                                GlassButton(onClick = { downloadFull(m) }, backdrop = backdrop, height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                                    Text("下载完整包（${SelfUpdate.mb(m.download.sizeBytes)}）", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                }
                                GlassButton(onClick = { check() }, backdrop = backdrop, height = 46.dp) {
                                    Text("重新检查", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                        if (!s.viaPatch) {
                            SpacerH(4.dp)
                            Text("本机版本与补丁基底不匹配 —— 增量仅对上一版本可用，已自动回退全量。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
                is UpdateUiState.Downloading -> {
                    val fraction = if (s.total > 0) (s.bytes.toFloat() / s.total).coerceIn(0f, 1f) else 0f
                    Column {
                        Text(
                            if (s.viaPatch) "下载补丁… ${SelfUpdate.mb(s.bytes)} / ${SelfUpdate.mb(s.total)}" else "下载完整包… ${SelfUpdate.mb(s.bytes)} / ${SelfUpdate.mb(s.total)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onBackground
                        )
                        SpacerH(8.dp)
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(8.dp), color = MaterialTheme.colorScheme.primary)
                        SpacerH(6.dp)
                        Text("SHA-256 终局对账。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    }
                }
                is UpdateUiState.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                    SpacerW(10.dp)
                    Text(s.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
                }
                is UpdateUiState.Ready -> Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Build, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        SpacerW(8.dp)
                        Text("产物就绪（${SelfUpdate.mb(s.apk.length())}）· SHA-256 已对账", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
                    }
                    SpacerH(10.dp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(onClick = { install(s.apk) }, backdrop = backdrop, height = 46.dp, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)) {
                            Text("立即安装", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                        GlassButton(onClick = { check() }, backdrop = backdrop, height = 46.dp) {
                            Text("重新检查", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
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
                        Text("重试", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

// ── 令牌指引 ───────────────────────────────────────────────────────────────

@Composable
private fun TokenGuideCard() {
    val backdrop = LocalBackdrop.current
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        Text("令牌需要哪些权限", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
        SpacerH(6.dp)
        Text(
            "Classic（ghp_ 开头）—— 完整体验所需 scope：\n" +
                "  repo（仓库读写：提交公告 / 合并 / Issue）\n" +
                "  workflow（触发 / 重跑工作流，读取运行日志）\n" +
                "  admin:org（成员 / 组织 Secrets 名单；不需要可不勾）\n" +
                "  说明：Read-only 的 public_repo 不够 —— 任何写操作都会 403。\n\n" +
                "Fine-grained（github_pat_ 开头）：\n" +
                "  Organization permissions：Actions Read & write · Members Read（可选）\n" +
                "  Repository access：All repositories（或至少勾选 abyss-tool/Abyss-Announcements、Abyss-Tools、Abyss-Modules、Abyss-Feedback）\n" +
                "  Permissions：Contents Read & write · Issues Read & write · Pull requests Read & write · Workflows Read & write · Metadata Read-only",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ── 快捷入口 ───────────────────────────────────────────────────────────────

@Composable
private fun LinksCard(state: AppState) {
    val backdrop = LocalBackdrop.current
    GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
        Text("快捷入口", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
        SpacerH(6.dp)
        LinkRow(backdrop = backdrop, label = "创建 Token（classic）", url = "https://github.com/settings/tokens/new?scopes=repo,workflow")
        LinkRow(backdrop = backdrop, label = "创建 Token（fine-grained）", url = "https://github.com/settings/personal-access-tokens/new")
        LinkRow(backdrop = backdrop, label = "组织 ${state.org}", url = "https://github.com/${state.org}")
        LinkRow(backdrop = backdrop, label = "Abyss Sovereign 仓库", url = "https://github.com/${SelfUpdate.UPDATE_REPO}")
        LinkRow(backdrop = backdrop, label = "Sovereign Releases（自更新产物）", url = "https://github.com/${SelfUpdate.UPDATE_REPO}/releases")
        LinkRow(backdrop = backdrop, label = "Sovereign version.json", url = SelfUpdate.MANIFEST_URL)
        LinkRow(backdrop = backdrop, label = "作者公告内容仓", url = "https://github.com/${SovereignPrefs.DEFAULT_ANNOUNCEMENTS_REPO}")
        LinkRow(backdrop = backdrop, label = "用户反馈仓", url = "https://github.com/${SovereignPrefs.DEFAULT_FEEDBACK_REPO}")
        LinkRow(backdrop = backdrop, label = "发布通道（version.json）", url = "https://github.com/${SovereignPrefs.DEFAULT_RELEASE_REPO}/blob/main/version.json")
    }
}

@Composable
private fun LinkRow(backdrop: com.kyant.backdrop.backdrops.LayerBackdrop, label: String, url: String) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        GlassIconButton(
            onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
            backdrop = backdrop,
            icon = Icons.Outlined.OpenInNew,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.primary,
            size = 36.dp
        )
    }
}
