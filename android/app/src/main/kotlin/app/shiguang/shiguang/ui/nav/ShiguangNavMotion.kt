package app.shiguang.shiguang.ui.nav

import app.shiguang.core.tokens.StMotion

/**
 * 导航转场语义类别（ui-design §3.3，设计 SSOT=docs/design/navigation-motion-redesign.md）。
 *
 * 三类语义分开的原因：平级 Tab 与层级子页的空间关系不同，套用同一动画会传递错误的
 * 空间信号（用户报「切 Tab 像翻书」）。Tab 走交叉淡变零位移；子页 Push/Pop 走短距位移。
 */
enum class NavKind {
    TAB_CROSSFADE,
    PUSH,
    POP,
}

/** target 页的位移进入方向——位移恒由 target 执行，顺应 NavHost「进入页恒在顶层」渲染序。 */
enum class TargetSlide {
    FROM_RIGHT,
    FROM_LEFT,
    NONE,
}

/**
 * 转场决策（纯数据，无 Compose 依赖——JVM 可测）。ShiguangNavHost 把它翻译成 Compose 转场。
 *
 * [targetSlideFraction]=0 表示纯淡变（Tab crossfade / reduced motion）。
 * [initialAlpha] = 退出页的最终 alpha：crossfade 为 0（真正淡出），
 * Push/Pop 为 [StMotion.navOutgoingAlphaDim]（原地微暗给纵深，不参与位移）。
 *
 * predictive（系统手势返回）为覆盖式零 alpha（2026-11-23 拍板）：目标页（NavHost 内恒在
 * 上层）不透明自左滑入覆盖静止原页，两页均不做 alpha 动画——上层 fadeIn 必透底、下层
 * fadeOut 必透背景，Seekable 中间态为驻留态，任何一帧透明均脏。
 */
data class NavTransitionSpec(
    val kind: NavKind,
    val durationMs: Int,
    val targetSlide: TargetSlide,
    val targetSlideFraction: Float,
    val targetFadeIn: Boolean,
    val initialFadeOut: Boolean,
    val initialAlpha: Float,
    val isPredictive: Boolean,
    val reducedMotion: Boolean,
)

/**
 * 导航转场语义决策（纯函数）。把「这次该播什么」从散落的 transition lambda 抽成
 * 一张可单测的决策表，方向由 [isPop] 显式给出，不再让 Navigation 栈历史去猜。
 */
object ShiguangNavMotion {

    private val TAB_ROUTES = setOf(
        ShiguangRoute.Today::class,
        ShiguangRoute.Plans::class,
        ShiguangRoute.Settings::class,
    )

    /** 三顶层 Tab（平级切换走 crossfade）；子路由归族不算 Tab。 */
    fun isTab(route: ShiguangRoute): Boolean = route::class in TAB_ROUTES

    /** 从 NavBackStackEntry 的目的地判断是否顶层 Tab（供 Compose 接线使用）。 */
    fun isTabRoute(route: String?): Boolean = route != null && TAB_ROUTES.any { it.qualifiedName == route }

    /**
     * Compose 接线用的重载：调用侧传 from/to 是否为 Tab 的布尔标志，无需构造 ShiguangRoute 对象。
     *
     * @param isPop 是否返回（由调用侧按 pop 转场 lambda 显式给出，不依赖栈驻留历史）
     * @param isPredictive 是否系统手势返回（2.10 predictive 分支，用短距 settle 时长）
     * @param reducedMotion 是否降级形态（去位移保淡变；时长维度由 Compose MotionDurationScale 自动处理）
     */
    fun resolveKind(
        fromIsTab: Boolean,
        toIsTab: Boolean,
        isPop: Boolean,
        isPredictive: Boolean = false,
        reducedMotion: Boolean = false,
    ): NavTransitionSpec {
        val tabToTab = fromIsTab && toIsTab
        val kind = when {
            tabToTab -> NavKind.TAB_CROSSFADE
            isPop -> NavKind.POP
            else -> NavKind.PUSH
        }
        val durationMs = when {
            isPredictive -> StMotion.navPredictiveSettleMs
            tabToTab -> StMotion.navTabFadeMs
            else -> StMotion.navPushMs
        }
        val slideFraction = when {
            reducedMotion -> 0f
            isPredictive -> StMotion.navPredictiveSlideFraction
            tabToTab -> 0f
            else -> StMotion.navPushSlideFraction
        }
        val targetSlide = when {
            slideFraction == 0f -> TargetSlide.NONE
            isPop -> TargetSlide.FROM_LEFT
            else -> TargetSlide.FROM_RIGHT
        }
        val initialAlpha = when {
            tabToTab -> 0f
            isPredictive -> 0f
            else -> StMotion.navOutgoingAlphaDim
        }
        // predictive 覆盖式零 alpha：上层不透明滑入 + 下层静止，两页均不做 fade（2026-11-23 拍板）。
        return NavTransitionSpec(
            kind = kind,
            durationMs = durationMs,
            targetSlide = targetSlide,
            targetSlideFraction = slideFraction,
            targetFadeIn = !isPredictive,
            initialFadeOut = !isPredictive,
            initialAlpha = initialAlpha,
            isPredictive = isPredictive,
            reducedMotion = reducedMotion,
        )
    }

    /** 对象版：委托 [resolveKind]，供纯 JVM 单测使用。 */
    fun resolve(
        from: ShiguangRoute,
        to: ShiguangRoute,
        isPop: Boolean,
        isPredictive: Boolean = false,
        reducedMotion: Boolean = false,
    ): NavTransitionSpec = resolveKind(
        fromIsTab = isTab(from),
        toIsTab = isTab(to),
        isPop = isPop,
        isPredictive = isPredictive,
        reducedMotion = reducedMotion,
    )
}
