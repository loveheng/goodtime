package app.shiguang.shiguang.ui.nav

import app.shiguang.core.tokens.StMotion

/**
 * 导航转场语义类别（ui-design §3.3，设计 SSOT=docs/design/navigation-motion-redesign.md）。
 *
 * 三类语义分开的原因：平级 Tab 与层级子页的空间关系不同，套用同一动画会传递错误的
 * 空间信号（用户报「切 Tab 像翻书」）。Tab 走覆盖式短距滑入零 alpha（2026-12-28 二次拍板，
 * 修浅色模式顺序淡变残影）；子页 Push/Pop 走短距位移。
 */
enum class NavKind {
    TAB_COVER,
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
 * [targetSlideFraction]=0 表示纯淡变（reduced motion）。
 * [initialAlpha] = 退出页的最终 alpha：Tab/Predictive 为 0（覆盖式零 alpha），
 * Push/Pop 为 [StMotion.navOutgoingAlphaDim]（原地微暗给纵深，不参与位移）。
 * [fadeDurationMs] / [enterDelayMs]：Tab 覆盖式零 alpha（2026-12-28 二次拍板）——新页
 * 不透明自右滑入盖住旧页、旧页原地静止，两页均不做 fade，前景零叠印从机制上根除；
 * Push/Pop 不延迟、淡变时长等于 [durationMs]。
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
    val fadeDurationMs: Int,
    val enterDelayMs: Int,
    val isPredictive: Boolean,
    val reducedMotion: Boolean,
) {
    /**
     * 前景零叠影不变量（系统性防「残影」的唯一判据，全组合矩阵见 NavMotionSpecTest）：
     * 任意转场任意帧，不得出现「两页前景同时半透明可见」。合法保障三选一，否则 [OverlapGuard.NONE]
     * 即判缺陷——历史三次「残留」真因（11-18 子路由未归族、12-28 晨 Crossfade 前景叠印、
     * 12-28 晚浅色模式顺序淡变半透明期残影）均由本表收口。
     */
    fun overlapGuard(): OverlapGuard = when {
        // reduced motion 下系统 MotionDurationScale 随 ANIMATOR_DURATION_SCALE=0 首帧 snap，无中间帧
        reducedMotion -> OverlapGuard.SNAP
        // 覆盖式零 alpha：predictive 上层不透明滑入覆盖静止原页，两页零 alpha 动画
        isPredictive && !targetFadeIn && !initialFadeOut && targetSlide != TargetSlide.NONE ->
            OverlapGuard.ZERO_ALPHA_COVER
        // 覆盖式：Tab/Push/Pop 位移恒由 target 执行，不透明目标页盖住旧页——任意帧仅一页可见
        //（Tab 2026-12-28 二次拍板改覆盖式：顺序淡变每页各 60ms 半透明期在浅色低对比度下
        // 卡片轮廓肉眼可察，零时间重叠数学成立≠视觉无残影）
        targetSlide != TargetSlide.NONE -> OverlapGuard.TARGET_COVER
        else -> OverlapGuard.NONE
    }
}

/** 前景不叠影的保障方式；[NONE] = 违反不变量，测试矩阵禁止出现。 */
enum class OverlapGuard {
    TARGET_COVER,
    ZERO_ALPHA_COVER,
    SNAP,
    NONE,
}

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

    /** 三顶层 Tab（平级切换走覆盖式短距滑入零 alpha）；子路由归族不算 Tab。 */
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
            tabToTab -> NavKind.TAB_COVER
            isPop -> NavKind.POP
            else -> NavKind.PUSH
        }
        val durationMs = when {
            isPredictive -> StMotion.navPredictiveSettleMs
            tabToTab -> StMotion.navTabCoverMs
            else -> StMotion.navPushMs
        }
        val slideFraction = when {
            reducedMotion -> 0f
            isPredictive -> StMotion.navPredictiveSlideFraction
            tabToTab -> StMotion.navTabCoverSlideFraction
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
        // Tab 覆盖式零 alpha（2026-12-28 二次拍板，修浅色模式顺序淡变残影）：
        // 新页不透明自右滑入盖住旧页，旧页原地静止——任意帧仅一页可见，前景零叠印
        // 从机制上根除。推翻同日上午「顺序淡变」方案：深色实证有效（墨量 0.1204→0.0081）
        // 但浅色卡片 #ECEFF1 对背景 #FEF7FF 仅 ΔL≈3.7，每页各 60ms 半透明期的卡片
        // 轮廓肉眼可察（真机连拍 c12/c14/c15 帧双页文字叠印实证）——顺序淡变零时间
        // 重叠数学成立≠视觉无残影。覆盖式与 Push/Pop 同保障机制（TARGET_COVER），
        // 位移 22% 屏宽短于 Push 的 30%（高频操作克制）。reduced motion 仍走零位移淡变。
        val fadeDurationMs = durationMs
        val enterDelayMs = 0
        // reduced motion 形态降级=「去位移保淡变」（与 Push/Pop 同口径）：Tab 覆盖式
        // 在 reducedMotion 下保留 fade（slideFraction 已归 0 → targetSlide=NONE，位移自动去）。
        val keepFade = !(isPredictive || (tabToTab && !reducedMotion))
        // predictive 覆盖式零 alpha：上层不透明滑入 + 下层静止，两页均不做 fade（2026-11-23 拍板）。
        return NavTransitionSpec(
            kind = kind,
            durationMs = durationMs,
            targetSlide = targetSlide,
            targetSlideFraction = slideFraction,
            targetFadeIn = keepFade,
            initialFadeOut = keepFade,
            initialAlpha = initialAlpha,
            fadeDurationMs = fadeDurationMs,
            enterDelayMs = enterDelayMs,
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

    /**
     * 顶栏标题淡变总时长（纯函数，2026-12-28 修「协同日程→日程」等跨族 PUSH/POP 顶栏残影）：
     * 顶栏淡变时序须跟随内容转场语义——Tab 平级 240ms（与内容 navTabCoverMs 同窗，
     * 2026-12-28 五次拍板内容转场 160→240 后同步）、层级子路由 220ms（与内容 navPushMs 同窗）。
     * 旧版写死 120ms 只对 Tab 成立，PUSH/POP 内容 220ms 时顶栏先完事 → 旧标题在内容已就位后
     * 残留半透明残像（真机实证 f04 帧顶栏「协同日程」淡影）。两档均顺序淡变（半程淡出+半程淡入，
     * 两标题前景零时间重叠=不叠印；同时淡变致交叉淡化共存，12-28 已实证否）。
     *
     * @param isTabLevel 目标路由是否顶层 Tab（ShellTopBarKind.TAB）；false=BACK/CLOSE 层级子路由
     * @return 淡变总时长 ms（壳层取半程做 fadeOut + 半程 delay 的 fadeIn）
     */
    fun topBarFadeMs(isTabLevel: Boolean): Int = if (isTabLevel) StMotion.navTabCoverMs else StMotion.navPushMs
}
