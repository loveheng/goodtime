package app.shiguang.core.action

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** P2 handler 语义平移·残余（delete_plan/delete_artifact——human 专属生命周期命令；
 *  其余命令已按域拆出：Backgrounds/Facts/Settings/ScheduleOps 四 handler，B5）。 */
class ResidualHandler(private val repo: BridgeRepositoryPort) {

    private suspend fun requirePlan(id: String): JsonObject =
        repo.planById(id) ?: throw ActionException("计划不存在：id=$id", ActionErrorCode.NOT_FOUND)

    private fun jsonToPlans(raw: kotlinx.serialization.json.JsonElement): List<app.shiguang.core.model.Plan> =
        (raw as? JsonArray)?.filterIsInstance<JsonObject>()?.map { app.shiguang.core.model.Plan.fromMap(it) }
            ?: emptyList()

    // ---- delete_plan（human 专属不可逆；A3 级联落地：单事务=子树计划删除+背景销毁
    //      +artifacts detach+blocks 解绑；外键 NO ACTION 护栏保留，否决 DDL CASCADE）--

    suspend fun deletePlan(cmd: ScheduleCommand.DeletePlan): CommandResult {
        requirePlan(cmd.id)
        // 子树集合（A3 定稿 2026-12-27：子树整体删除；内存建树递归全子树，遍历模式
        // 复用 §399 PlanTree 先例——删除语义需全子树，不设其 ≤3 校验上限）
        val all = jsonToPlans(repo.listPlans(includeArchived = true))
        val byParent = all.groupBy { it.parentId }
        val subtree = mutableListOf<String>()
        fun walk(id: String) {
            byParent[id]?.forEach { child -> child.id?.let { walk(it) } }
            subtree.add(id)
        }
        walk(cmd.id)
        val now = System.currentTimeMillis()
        // 单事务级联（§391/§392 拍板补全，audit-hardening A3）：背景销毁→artifacts detach
        // →blocks 解绑→计划叶先删除（parent_id 自引用 FK 安全）；外键 NO ACTION 护栏保留，
        // 否决 DDL CASCADE。JVM 单线程不可注入竞争，原子性靠事务包裹+全量回归守护。
        repo.transaction { txn ->
            for (pid in subtree) {
                txn.delete("backgrounds", where = "plan_id = ?", args = listOf(pid))
            }
            for (pid in subtree) {
                txn.rawUpdate(
                    "UPDATE artifacts SET plan_id = NULL, updated_at = ?, version = version + 1 WHERE plan_id = ?",
                    listOf(now, pid),
                )
            }
            for (pid in subtree) {
                txn.rawUpdate(
                    "UPDATE schedule_blocks SET plan_id = NULL, updated_at = ?, version = version + 1 WHERE plan_id = ?",
                    listOf(now, pid),
                )
            }
            for (pid in subtree) {
                txn.delete("plans", where = "id = ?", args = listOf(pid))
            }
        }
        return CommandResult(
            op = cmd.op,
            targetId = cmd.id,
            data = buildJsonObject { put("deleted_plans", subtree.size) },
            note = "计划已删除（含子树 ${subtree.size} 个计划；背景销毁，凭证与块解绑保留）",
        )
    }

    // ---- delete_artifact（human 专属；AI 无删除权；反向销毁防护）--------------------

    suspend fun deleteArtifact(cmd: ScheduleCommand.DeleteArtifact): CommandResult {
        val existing = repo.artifactById(cmd.id)
            ?: throw ActionException("凭证不存在: ${cmd.id}", ActionErrorCode.NOT_FOUND)
        var demoted = false
        repo.transaction { txn ->
            txn.delete("artifacts", "id = ?", listOf(cmd.id))
            // 反转关联（fact §9.5-6）：置空**所有引用块**的挂载并降格 pinned
            // （1:N 软引用，绝不物理删块——§1.4 反向销毁防护）
            val n = txn.rawUpdate(
                "UPDATE schedule_blocks SET pinned = 0, artifact_id = NULL, version = version + 1, updated_at = ? WHERE artifact_id = ?",
                listOf(System.currentTimeMillis(), cmd.id),
            )
            demoted = n > 0
        }
        return CommandResult(
            op = cmd.op,
            targetId = cmd.id,
            note = if (demoted) "已删除凭证（关联块已解除钉定，日程块保留）" else "已删除凭证",
        )
    }
}
