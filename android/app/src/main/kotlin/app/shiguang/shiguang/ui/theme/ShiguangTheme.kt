package app.shiguang.shiguang.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import app.shiguang.core.tokens.StColorsPalette
import app.shiguang.core.tokens.StMotion
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import android.app.Activity
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** 外观三档（ui-design §3.1：跟随系统/浅色/深色，默认跟随系统；theme_mode 为 uiOnly 设置键）。 */
enum class ShiguangThemeMode { FOLLOW_SYSTEM, LIGHT, DARK }

/**
 * 语义色板激活面板（ui-design §1.1 浅色基线 + §1.2 深色映射）。
 *
 * 设计稿既定结构差：Dart 侧 mutable static `applyBrightness` 不复制——Kotlin 侧
 * 双面板 immutable（:core:tokens），主题切换 = ShiguangTheme 换提供的实例。
 * 业务取色唯一范式 = `LocalStColors.current`，禁组件内直写 ARGB。
 */
val LocalStColors = staticCompositionLocalOf<StColorsPalette> {
    error("StColorsPalette 未由 ShiguangTheme 提供——业务取色必须经 LocalStColors.current")
}

/**
 * 减少动态效果形态开关（hci-optimization / ui-design §3.3）。
 *
 * 职责边界：时长维度由 Compose 的 MotionDurationScale 自动跟随系统 ANIMATOR_DURATION_SCALE
 * （缩放到 0 时所有 tween/spring 首帧 snap），本 flag 不重复管时长；它只承载**形态维度**——
 * 通知导航语义层去掉位移/缩放、保留淡变。此处用 ContentObserver 仅为实时刷新本 flag，
 * 使用户在系统设置里切换「移除动画」后切回 App 立即生效。
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

private fun queryReducedMotion(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

@Composable
private fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    var reduced by remember { mutableStateOf(queryReducedMotion(context)) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = queryReducedMotion(context)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer,
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return reduced
}

/**
 * 主题包裹器（P4①-b，design_tokens/ui_foundation 清单转正版）：把 :core:tokens
 * 双面板绑进 CompositionLocal，锁定三档外观与排版基线。seed = deepFocus 底色
 * #283593（ui-design §3.1 拍板行，浅/深同 seed 换 brightness）。
 *
 * ⚠ 过渡态（留痕）：M3 `ColorScheme.fromSeed` 未进 material3 稳定版（1.4.0 实查
 * 无此 API）——现以 light/darkColorScheme + primary/onPrimary 直取语义 deepFocus 对
 * 承载品牌色，其余槽位 M3 中性基线；material3 稳定版提供 fromSeed 后切换（禁现推色值，
 * 过渡槽位仅引 :core:tokens）。终态口径 = ui-design §3.1 不变。
 */
@Composable
fun ShiguangTheme(
    themeMode: ShiguangThemeMode = ShiguangThemeMode.FOLLOW_SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ShiguangThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
        ShiguangThemeMode.LIGHT -> false
        ShiguangThemeMode.DARK -> true
    }
    val palette = if (dark) StColorsPalette.DARK else StColorsPalette.LIGHT
    val scheme = if (dark) {
        // 深色表面阶梯全槽位接线（ui-design §1.2，2026-12-28 拍板 settings-dark-surface）：
        // M3 组件（Card/SegmentedButton/Switch/ListItem/TextField/ModalBottomSheet）默认
        // 消费 colorScheme 槽位，此处接满 = 全 app 页面零改动继承。值唯一出处 =
        // StColorsPalette.DARK（逐值对拍 StTokensValueTest），禁本文件现推色值。
        // Day-2 全屏修正（2026-11-17）同源保留：background/surface 锁定设计底色，
        // 透明系统栏下 TopAppBar/底部与内容区无缝融合。
        darkColorScheme(
            // 品牌提亮档（brandBright 仅深色启用；deepFocus 增亮保色相，对底 ≈4.6:1）
            primary = Color(palette.brandBright),
            onPrimary = Color(palette.surfaceBg),
            // 表面阶梯三级：背景 → 卡片 → 弹层（ΔL* 各 ≥4，禁并档）
            background = Color(palette.surfaceBg),
            surface = Color(palette.surfaceBg),
            surfaceContainerLowest = Color(palette.surfaceBg),
            surfaceContainerLow = Color(palette.surfaceBg),
            surfaceContainer = Color(palette.surfaceCard),
            surfaceContainerHigh = Color(palette.surfaceSheet),
            surfaceContainerHighest = Color(palette.surfaceSheet),
            // 正文/次要单源收编（消 M3 onSurface 与 palette 双轨）
            onSurface = Color(palette.textBody),
            onBackground = Color(palette.textBody),
            onSurfaceVariant = Color(palette.textMuted),
            // 表单框线/分隔（对卡片 ΔL*≈+8）
            outline = Color(palette.outlineSoft),
            outlineVariant = Color(palette.outlineSoft),
            // 错误色提亮档（对底 ≥4.5:1；M3 基线 #F2B8B5 对深底过亮刺眼）
            error = Color(palette.errorSoft),
            onError = Color(palette.surfaceBg),
            // 选中态容器（SegmentedButton/FilterChip 选中底=品牌提亮档，消 M3 灰紫基线）
            secondaryContainer = Color(palette.brandBright),
            onSecondaryContainer = Color(palette.surfaceBg),
        )
    } else {
        lightColorScheme(
            primary = Color(palette.deepFocusBg),
            onPrimary = Color(palette.deepFocusText),
        )
    }
    val reducedMotion = rememberReducedMotion()
    // 状态栏图标明暗随主题（NativeMainActivity onCreate 的硬编码 false 只算深色兜底，
    // 浅色主题下深色图标才可见——外观三档生效的配套，2026-11-23）。
    val view = LocalView.current
    val window = (view.context as? Activity)?.window
    if (window != null) {
        SideEffect {
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
        }
    }
    CompositionLocalProvider(
        LocalStColors provides palette,
        LocalReducedMotion provides reducedMotion,
        // 暗色黑字根治（2026-12-28 用户报「暗色模式很多页面透明」）：M3 LocalContentColor
        // 默认 = Color.Black，裸 Column/Box 内未传 color 的 Text 全黑——暗色下黑字贴
        // 深底即隐形。Surface/Scaffold 类容器自带 onSurface 覆盖无感，但 OnboardingPage
        // 等裸 Column 页面全中招。主题层单源提供内容色，且**浅深统一走 scheme.onSurface**
        // （表面阶梯接线后 onSurface 浅色=深色基线 #1A1C1E / 深色=textBody #E3E2E0，
        // 双档同语义），子级 Surface/ListItem 等仍按 M3 机制就近覆盖。
        LocalContentColor provides scheme.onSurface,
    ) {
        MaterialTheme(colorScheme = scheme, typography = ShiguangTypography, content = content)
    }
}

