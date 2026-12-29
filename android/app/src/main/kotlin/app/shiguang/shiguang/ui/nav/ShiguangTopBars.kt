package app.shiguang.shiguang.ui.nav

/**
 * 壳层恒驻顶栏键（C 方案 2026-11-24 拍板）：TopAppBar 恒挂载于壳层 Scaffold，
 * 内容按路由键纯 fade（时长经 [ShiguangNavMotion.topBarFadeMs] 跟随内容转场语义：
 * Tab 240ms / 层级 220ms）切换——高度全程恒定
 * （M3 内置 statusBars 避让），Scaffold padding.top 无瞬变，Tab↔子路由转场
 * 只剩 NavHost 内的页面动效（cover/slide），「切换在跳」整类消除。
 *
 * 决策纯数据（JVM 可测，同 [ShiguangNavMotion] 口径）：[ShiguangTopBars.resolve]
 * 把 destination.route 映射为 [ShellTopBarSpec]；动态标题/actions（PlanDetail
 * 编辑态、时间轴便签、决策画板、会员日历好友入口等）由壳层按 [ShellTopBarSpec.key]
 * 渲染——页面不再自带 TopAppBar，也不再有条件 statusBars padding。
 */
enum class ShellTopBarKind {
    /** 主三 Tab：无导航钮。 */
    TAB,

    /** 层级子路由：ArrowBack → popBackStack（含原无返回键页面的统一补齐）。 */
    BACK,

    /** 模态关闭语义（仅 Update 页保留原 Close 图标，行为同为 popBackStack）。 */
    CLOSE,
}

data class ShellTopBarSpec(
    /** AnimatedContent targetState 键（=路由主名，壳层渲染分支依据）。 */
    val key: String,
    val kind: ShellTopBarKind,
    /** 静态标题（PlanDetail 编辑态动态标题由壳层覆盖为「编辑计划」）。 */
    val title: String,
)

object ShiguangTopBars {
    const val KEY_TAB_TODAY = "Today"
    const val KEY_TAB_PLANS = "Plans"
    const val KEY_TAB_SETTINGS = "Settings"
    const val KEY_PLAN_DETAIL = "PlanDetail"
    const val KEY_PLAN_BACKGROUND = "PlanBackground"
    const val KEY_PLAN_FACTS = "PlanFacts"
    const val KEY_RHYTHM = "RhythmSettings"
    const val KEY_EXCEPTIONS = "ExceptionsSettings"
    const val KEY_PREFS = "PrefsSettings"
    const val KEY_UPDATE = "Update"
    const val KEY_MCP_DEBUG = "McpDebug"
    const val KEY_ACCOUNT = "Account"
    const val KEY_COLLAB_SCAN = "CollabScan"
    const val KEY_COLLAB_FRIENDS = "CollabFriends"
    const val KEY_COLLAB_MEMBER_CALENDAR = "CollabMemberCalendar"
    const val KEY_COLLAB_DECISION = "CollabDecisionMatrix"
    const val KEY_COLLAB_COMPOSE = "CollabComposeBundle"
    const val KEY_COLLAB_TIMELINE = "CollabAuditTimeline"
    const val KEY_COLLAB_MYQR = "CollabMyQr"
    const val KEY_COLLAB_SAFETY = "CollabSafetyNumber"
    const val KEY_COLLAB_CANVAS = "CollabCanvas"

    private const val ROUTE_PREFIX = "app.shiguang.shiguang.ui.nav.ShiguangRoute."

    /** 顶栏表登记的全部路由主名（供归族层联合对拍，新增路由须同步 ShellRouteFamily）。 */
    val routeKeys: Set<String> get() = TABLE.keys

