package app.shiguang.shiguang

/**
 * app-debug-bridge 0.5.5 接入：采集器页名 → 原生路由白名单页名归一（纯函数，JVM 单测可覆盖）。
 *
 * 像素基线 manifest / 走查脚本使用采集期页名（friends / scan / decision_matrix …），
 * 宿主 DebugRouteRegistry 登记的是 collab_ 前缀页名——差异集中在此一份，避免
 * nav / navigate 两条动作分支各自维护导致漂移。未登记页名原样透传。
 */
object DebugBridgeNavContract {

    val pageAliases: Map<String, String> = mapOf(
        "friends" to "collab_friends",
        "member_calendar" to "collab_member_calendar",
        "my_qr" to "collab_my_qr",
        "safety_number" to "collab_safety_number",
        "compose_bundle" to "collab_compose_bundle",
        "audit_timeline" to "collab_audit_timeline",
        "decision_matrix" to "collab_decision_matrix",
        "collab_canvas" to "collab_canvas",
        "scan" to "collab_scan",
    )

    fun resolvePage(raw: String?): String? = raw?.let { pageAliases[it] ?: it }
}
