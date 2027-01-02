package com.abyss.sovereign.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassIconButton
import com.abyss.sovereign.ui.glass.LocalGlassClock
import com.abyss.sovereign.ui.glass.LocalGlassTuning
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.RoundedRectangle

/*
 * ═══════════════════════════════════════════════════════════════════════════
 *  Abyss Sovereign 界面语言（与 apex-Administrator 同一套液态玻璃语法）
 * ═══════════════════════════════════════════════════════════════════════════
 *  1. 玻璃面是「浮在壁纸上的一整块」：一屏只放少数几张大面（卡片 / 按钮 / 导航栏），
 *     不要把几十个小玻璃按钮堆在一屏 —— 每一面都是一层 RenderEffect，既卡又碎；
 *  2. 选择 / 过滤用「一条玻璃胶囊里的文字分段」或「选择器字段」，而不是一排玻璃芯片；
 *  3. 文字层级：页标题 headlineSmall · 卡片标题 titleMedium · 行标题 bodyMedium ·
 *     行副标题 bodySmall · 提示 bodySmall。列表行最多两行，行高 ≥ 10dp 内边距；
 *  4. 详情用窗口内的玻璃浮层（GlassOverlay）—— 同一窗口才能采样壁纸做折射；
 *     系统弹窗 / 底部弹层是独立窗口，采样不到壁纸，所以不用；
 *  5. 所有写操作经 ConfirmDialog（同样是玻璃面）确认后只发一次。
 */

/** 通用加载态。 */
sealed interface Load<out T> {
    data object Idle : Load<Nothing>
    data object Loading : Load<Nothing>
    data class Ready<T>(val data: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/** 当前屏幕的玻璃底材（AppRoot 提供）。 */
val LocalBackdrop = staticCompositionLocalOf<LayerBackdrop> {
    error("LayerBackdrop not provided")
}

// ── 全屏浮层宿主 ───────────────────────────────────────────────────────────
// 页面本身放在可滚动列里（高度无界），GlassSheet / ConfirmDialog 的 fillMaxSize 在那里会被压成 0 高。
// 所以所有浮层都投递到 AppRoot 的顶层 Box（有界、全屏）去渲染；浮层内容只是普通 composable，
// 读取的仍是调用处的状态。

private class OverlayEntry {
    val id = Any()
    var content by mutableStateOf<(@Composable BoxScope.() -> Unit)?>(null)
}

private class OverlayHost {
    val entries = mutableStateListOf<OverlayEntry>()
}

private val LocalOverlayHost = staticCompositionLocalOf<OverlayHost?> { null }

/** AppRoot 顶层调用一次：先渲染页面内容，再把所有投递来的浮层按投递顺序叠在上面。 */
@Composable
fun OverlayHost(content: @Composable BoxScope.() -> Unit) {
    val host = remember { OverlayHost() }
    CompositionLocalProvider(LocalOverlayHost provides host) {
        Box(Modifier.fillMaxSize()) {
            content()
            host.entries.forEach { entry ->
                key(entry.id) { entry.content?.invoke(this) }
            }
        }
    }
}

/** 把一段全屏内容投递到宿主；没有宿主（预览 / 测试）时就地渲染。 */
@Composable
private fun OverlayScope(content: @Composable BoxScope.() -> Unit) {
    val host = LocalOverlayHost.current
    if (host == null) {
        Box(Modifier.fillMaxSize(), content = content)
        return
    }
    val entry = remember { OverlayEntry() }
    entry.content = content
    DisposableEffect(entry) {
        host.entries += entry
        onDispose { host.entries -= entry }
    }
}

fun openUrl(context: Context, url: String) {
    if (url.isBlank()) return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

// ── 文字 ───────────────────────────────────────────────────────────────────

@Composable
fun OnBackground() = MaterialTheme.colorScheme.onBackground

@Composable
fun Outline() = MaterialTheme.colorScheme.outline

/** 页内标题（顶栏退役 —— 液态玻璃导航栏接管页面切换）。 */
@Composable
fun ScreenHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = OnBackground())
            SpacerH(2.dp)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = Outline())
        }
        trailing()
    }
}

/** 卡片标题：titleMedium 半粗。 */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = OnBackground())
}

