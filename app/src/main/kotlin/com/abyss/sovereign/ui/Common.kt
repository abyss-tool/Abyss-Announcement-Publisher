package com.abyss.sovereign.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.SpacerW
import com.kyant.backdrop.backdrops.LayerBackdrop

/** 通用加载态。 */
sealed interface Load<out T> {
    data object Idle : Load<Nothing>
    data object Loading : Load<Nothing>
    data class Ready<T>(val data: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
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

/** 页内标题（顶栏退役 —— 液态玻璃导航栏接管页面切换）。 */
@Composable
fun ScreenHeader(title: String, subtitle: String) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        SpacerH(2.dp)
        Text(
            subtitle,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.outline
        )
    }
}

/** 玻璃卡内浅提示行。 */
@Composable
fun HintText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.outline
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground
    )
}

/** 等宽小字（sha / 版本号 / 时间）。 */
@Composable
fun Mono(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.outline) {
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        fontFamily = FontFamily.Monospace,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/** 筛选 / 选项胶囊（素玻璃小按钮；选中态着主色淡填充）。 */
@Composable
fun GlassChip(
    backdrop: LayerBackdrop,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    GlassButton(
        onClick = onClick,
        backdrop = backdrop,
        modifier = modifier,
        height = 36.dp,
        tint = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.9f) else Color.Unspecified,
        fill = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Unspecified
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            SpacerW(4.dp)
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 卡片标题行：标题 + 右侧操作（刷新 / 打开）。 */
@Composable
fun CardHeader(
    title: String,
    busy: Boolean = false,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            SectionTitle(title)
            if (subtitle != null) HintText(subtitle)
        }
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
        }
        actions()
    }
}

/** 列表行：图标 + 主/副文本 + 右侧内容。 */
@Composable
fun ListRow(
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    title: String,
    subtitle: String? = null,
    mono: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    onClick: (() -> Unit)? = null,
    dim: Boolean = false
) {
    val base = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    Row(
        modifier = base.padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = iconTint.copy(alpha = if (dim) 0.5f else 1f), modifier = Modifier.size(20.dp))
            SpacerW(10.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (dim) 0.55f else 1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) HintText(subtitle, Modifier.padding(top = 1.dp))
            if (mono != null) Mono(mono, Modifier.padding(top = 1.dp))
        }
        trailing()
    }
}

/** 运行 / 检查状态的图标 + 颜色。 */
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

/** 二次确认对话框 —— 所有写操作（合并 / 触发 / 删除 / 关闭）都必须经过这里。 */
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
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !busy) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(confirmLabel, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } }
    )
}

/** 加载 / 失败 / 空态统一呈现。 */
@Composable
fun <T> LoadBlock(
    load: Load<T>,
    modifier: Modifier = Modifier,
    emptyText: String = "暂无数据",
    onRetry: (() -> Unit)? = null,
    content: @Composable (T) -> Unit
) {
    when (val l = load) {
        is Load.Idle, is Load.Loading -> Row(
            modifier = modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            SpacerW(10.dp)
            HintText("加载中…")
        }
        is Load.Failed -> Column(modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                SpacerW(6.dp)
                HintText(l.message, Modifier.weight(1f))
            }
            if (onRetry != null) {
                SpacerH(6.dp)
                GlassButton(onClick = onRetry, backdrop = LocalBackdrop.current, height = 36.dp) {
                    Text("重试", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        is Load.Ready -> {
            val data = l.data
            val isEmpty = when (data) {
                is Collection<*> -> data.isEmpty()
                is Map<*, *> -> data.isEmpty()
                else -> data == null
            }
            if (isEmpty) HintText(emptyText, modifier.fillMaxWidth().padding(vertical = 8.dp)) else content(data)
        }
    }
}

/** 当前屏幕的玻璃底材（AppRoot 提供，供无法直接拿到 backdrop 参数的通用组件使用）。 */
val LocalBackdrop = androidx.compose.runtime.staticCompositionLocalOf<LayerBackdrop> {
    error("LayerBackdrop not provided")
}

/**
 * 底部弹层 / 对话框里用的 M3 芯片 —— 这些容器是独立窗口，玻璃底材（LayerBackdrop）
 * 采样不到背后的壁纸，所以弹层内部一律用 Material 3 原生组件而不是 Glass* 组件。
 */
@Composable
fun M3Chip(selected: Boolean, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    androidx.compose.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        modifier = modifier,
        enabled = enabled
    )
}

/** 弹层内的分区标题。 */
@Composable
fun SheetTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
}

/** 弹层内的等宽正文块（日志尾部）。 */
@Composable
fun MonoBlock(text: String, modifier: Modifier = Modifier, maxLines: Int = 400) {
    androidx.compose.material3.Surface(
        modifier = modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    ) {
        Text(
            text,
            modifier = Modifier.padding(10.dp),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}
