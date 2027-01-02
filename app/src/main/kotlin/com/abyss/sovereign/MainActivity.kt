package com.abyss.sovereign

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.sovereign.data.BackgroundStore
import com.abyss.sovereign.data.GitHubClient
import com.abyss.sovereign.data.Identity
import com.abyss.sovereign.data.OrgRepo
import com.abyss.sovereign.data.OrgRepository
import com.abyss.sovereign.data.SelfUpdate
import com.abyss.sovereign.data.SovereignPrefs
import com.abyss.sovereign.data.TokenStore
import com.abyss.sovereign.ui.LocalBackdrop
import com.abyss.sovereign.ui.OpsScreen
import com.abyss.sovereign.ui.OverlayHost
import com.abyss.sovereign.ui.OnBackground
import com.abyss.sovereign.ui.OverviewScreen
import com.abyss.sovereign.ui.PublishScreen
import com.abyss.sovereign.ui.SettingsScreen
import com.abyss.sovereign.ui.SovereignTheme
import com.abyss.sovereign.ui.UpdateUiState
import com.abyss.sovereign.ui.glass.BackgroundStyle
import com.abyss.sovereign.ui.glass.DriftingWallpaper
import com.abyss.sovereign.ui.glass.GlassBanner
import com.abyss.sovereign.ui.glass.GlassButton
import com.abyss.sovereign.ui.glass.GlassCard
import com.abyss.sovereign.ui.glass.GlassDarkNavBar
import com.abyss.sovereign.ui.glass.GradientPresets
import com.abyss.sovereign.ui.glass.ImageWallpaper
import com.abyss.sovereign.ui.glass.LocalGlassClock
import com.abyss.sovereign.ui.glass.LocalGlassTuning
import com.abyss.sovereign.ui.glass.NavBarItem
import com.abyss.sovereign.ui.glass.SpacerH
import com.abyss.sovereign.ui.glass.rememberGlassClock
import com.abyss.sovereign.ui.silentCheck
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Abyss Sovereign —— 深渊工具组织控制台。
 *
 * 一枚 GitHub 令牌掌管整个 abyss-tool 组织：发布（作者公告 / 更新日志）只是其中一个页面，
 * 另有组织总览、运维（运行 / PR / 议题 / 发布 / 反馈 / 模块）与设置。
 *
 * UI：Compose Material 3 + 全局液态玻璃（Kyant0 Backdrop）—— 恒深色玻璃导航栏是页面切换的锚点
 * 与全 App 唯一的 lens 折射英雄面；背景可换，玻璃的表面色、流光与折射强度随背景联动。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppRoot() }
    }
}

/** 底部导航的四个页面。 */
enum class Screen(val key: String, val label: String, val icon: ImageVector) {
    Overview("overview", "总览", Icons.Outlined.Dashboard),
    Publish("publish", "发布", Icons.Outlined.Campaign),
    Ops("ops", "运维", Icons.Outlined.Hub),
    Settings("settings", "设置", Icons.Outlined.Settings);

    companion object {
        fun fromKey(key: String): Screen = entries.firstOrNull { it.key == key } ?: Overview
    }
}

/** 运维页的六个子页签。 */
enum class OpsTab(val label: String) {
    Runs("运行"),
    Pulls("合并请求"),
    Issues("议题"),
    Releases("发布"),
    Feedback("反馈"),
    Modules("模块")
}

/**
 * 跨页面共享的应用状态（AppRoot 持有一份；页面切换不丢草稿与缓存）。
 * 令牌来自 [TokenStore]（Keystore 密文），仅驻留内存。
 */