/** 卡片标题行：标题 + 可选副标题 + 右侧操作。 */
@Composable
fun CardHeader(
    title: String,
    subtitle: String? = null,
    busy: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SectionTitle(title)
            if (subtitle != null) HintText(subtitle)
        }
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            SpacerW(10.dp)
        }
        actions()
    }
}

/** 玻璃卡内的提示行（12sp）。 */
@Composable
fun HintText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = Outline())
}

/** 等宽小字（sha / 版本号 / 时间）。 */
@Composable
fun Mono(text: String, modifier: Modifier = Modifier, color: Color = Outline()) {
    Text(text, modifier, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** 「标签 · 值」信息行。 */
@Composable
fun DataRow(label: String, value: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Outline(), modifier = Modifier.width(92.dp))
        if (mono) Mono(value, Modifier.weight(1f), OnBackground()) else Text(value, style = MaterialTheme.typography.bodyMedium, color = OnBackground(), modifier = Modifier.weight(1f))
    }
}

/** 大数字瓦片（组织脉搏 / 版本号）。 */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = tint, maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall, color = Outline())
    }
}

// ── 列表 ───────────────────────────────────────────────────────────────────

/** 列表行：图标 + 两行文字 + 右侧内容；行内边距 10dp。 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    subtitle: String? = null,
    dim: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = iconTint.copy(alpha = if (dim) 0.5f else 1f), modifier = Modifier.size(22.dp))
            SpacerW(12.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = OnBackground().copy(alpha = if (dim) 0.55f else 1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Outline(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SpacerW(8.dp)
        trailing()
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(OnBackground().copy(alpha = 0.08f)))
}

/** 加载 / 失败 / 空态统一呈现。 */
@Composable
fun LoadLine(text: String = "加载中…", modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        SpacerW(10.dp)
        HintText(text)
    }
}

@Composable
fun ErrorLine(text: String, onRetry: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
        SpacerW(8.dp)
        HintText(text, Modifier.weight(1f))
        if (onRetry != null) {
            GlassIconButton(onClick = onRetry, backdrop = LocalBackdrop.current, icon = Icons.Outlined.Sync, contentDescription = "重试", size = 36.dp)
        }
    }
}

@Composable
fun EmptyHint(text: String) = HintText(text, Modifier.fillMaxWidth().padding(vertical = 12.dp))

// ── 状态 ───────────────────────────────────────────────────────────────────

data class StatusVisual(val icon: ImageVector, val tint: Color, val label: String)

@Composable
fun statusVisual(status: String, conclusion: String?): StatusVisual {
    val scheme = MaterialTheme.colorScheme
    return when {
        status == "queued" -> StatusVisual(Icons.Outlined.Schedule, scheme.outline, "排队中")
        status != "completed" -> StatusVisual(Icons.Outlined.Sync, scheme.primary, "进行中")
        conclusion == "success" -> StatusVisual(Icons.Outlined.CheckCircle, Color(0xFF2FA779), "成功")
        conclusion in setOf("skipped", "neutral") -> StatusVisual(Icons.Outlined.RemoveCircleOutline, scheme.outline, "已跳过")
        conclusion != null -> StatusVisual(Icons.Outlined.ErrorOutline, scheme.error, "失败")
        else -> StatusVisual(Icons.Outlined.RadioButtonUnchecked, scheme.outline, "—")
    }
}

/** 图标 + 文字的状态徽标。 */
@Composable
fun StatusBadge(status: String, conclusion: String?) {
    val v = statusVisual(status, conclusion)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(v.icon, contentDescription = null, tint = v.tint, modifier = Modifier.size(16.dp))
        SpacerW(4.dp)
        Text(v.label, style = MaterialTheme.typography.labelMedium, color = v.tint)
    }
}

// ── 玻璃面：面板 / 分段条 / 选择器 ─────────────────────────────────────────

