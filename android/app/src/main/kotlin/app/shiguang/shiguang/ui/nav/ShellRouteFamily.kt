package app.shiguang.shiguang.ui.nav

/**
 * 壳层路由归族（纯 JVM 可测，归族型残留的唯一真相）。
 *
 * 2026-11-18「清单跳转页面有残留」真因=子路由未归所属 Tab——`hasRoute` 精确匹配
 * 带参路由失效，底部选中与标题恒落「设置」else 分支。此后归族规则散落在
 * ShiguangAppShell 内联 if 中，与 [ShiguangTopBars] 顶栏表双源易漂移。本件把
 * 底栏选中归族收口为纯函数，并与顶栏表由 [ShellRouteFamilySpecTest] 联合对拍，
 * 杜绝「标题/底栏落错分支」这一类归族型残留复发。
 */
enum class ShellTab { TODAY, PLANS, SETTINGS }

object ShellRouteFamily {
    private const val ROUTE_PREFIX = "app.shiguang.shiguang.ui.nav.ShiguangRoute."

    /** destination.route → 路由主名（兼容带包前缀与裸名，带参路由取前缀段）。 */
    fun nameOf(destRoute: String?): String = when {
        destRoute.isNullOrEmpty() -> ShiguangTopBars.KEY_TAB_TODAY
        destRoute.startsWith(ROUTE_PREFIX) -> destRoute.removePrefix(ROUTE_PREFIX)
        else -> destRoute
    }

    /** 底栏选中归族：子路由归其所属 Tab，不再落「设置」else 分支。 */
    fun tabOf(destRoute: String?): ShellTab {
        val name = nameOf(destRoute)
        return when {
            name == ShiguangTopBars.KEY_TAB_TODAY || name.startsWith("Collab") -> ShellTab.TODAY
            name == ShiguangTopBars.KEY_TAB_PLANS || name.startsWith("Plan") -> ShellTab.PLANS
            else -> ShellTab.SETTINGS
        }
    }

    /** 主 Tab 精确命中（FAB 两 Tab 常驻用；子路由不算 Tab 级）。 */
    fun isPrimaryTab(destRoute: String?): Boolean {
        val name = nameOf(destRoute)
        return name == ShiguangTopBars.KEY_TAB_TODAY || name == ShiguangTopBars.KEY_TAB_PLANS
    }
}