class AppState internal constructor(private val tokenStore: TokenStore, context: Context) {
    var token by mutableStateOf(tokenStore.load().orEmpty())
    var org by mutableStateOf(SovereignPrefs.org(context))
    var identity by mutableStateOf<Identity?>(null)
    var updateState by mutableStateOf<UpdateUiState>(UpdateUiState.Idle)
    var repos by mutableStateOf<List<OrgRepo>?>(null)
    var screen by mutableStateOf(Screen.Overview)
    var opsTab by mutableStateOf(OpsTab.Runs)
    /** 运维页的仓库过滤（null = 全组织）。 */
    var opsRepo by mutableStateOf<String?>(null)
    var toast by mutableStateOf<String?>(null)
    /** 背景风格（AppRoot 据此切换壁纸与派生玻璃调谐；设置页直接改这里）。 */
    var bgStyle by mutableStateOf(BackgroundStyle.fromKey(SovereignPrefs.backgroundStyle(context)))

    // 公告草稿（页面切换不丢）
    var draftTitle by mutableStateOf("")
    var draftBody by mutableStateOf("")
    var draftImages by mutableStateOf<List<File>>(emptyList())
    var draftFiles by mutableStateOf<List<com.abyss.sovereign.ui.StagedFile>>(emptyList())
    /** 公告展示范围：0 全部 / 1 线上最新版起 / 2 下一版起 / 3 自定义 */
    var announceMinMode by mutableIntStateOf(0)
    var announceMinCustom by mutableStateOf("")

    // 更新日志草稿
    var notesDraft by mutableStateOf("")
    /** 0 下一版（发送即发版）/ 1 自定义未来版（缓发布） */
    var notesTargetMode by mutableIntStateOf(0)
    var notesCustomVersion by mutableStateOf("")

    val ready: Boolean get() = token.isNotBlank()

    fun api(): GitHubClient = GitHubClient(token)

    fun saveToken(value: String) {
        val t = value.trim()
        token = t
        if (t.isBlank()) tokenStore.clear() else tokenStore.save(t)
        identity = null
    }

    fun showToast(message: String) { toast = message }

    /** 组织仓库清单（内存缓存，[refresh] 强制重拉）。 */
    suspend fun ensureRepos(refresh: Boolean = false): List<OrgRepo> {
        if (!refresh) repos?.let { return it }
        val list = OrgRepository(api(), org).repos()
        repos = list
        return list
    }
}