    private val TABLE = mapOf(
        KEY_TAB_TODAY to ShellTopBarSpec(KEY_TAB_TODAY, ShellTopBarKind.TAB, "日程"),
        KEY_TAB_PLANS to ShellTopBarSpec(KEY_TAB_PLANS, ShellTopBarKind.TAB, "清单"),
        KEY_TAB_SETTINGS to ShellTopBarSpec(KEY_TAB_SETTINGS, ShellTopBarKind.TAB, "设置"),
        KEY_PLAN_DETAIL to ShellTopBarSpec(KEY_PLAN_DETAIL, ShellTopBarKind.BACK, "计划详情"),
        KEY_PLAN_BACKGROUND to ShellTopBarSpec(KEY_PLAN_BACKGROUND, ShellTopBarKind.BACK, "背景"),
        KEY_PLAN_FACTS to ShellTopBarSpec(KEY_PLAN_FACTS, ShellTopBarKind.BACK, "随行凭证"),
        KEY_RHYTHM to ShellTopBarSpec(KEY_RHYTHM, ShellTopBarKind.BACK, "一周节奏"),
        KEY_EXCEPTIONS to ShellTopBarSpec(KEY_EXCEPTIONS, ShellTopBarKind.BACK, "假期与出行"),
        KEY_PREFS to ShellTopBarSpec(KEY_PREFS, ShellTopBarKind.BACK, "排程偏好"),
        KEY_UPDATE to ShellTopBarSpec(KEY_UPDATE, ShellTopBarKind.CLOSE, "更新"),
        KEY_MCP_DEBUG to ShellTopBarSpec(KEY_MCP_DEBUG, ShellTopBarKind.BACK, "MCP 服务"),
        KEY_ACCOUNT to ShellTopBarSpec(KEY_ACCOUNT, ShellTopBarKind.BACK, "协同账号"),
        KEY_COLLAB_SCAN to ShellTopBarSpec(KEY_COLLAB_SCAN, ShellTopBarKind.BACK, "扫一扫建联"),
        KEY_COLLAB_FRIENDS to ShellTopBarSpec(KEY_COLLAB_FRIENDS, ShellTopBarKind.BACK, "好友"),
        KEY_COLLAB_MEMBER_CALENDAR to ShellTopBarSpec(KEY_COLLAB_MEMBER_CALENDAR, ShellTopBarKind.BACK, "协同日程"),
        KEY_COLLAB_DECISION to ShellTopBarSpec(KEY_COLLAB_DECISION, ShellTopBarKind.BACK, "决策"),
        KEY_COLLAB_COMPOSE to ShellTopBarSpec(KEY_COLLAB_COMPOSE, ShellTopBarKind.BACK, "发起协同"),
        KEY_COLLAB_TIMELINE to ShellTopBarSpec(KEY_COLLAB_TIMELINE, ShellTopBarKind.BACK, "时间轴"),
        KEY_COLLAB_MYQR to ShellTopBarSpec(KEY_COLLAB_MYQR, ShellTopBarKind.BACK, "我的名片"),
        KEY_COLLAB_SAFETY to ShellTopBarSpec(KEY_COLLAB_SAFETY, ShellTopBarKind.BACK, "核对安全码"),
        KEY_COLLAB_CANVAS to ShellTopBarSpec(KEY_COLLAB_CANVAS, ShellTopBarKind.BACK, "排期画板"),
    )

    /**
     * destination.route → 顶栏键。destRoute 为 null/空（首帧 currentBackStackEntry
     * 未就绪）回落 Today 形态（startDestination=Today，初始态即正确）；
     * 未知路由保守回落无标题 TAB（不可达防御，不猜返回键）。
     */
    fun resolve(destRoute: String?): ShellTopBarSpec {
        if (destRoute.isNullOrEmpty()) return TABLE.getValue(KEY_TAB_TODAY)
        val name = if (destRoute.startsWith(ROUTE_PREFIX)) destRoute.removePrefix(ROUTE_PREFIX) else destRoute
        return TABLE[name]
            ?: TABLE.entries.firstOrNull { name.startsWith(it.key) }?.value
            ?: ShellTopBarSpec(name, ShellTopBarKind.TAB, "")
    }
}
