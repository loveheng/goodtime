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
 * 会在 saveState/多栈切换生竞态）。Tab 平级切走覆盖式零 alpha（新页不透明自右滑入盖住
 * 旧页，任意帧仅一页可见，前景零叠印从机制上根除残影——2026-12-28 二次拍板，浅色模式
 * 顺序淡变半透明期残影可见）。四类 lambda + 两类 predictive lambda 各自按场景调用语义层。
 */
@Composable
fun ShiguangNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    startDestination: ShiguangRoute = ShiguangRoute.Onboarding,
    builder: NavGraphBuilder.() -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    // 曲线统一 navDecelerate（2026-12-28 四次拍板）：emphasizedDecelerate 起点斜率 14 报「生硬」、
    // fastOutSlowIn 起点斜率 0 报「延迟」；navDecelerate 起点斜率 3 点击即动且尾部缓停，取两者之间。
    val curve = ShiguangMotion.navDecelerate

    fun tweenSpec(ms: Int): FiniteAnimationSpec<IntOffset> = tween(ms, easing = curve)
    fun alphaSpec(ms: Int, delayMs: Int = 0) = tween<Float>(ms, delayMillis = delayMs, easing = curve)

    // 每个转场 lambda 的 Enter/Exit 都由语义层决策；offset 比例取目标页宽度。
    // Tab 覆盖式零 alpha（2026-12-28 二次拍板）：targetFadeIn/initialFadeOut 均 false，
    // 仅 slideInHorizontally 位移——新页不透明自右滑入盖住旧页，两页均不做 fade，
    // 前景零叠印从机制上根除（顺序淡变每页各 60ms 半透明期在浅色低对比度下残影可见）。
    // 柔化只走位移+时长（navTabCoverMs=240、0.30f）+ 曲线（navDecelerate），不加新页淡入——
    // 任意 alpha<1 都会透出静止旧页制造残影，与零叠印不变量冲突。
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
 * 三 Tab 切换（2026-12-29 七次拍板，修「设置→日程」残影真因）：单栈 + launchSingleTop，
 * 不用 popUpTo/saveState/restoreState——旧版多栈 save/restore 使 Navigation 2.10.2 把
 * Tab 切换判为 pop（诊断日志实证 pop=true），pop 路径下 NavHost 对恢复态旧栈条目的
 * 转场判定异常 → 双页淡化叠印（真机 p09–p14 帧实证；同转场诊断包 d16 帧却干净，
 * 形态分叉与 restoreState 行为相关）。单栈下 Tab 切换恒为纯 push（自定义转场必生效），
 * 目标 Tab 已在栈顶时 launchSingleTop 幂等（六次拍板 onPress 双触发依赖此语义）。
 * 代价（已接受）：Tab 内子路由（如计划详情）驻留栈中，切 Tab 再回来时返回键先退子路由
 * 而非直接退出——与主流单栈 Tab 实现一致；子路由状态保留由各自 ViewModel 承载。
 */
fun NavHostController.navigateTab(route: ShiguangRoute) {
    navigate(route, navOptions {
        launchSingleTop = true
    })
}