/** 任意内容的玻璃面板（与 GlassCard 同一套效果，但容器是 Box）。 */
@Composable
fun GlassPanel(
    backdrop: LayerBackdrop,
    modifier: Modifier = Modifier,
    cornerRadius: androidx.compose.ui.unit.Dp = 22.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val dark = isSystemInDarkTheme()
    val tuning = LocalGlassTuning.current
    Box(
        modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { RoundedRectangle(cornerRadius) },
            effects = {
                vibrancy()
                blur(6f.dp.toPx())
            },
            highlight = { Highlight.Default },
            shadow = { Shadow(radius = 22.dp, offset = DpOffset(0.dp, 7.dp), color = Color.Black.copy(alpha = if (dark) 0.45f else 0.10f)) },
            innerShadow = { InnerShadow(radius = 16.dp, offset = DpOffset(0.dp, 8.dp), color = Color.Black.copy(alpha = if (dark) 0.28f else 0.07f)) },
            onDrawSurface = {
                drawRect(tuning.cardTint(dark))
            }
        ),
        content = content
    )
}

/**
 * 分段条：**一条**玻璃胶囊里的文字分段（选中段只叠一层半透明填充，不再单独做玻璃）。
 * 用来替代「一排玻璃芯片」—— 6 个页签 / 4 个选项也只占一层 RenderEffect。
 */
@Composable
fun GlassSegmentBar(
    backdrop: LayerBackdrop,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    GlassPanel(backdrop = backdrop, modifier = modifier.fillMaxWidth(), cornerRadius = 18.dp) {
        Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEachIndexed { index, label ->
                val on = index == selected
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(15.dp))
                        .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent)
                        .clickable { onSelect(index) }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** 玻璃芯片（少量选项用；一屏不要超过 3 个）。 */
@Composable
fun GlassChip(
    backdrop: LayerBackdrop,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassButton(
        onClick = onClick,
        backdrop = backdrop,
        modifier = modifier,
        height = 40.dp,
        tint = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.9f) else Color.Unspecified,
        fill = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Unspecified
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 选择器字段：看起来像输入框，点击打开选择浮层。 */
@Composable
fun GlassSelectField(
    backdrop: LayerBackdrop,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null
) {
    GlassPanel(backdrop = backdrop, modifier = modifier.fillMaxWidth(), cornerRadius = 22.dp) {
        Column(Modifier.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Outline())
            SpacerH(2.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = MaterialTheme.typography.bodyLarge, color = OnBackground(), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "选择", tint = MaterialTheme.colorScheme.primary)
            }
            if (supporting != null) HintText(supporting)
        }
    }
}

/** 面板内的输入框：透明填充的 OutlinedTextField（不再套一层玻璃）。 */
@Composable
fun BareTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    supporting: String? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Unspecified,
    password: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        label = label?.let { { Text(it) } },
        supportingText = supporting?.let { { Text(it, style = MaterialTheme.typography.labelSmall) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedBorderColor = scheme.primary.copy(alpha = 0.75f),
            unfocusedBorderColor = scheme.outlineVariant.copy(alpha = 0.9f),
            focusedLabelColor = scheme.primary,
            unfocusedLabelColor = scheme.outline,
            focusedTextColor = scheme.onBackground,
            unfocusedTextColor = scheme.onBackground,
            cursorColor = scheme.primary,
            focusedSupportingTextColor = scheme.outline,
            unfocusedSupportingTextColor = scheme.outline
        )
    )
}

// ── 浮层 ───────────────────────────────────────────────────────────────────

/**
 * 带内容的玻璃浮层（常用形态）：标题 + 滚动内容 + 底部操作区。
 * 内容里可以直接用 Glass* 组件（同一窗口，采样真实壁纸）。
 */
@Composable
fun GlassSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val backdrop = LocalBackdrop.current
    BackHandler(enabled = visible, onBack = onDismiss)
    OverlayScope {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        enter = fadeIn(spring(stiffness = 420f)),
        exit = fadeOut(spring(stiffness = 420f))
    ) {
        val sink = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)).clickable(interactionSource = sink, indication = null, onClick = onDismiss)) {
            androidx.compose.animation.AnimatedVisibility(
                visible = true,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(spring(dampingRatio = 0.85f, stiffness = 380f)) { it },
                exit = slideOutVertically { it }
            ) {
                GlassPanel(backdrop = backdrop, modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f), cornerRadius = 30.dp) {
                    Column(Modifier.fillMaxSize().clickable(interactionSource = sink, indication = null, onClick = {})) {
                        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = OnBackground())
                                if (subtitle != null) HintText(subtitle)
                            }
                            GlassIconButton(onClick = onDismiss, backdrop = backdrop, icon = Icons.Outlined.Close, contentDescription = "关闭", size = 40.dp)
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 22.dp)
                                .padding(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            content = content
                        )
                        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { actions() }
                        }
                    }
                }
            }
        }
    }
    }
}

