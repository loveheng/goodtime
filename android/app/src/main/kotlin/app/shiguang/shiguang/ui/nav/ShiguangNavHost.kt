package app.shiguang.shiguang.ui.nav

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.navOptions
import app.shiguang.core.tokens.StMotion
import app.shiguang.shiguang.ui.theme.LocalReducedMotion
import app.shiguang.shiguang.ui.theme.ShiguangMotion

/**
 * 路由薄宿主（P4①-d）：只承载 NavHost 接缝，页面随各页轮以 composable&lt;ShiguangRoute.X&gt;
 * 注册进 builder——不预建空目的地桩（禁脚手架式预建）。
 *
 * 转场（hci-optimization，ui-design §3.3）：决策逻辑全在 [ShiguangNavMotion]（纯 JVM 可测），
 * 本件只把 [NavTransitionSpec] 翻译成 Compose 转场。**位移恒由 target 页执行**，顺应
 * NavHost「进入页恒在顶层」渲染序——不设 zIndex（公开 API 无此参数，强改 root Modifier.zIndex
 * 会在 saveState/多栈切换生竞态）。Tab 平级切走顺序淡变（旧页先退出、新页后进入，
 * 前景零重叠消残影）。四类 lambda + 两类 predictive lambda 各自按场景调用语义层。
 */
@Composable
fun ShiguangNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    startDestination: ShiguangRoute = ShiguangRoute.Onboarding,
    builder: NavGraphBuilder.() -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val curve = ShiguangMotion.emphasizedDecelerate

    fun tweenSpec(ms: Int): FiniteAnimationSpec<IntOffset> = tween(ms, easing = curve)
    fun alphaSpec(ms: Int, delayMs: Int = 0) = tween<Float>(ms, delayMillis = delayMs, easing = curve)

    // 每个转场 lambda 的 Enter/Exit 都由语义层决策；offset 比例取目标页宽度。
    // Tab 顺序淡变：exit 无延迟在 [0, fadeDurationMs] 先淡出，enter 经 tween delayMillis
    // 在 [enterDelayMs, durationMs] 后淡入——两页前景永不共存，消「设置→日程」残影。
    fun enterFor(spec: NavTransitionSpec): EnterTransition {
        val fade = if (spec.targetFadeIn) {
            fadeIn(alphaSpec(spec.fadeDurationMs, spec.enterDelayMs))
        } else {
            EnterTransition.None
        }
        val slide = when (spec.targetSlide) {
            TargetSlide.FROM_RIGHT -> slideInHorizontally(tweenSpec(spec.durationMs)) { (it * spec.targetSlideFraction).toInt() }
            TargetSlide.FROM_LEFT -> slideInHorizontally(tweenSpec(spec.durationMs)) { (-it * spec.targetSlideFraction).toInt() }
            TargetSlide.NONE -> null
        }
        return if (slide != null) fade + slide else fade
    }

    fun exitFor(spec: NavTransitionSpec): ExitTransition =
        if (spec.initialFadeOut) fadeOut(alphaSpec(spec.fadeDurationMs), targetAlpha = spec.initialAlpha)
        else ExitTransition.None

    fun specFor(from: NavBackStackEntry?, to: NavBackStackEntry?, isPop: Boolean, isPredictive: Boolean): NavTransitionSpec =
        ShiguangNavMotion.resolveKind(
            fromIsTab = ShiguangNavMotion.isTabRoute(from?.destination?.route),
            toIsTab = ShiguangNavMotion.isTabRoute(to?.destination?.route),
            isPop = isPop,
            isPredictive = isPredictive,
            reducedMotion = reducedMotion,
        )

    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier,
        enterTransition = { enterFor(specFor(initialState, targetState, isPop = false, isPredictive = false)) },
        exitTransition = { exitFor(specFor(initialState, targetState, isPop = false, isPredictive = false)) },
        popEnterTransition = { enterFor(specFor(initialState, targetState, isPop = true, isPredictive = false)) },
        popExitTransition = { exitFor(specFor(initialState, targetState, isPop = true, isPredictive = false)) },
        // 系统手势返回（2.10 predictive 分支，2026-11-23 拍板覆盖式零 alpha）：目标页不透明
        // 短距位移覆盖静止原页，两页零 fade，带 swipeEdge，禁 delayMillis。
        predictivePopEnterTransition = { _ ->
            enterFor(specFor(initialState, targetState, isPop = true, isPredictive = true))
        },
        predictivePopExitTransition = { _ ->
            exitFor(specFor(initialState, targetState, isPop = true, isPredictive = true))
        },
        builder = builder,
    )
}

/**
 * 三 Tab 切换（OP1 裁决口径）：popUpTo 起点栈 + saveState/restoreState——Tab 切换
 * 不入返回栈、各自状态保留；快记 FAB 两 Tab 常驻由 bottomBar 宿主条件渲染承载。
 *
 * 注：方向由 NavHost 转场 lambda 按 isPop 显式给出，不再依赖本函数的栈操作去猜方向
 * （saveState/restoreState 曾致目标 Tab 驻留时 Navigation 误判为 pop、动画左右翻转）。
 */
fun NavHostController.navigateTab(route: ShiguangRoute) {
    navigate(route, navOptions {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    })
}