@Composable
private fun AppRoot() {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val state = remember { AppState(TokenStore(context), context) }
    var unlocked by rememberSaveable { mutableStateOf(!SovereignPrefs.appLock(context)) }

    MaterialTheme(
        colorScheme = if (dark) SovereignTheme.dark else SovereignTheme.light
    ) {
        val backdrop = rememberLayerBackdrop()

        // ── 背景状态（单一事实源）：风格 + 图片位图 + 派生玻璃调谐 ──
        var imageBg by remember { mutableStateOf<ImageBitmap?>(null) }
        var tuning by remember { mutableStateOf(GradientPresets.Abyss.tuning) }

        LaunchedEffect(state.bgStyle) {
            if (state.bgStyle is BackgroundStyle.Image) {
                val loaded = withContext(Dispatchers.IO) { BackgroundStore.loadImageWithTuning(context) }
                if (loaded != null) {
                    imageBg = loaded.first
                    tuning = loaded.second
                } else {
                    imageBg = null
                    state.bgStyle = BackgroundStyle.Abyss
                    SovereignPrefs.saveBackgroundStyle(context, BackgroundStyle.Abyss.key)
                    tuning = GradientPresets.Abyss.tuning
                }
            } else {
                imageBg = null
                tuning = GradientPresets.byKey((state.bgStyle as? BackgroundStyle.Preset)?.presetKey).tuning
            }
        }

        // ── 身份 + 自更新静默检查（失败不打扰）──
        LaunchedEffect(state.token) {
            state.identity = if (state.ready) runCatching { state.api().identity() }.getOrNull() else null
        }
        LaunchedEffect(Unit) {
            state.updateState = silentCheck(state.updateState, SelfUpdate.installed(context))
        }
        LaunchedEffect(state.toast) {
            if (state.toast != null) {
                delay(2600)
                state.toast = null
            }
        }

        val clock = rememberGlassClock()

        CompositionLocalProvider(
            LocalGlassClock provides clock,
            LocalGlassTuning provides tuning,
            LocalBackdrop provides backdrop
        ) {
            OverlayHost {
                BackgroundLayer(
                    style = state.bgStyle,
                    image = imageBg,
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(backdrop)
                )
                if (unlocked) {
                    Column(Modifier.fillMaxSize()) {
                        AnimatedContent(
                            targetState = state.screen,
                            modifier = Modifier.fillMaxSize().weight(1f),
                            transitionSpec = {
                                (fadeIn(spring(stiffness = 420f)) +
                                    scaleIn(animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f), initialScale = 0.98f)) togetherWith
                                    (fadeOut(spring(stiffness = 420f)) +
                                        scaleOut(animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f), targetScale = 0.98f))
                            },
                            label = "screenNav"
                        ) { current ->
                            when (current) {
                                Screen.Overview -> OverviewScreen(state)
                                Screen.Publish -> PublishScreen(state)
                                Screen.Ops -> OpsScreen(state)
                                Screen.Settings -> SettingsScreen(state)
                            }
                        }

                        // ── 液态玻璃导航栏：四个页面的锚点 + 折射英雄面 ──
                        GlassDarkNavBar(
                            backdrop = backdrop,
                            items = Screen.entries.map { NavBarItem(it.key, it.label, it.icon) },
                            selectedKey = state.screen.key,
                            onSelect = { key -> state.screen = Screen.fromKey(key) }
                        )
                    }

                    // 轻提示（顶部滑入）
                    AnimatedVisibility(
                        visible = state.toast != null,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(horizontal = 20.dp),
                        enter = fadeIn() + slideInVertically { -it },
                        exit = fadeOut()
                    ) {
                        GlassBanner(
                            backdrop = backdrop,
                            icon = Icons.Outlined.Info,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = state.toast.orEmpty()
                        )
                    }
                } else {
                    LockScreen(onUnlocked = { unlocked = true })
                }
            }
        }
    }
}

/** 启动锁定：设备凭据（指纹 / 图案 / 密码）验证通过后才渲染控制台。 */
@Composable
private fun LockScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val backdrop = LocalBackdrop.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onUnlocked()
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        GlassCard(backdrop = backdrop, modifier = Modifier.fillMaxWidth(), cornerRadius = 28.dp, padding = androidx.compose.foundation.layout.PaddingValues(24.dp)) {
            Text(
                "Abyss Sovereign 已锁定",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = OnBackground()
            )
            SpacerH(6.dp)
            Text(
                "控制台持有一枚组织级令牌，验证设备锁屏凭据后才能继续。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SpacerH(18.dp)
            GlassButton(
                onClick = {
                    val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                    if (!km.isKeyguardSecure) {
                        onUnlocked()
                    } else {
                        runCatching {
                            km.createConfirmDeviceCredentialIntent("Abyss Sovereign", "解锁以继续")?.let { launcher.launch(it) }
                        }.onFailure { onUnlocked() }
                    }
                },
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth(),
                height = 52.dp,
                tint = MaterialTheme.colorScheme.primary,
                fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            ) {
                androidx.compose.material3.Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(end = 8.dp).size(20.dp))
                Text("解锁", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}


/** 背景层分发：预设 → 漂移壁纸；图片 → Ken Burns（缺图回退默认）。 */
@Composable
private fun BackgroundLayer(style: BackgroundStyle, image: ImageBitmap?, modifier: Modifier) {
    when (style) {
        is BackgroundStyle.Preset -> DriftingWallpaper(GradientPresets.byKey(style.presetKey), modifier)
        is BackgroundStyle.Image -> if (image != null) ImageWallpaper(image, modifier) else DriftingWallpaper(GradientPresets.Abyss, modifier)
        BackgroundStyle.Abyss -> DriftingWallpaper(GradientPresets.Abyss, modifier)
    }
}