/** 排版基线（ui-design §2 + 丢失点 #7）：全库 includeFontPadding=false，M3 尺度档原值保留。 */
private fun TextStyle.withoutFontPadding(): TextStyle =
    copy(platformStyle = PlatformTextStyle(includeFontPadding = false))

private val M3Base = Typography()

val ShiguangTypography: Typography = Typography(
    displayLarge = M3Base.displayLarge.withoutFontPadding(),
    displayMedium = M3Base.displayMedium.withoutFontPadding(),
    displaySmall = M3Base.displaySmall.withoutFontPadding(),
    headlineLarge = M3Base.headlineLarge.withoutFontPadding(),
    headlineMedium = M3Base.headlineMedium.withoutFontPadding(),
    headlineSmall = M3Base.headlineSmall.withoutFontPadding(),
    titleLarge = M3Base.titleLarge.withoutFontPadding(),
    titleMedium = M3Base.titleMedium.withoutFontPadding(),
    titleSmall = M3Base.titleSmall.withoutFontPadding(),
    bodyLarge = M3Base.bodyLarge.withoutFontPadding(),
    bodyMedium = M3Base.bodyMedium.withoutFontPadding(),
    bodySmall = M3Base.bodySmall.withoutFontPadding(),
    labelLarge = M3Base.labelLarge.withoutFontPadding(),
    labelMedium = M3Base.labelMedium.withoutFontPadding(),
    labelSmall = M3Base.labelSmall.withoutFontPadding(),
)

/**
 * 动效承载（ui-design §3.3）：三组曲线控制点与弹簧物理参数逐字取 :core:tokens
 * StMotion——严禁现推参数或以「原生手感更佳」覆盖。手势期间 transform 不重排
 * 的约束由消费侧遵守（graphicsLayer，禁 animateDpAsState 布局属性动画）。
 */
object ShiguangMotion {
    /** ease-out = Cubic(0, 0, 0.58, 1)：长按坍缩等。 */
    val easeOut = CubicBezierEasing(StMotion.easeOutX1, StMotion.easeOutY1, StMotion.easeOutX2, StMotion.easeOutY2)

    /** ease-in-out = Cubic(0.42, 0, 0.58, 1)（不是 FastOutSlowIn）。 */
    val easeInOut = CubicBezierEasing(StMotion.easeInOutX1, StMotion.easeInOutY1, StMotion.easeInOutX2, StMotion.easeInOutY2)

    /** fast-out-slow-in = Cubic(0.4, 0, 0.2, 1)（Material 标准曲线）。 */
    val fastOutSlowIn = CubicBezierEasing(StMotion.fastOutSlowInX1, StMotion.fastOutSlowInY1, StMotion.fastOutSlowInX2, StMotion.fastOutSlowInY2)

    /** emphasized-decelerate = Cubic(0.05, 0.7, 0.1, 1)（M3 长尾曲线，导航 Push/Pop 主选）。 */
    val emphasizedDecelerate = CubicBezierEasing(
        StMotion.emphasizedDecelerateX1, StMotion.emphasizedDecelerateY1,
        StMotion.emphasizedDecelerateX2, StMotion.emphasizedDecelerateY2,
    )

    /** nav-decelerate = Cubic(0.2, 0.6, 0.3, 1)（2026-12-28 四次拍板，导航统一曲线：起步跟手不延迟、尾部缓停不生硬）。 */
    val navDecelerate = CubicBezierEasing(
        StMotion.navDecelerateX1, StMotion.navDecelerateY1,
        StMotion.navDecelerateX2, StMotion.navDecelerateY2,
    )

    /** 安全线点亮 spring 单次（阻尼 0.75 / 刚度 400，名义感知 ≈250ms 为窗口径非时长参数）。 */
    fun safelineSpring(): AnimationSpec<Float> =
        spring(dampingRatio = StMotion.springDampingRatio, stiffness = StMotion.springStiffness)
}
