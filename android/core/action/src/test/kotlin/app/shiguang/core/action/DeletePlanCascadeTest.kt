package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A3 回归钉（audit-hardening P0，2026-12-27 用户定稿：方案 A 补全既有拍板级联 +
 * 子树整体删除）：delete_plan 必须单事务级联——①背景销毁（§391 拍板，外键 NO ACTION
 * 护栏保留、否决 DDL CASCADE）②artifacts detach（§392 拍板，plan_id→NULL 凭证保留）
 * ③blocks 解绑（FK 转可读：块自持 label、plan 回落清单态，与 §293 熔断同构）
 * ④子树计划叶先删除（parent_id 自引用 FK 安全），无关计划/全局背景不波及。
 * 修复前形态：仅 requirePlan+deleteRow 单行删——被引用计划直接 FOREIGN KEY
 * constraint failed（或测试库 FK 关闭时留孤儿行），注释宣称的级联语义从未落地。
 */
class DeletePlanCascadeTest {

    private data class Fx(
        val repo: NativeSqlRepository,
        val residual: ResidualHandler,
        val planA: String,
        val planA1: String,
        val planB: String,
        val artBoundId: String,
    )

    private suspend fun fixture(): Fx {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        val residual = ResidualHandler(repo)
        val a = repo.addPlan(buildJsonObject { put("title", "父计划") })
        val aId = (a["id"] as JsonPrimitive).content
        val a1 = repo.addPlan(buildJsonObject { put("title", "子计划"); put("parent_id", aId) })
        val a1Id = (a1["id"] as JsonPrimitive).content
        val b = repo.addPlan(buildJsonObject { put("title", "无关计划") })
        val bId = (b["id"] as JsonPrimitive).content
        repo.addBlock(buildJsonObject {
            put("date", "2027-01-05"); put("start_min", 540); put("end_min", 600)
            put("plan_id", aId); put("label", "父块"); put("status", "proposed"); put("source", "ai")
        })
        repo.addBlock(buildJsonObject {
            put("date", "2027-01-05"); put("start_min", 600); put("end_min", 660)
            put("plan_id", a1Id); put("label", "子块"); put("status", "proposed"); put("source", "ai")
        })
        repo.addBackground(buildJsonObject {
            put("scope", "plan"); put("plan_id", aId); put("content", "父背景")
        })
        repo.addBackground(buildJsonObject {
            put("scope", "plan"); put("plan_id", a1Id); put("content", "子背景")
        })
        repo.addBackground(buildJsonObject { put("scope", "global"); put("content", "全局背景") })
        val art = repo.addArtifact(buildJsonObject {
            put("category", "structured"); put("source_kind", "verbal"); put("state", "structured")
            put("origin", "chat"); put("title", "父凭证"); put("payload", """{"v":1}""")
            put("attachments", "[]"); put("captured_by", "me"); put("plan_id", aId)
        }, bindBlockId = null)
        repo.addArtifact(buildJsonObject {
            put("category", "structured"); put("source_kind", "verbal"); put("state", "structured")
            put("origin", "chat"); put("title", "无主凭证"); put("payload", """{"v":1}""")
            put("attachments", "[]"); put("captured_by", "me")
        }, bindBlockId = null)
        val artId = (art["id"] as JsonPrimitive).content
        return Fx(repo, residual, aId, a1Id, bId, artId)
    }

    private suspend fun planIds(repo: NativeSqlRepository): Set<String> =
        (repo.listPlans(includeArchived = true) as JsonArray)
            .mapNotNull { (it as JsonObject)["id"]?.jsonPrimitive?.contentOrNull }
            .toSet()

    @Test
    fun `级联删除-背景销毁-detach-解绑-子树`() = runTest {
        val fx = fixture()
        fx.residual.deletePlan(ScheduleCommand.DeletePlan(id = fx.planA))
        // ④ 子树计划全删（本计划+子计划），无关计划不波及
        val remaining = planIds(fx.repo)
        assertTrue(fx.planA !in remaining && fx.planA1 !in remaining, "本计划与子计划应删除")
        assertTrue(fx.planB in remaining, "无关计划不应被波及")
        // ① 背景销毁：子树内计划背景全删，global 背景保留
        val bgs = (fx.repo.listBackgrounds() as JsonArray).map {
            (it as JsonObject)["content"]?.jsonPrimitive?.contentOrNull
        }
        assertTrue(bgs.none { it == "父背景" || it == "子背景" }, "子树内计划背景应销毁")
        assertTrue(bgs.contains("全局背景"), "global 背景不应被波及")
        // ③ blocks 解绑可读：块保留、plan_id→NULL、label 自持
        val blocks = fx.repo.blocksOnDate("2027-01-05") as JsonArray
        assertEquals(2, blocks.size, "块应保留（解绑而非删除）")
        val labels = blocks.map { (it as JsonObject)["label"]?.jsonPrimitive?.contentOrNull }
        assertTrue(labels.contains("父块") && labels.contains("子块"), "label 应自持可读")
        assertTrue(blocks.all { (it as JsonObject)["plan_id"] is JsonNull }, "plan_id 应解绑")
        // ② artifacts detach：凭证保留、plan_id→NULL
        val art = fx.repo.artifactById(fx.artBoundId)
        assertTrue(art != null, "凭证应保留（detach 而非删除）")
        assertTrue(art!!["plan_id"] is JsonNull || art["plan_id"] == null, "凭证 plan_id 应 detach")
        assertEquals("父凭证", art["title"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun `删不存在的计划报 not_found`() = runTest {
        val fx = fixture()
        val e = assertFailsWith<ActionException> {
            fx.residual.deletePlan(ScheduleCommand.DeletePlan(id = "no-such-plan"))
        }
        assertEquals(ActionErrorCode.NOT_FOUND, e.code)
    }
}