/** 选择浮层：可选搜索 + 两行列表。 */
@Composable
fun <T> PickerSheet(
    visible: Boolean,
    title: String,
    items: List<T>,
    itemTitle: (T) -> String,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    itemSubtitle: ((T) -> String?)? = null,
    selectedItem: T? = null,
    searchable: Boolean = items.size > 8
) {
    var query by remember(visible) { mutableStateOf("") }
    val shown = if (query.isBlank()) items else items.filter { itemTitle(it).contains(query, ignoreCase = true) || (itemSubtitle?.invoke(it)?.contains(query, ignoreCase = true) == true) }
    GlassSheet(visible = visible, onDismiss = onDismiss, title = title, subtitle = "${shown.size} 项") {
        if (searchable) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = Outline(), modifier = Modifier.size(20.dp))
                SpacerW(8.dp)
                BareTextField(value = query, onValueChange = { query = it }, label = "搜索", singleLine = true)
            }
        }
        shown.forEach { item ->
            ListRow(
                title = itemTitle(item),
                subtitle = itemSubtitle?.invoke(item),
                icon = if (selectedItem != null && selectedItem == item) Icons.Outlined.CheckCircle else null,
                onClick = {
                    onPick(item)
                    query = ""
                    onDismiss()
                }
            )
            Divider()
        }
        if (shown.isEmpty()) EmptyHint("没有匹配项")
    }
}

/** 二次确认 —— 玻璃面居中卡片；所有写操作都必须经过这里。 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String = "确认",
    danger: Boolean = false,
    busy: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val backdrop = LocalBackdrop.current
    BackHandler(enabled = true, onBack = { if (!busy) onDismiss() })
    val sink = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    OverlayScope {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f)).clickable(interactionSource = sink, indication = null) { if (!busy) onDismiss() }, contentAlignment = Alignment.Center) {
        GlassPanel(backdrop = backdrop, modifier = Modifier.padding(horizontal = 28.dp).fillMaxWidth(), cornerRadius = 26.dp) {
            Column(Modifier.padding(22.dp).clickable(interactionSource = sink, indication = null, onClick = {})) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = OnBackground())
                SpacerH(8.dp)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SpacerH(18.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(onClick = onDismiss, backdrop = backdrop, enabled = !busy, modifier = Modifier.weight(1f), height = 46.dp) {
                        Text("取消", style = MaterialTheme.typography.labelLarge, color = OnBackground())
                    }
                    GlassButton(
                        onClick = onConfirm,
                        backdrop = backdrop,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        height = 46.dp,
                        tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        fill = (if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary).copy(alpha = 0.28f)
                    ) {
                        if (busy) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                        SpacerW(6.dp)
                        Text(confirmLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }
        }
    }
    }
}

/** 轻提示用的状态行。 */
@Composable
fun MessageLine(message: String?, isError: Boolean = false) {
    if (message.isNullOrBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = if (isError) MaterialTheme.colorScheme.error else Color(0xFF2FA779),
            modifier = Modifier.size(18.dp)
        )
        SpacerW(8.dp)
        Text(message, style = MaterialTheme.typography.bodySmall, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 把任意内容居中放（用于浮层内部的空态）。 */
@Composable
fun CenterBox(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center, content = content)
}

@Composable
fun SpacerV(height: androidx.compose.ui.unit.Dp) = SpacerH(height)

/** 文本居中辅助。 */
@Composable
fun CenteredText(text: String, modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium, color: Color = OnBackground()) {
    Text(text, modifier, style = style, color = color, textAlign = TextAlign.Center)
}

@Composable
fun LoadingDots(modifier: Modifier = Modifier) {
    CircularProgressIndicator(modifier.size(18.dp), strokeWidth = 2.dp)
}
