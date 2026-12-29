package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ScheduleDay
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * reflow_squeeze 挤压重算 + restore_reflow 整体还原对拍（audit-hardening #2，
 * §7 水流模型；JdbcSqlStore 真库，镜像 PanicReflowTest 范式）。
 *
 * 语义口径（2026-12-29 拍板 A+B 双判 + 填充率红线 60% + 单钮整体回滚）：
 * - A 总量：AI 可动块总时长 > 当日预算（available×60%）；
 * - B 重叠：focus 块（新放置/顺延块窗口）与 AI 可动块窗口相交；
 * - 任一命中进三级阻尼贪心（牺牲顺序=startMin 降序；spark 优先于 melted；庆祝豁免）；
 * - **总量未超时留白吸收（设计①）——撞块但预算充足不动块（whitespace absorbs）**；
 * - undo 预像（§7「可一键撤销」）：重算前字段值 + 重算后 version 作 CAS 基准；
 * - restore_reflow 逐块 CAS 还原，版本漂移整单拒（原子纪律同 panic_clear）。
 *
 * 预算基准：wake=420/sleep=1380 → available（空 occupied）=960 → budget=576。
 * 块 seed 日期取真时钟（与实现同构造，跨午夜稳健）。
 */
class ReflowSqueezeTest {

    private suspend fun freshRepo(): NativeSqlRepository {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        return NativeSqlRepository(store)
    }

    /** 与实现同构造的作息日今日（wake=420 默认 envelope 前提）。 */
    private fun todayIso(): String = ScheduleDay.isoDate(ScheduleDay.scheduleDayOf(LocalDateTime.now(), 420))

    private suspend fun fixture(): Pair<NativeSqlRepository, ScheduleOpsHandler> {
        val repo = freshRepo()
        repo.settingsSet(buildJsonObject {
            put("wake_time", JsonPrimitive("420"))
            put("sleep_time", JsonPrimitive("1380"))
        })
        return Pair(repo, ScheduleOpsHandler(repo))
    }

    private suspend fun seedBlock(
        repo: NativeSqlRepository,
        startMin: Int,
        endMin: Int,
        status: String = "proposed",
        source: String = "ai",
        pinned: Boolean = false,
        isCelebration: Boolean = false,
        planId: String? = null,
    ): JsonObject = repo.addBlock(buildJsonObject {
        put("date", todayIso())
        put("start_min", startMin)
        put("end_min", endMin)
        put("status", status)
        put("source", source)
        put("pinned", if (pinned) 1 else 0)
        put("is_celebration", if (isCelebration) 1 else 0)
        if (planId != null) put("plan_id", planId)
    })

    private suspend fun seedPlan(repo: NativeSqlRepository, minViable: String?): JsonObject = repo.addPlan(buildJsonObject {
        put("title", "计划")
        if (minViable != null) put("min_viable_action", minViable)
    })

    private fun idOf(b: JsonObject): String = b["id"]!!.let { (it as JsonPrimitive).content }
    private fun planIdOf(p: JsonObject): String? = p["id"]?.let { (it as JsonPrimitive).content }

    // ---- A+B 双判 ----------------------------------------------------------------

    @Test
    fun `留白区插入无感——总量未超且无重叠不触发`() = runTest {
        val (repo, ops) = fixture()
        // 两个小 AI 块（共 120 ≤ 576），focus 块插 1200–1230（留白区，无重叠）
        seedBlock(repo, 600, 660)
        seedBlock(repo, 700, 760)
        val r = ops.reflowSqueeze(todayIso(), 1200, 1230)
        assertNull(r, "留白区插入且总量未超——不打扰（返回 null）")
        val blocks = (repo.blocksOnDate(todayIso()) as JsonArray).map { it as JsonObject }
        assertTrue(blocks.all { it["status"] == JsonPrimitive("proposed") }, "零动作")
    }

    @Test
    fun `撞块但预算充足——留白吸收无动作（设计①淹没留白）`() = runTest {
        val (repo, ops) = fixture()
        // 90min AI 块（600–690），总量 90 ≤ 576（A 不命中）。
        // focus 650–700 与其重叠（B 命中）→ 进重算，但总量未超 → 贪心零动作 → null。
        val b = seedBlock(repo, 600, 690, planId = planIdOf(seedPlan(repo, "读 1 页")))
        val r = ops.reflowSqueeze(todayIso(), 650, 700)
        assertNull(r, "撞块但总量未超预算——留白吸收（设计①），不动块")
        val fresh = repo.blockById(idOf(b)!!)!!
        assertEquals("proposed", fresh["status"]!!.let { (it as JsonPrimitive).content }, "块原样 proposed")
        assertEquals(690L, fresh["end_min"]!!.let { (it as JsonPrimitive).longOrNull }, "end_min 不变")
    }

    @Test
    fun `总量超预算触发——三级阻尼收敛（melt 最晚块即停，庆祝豁免）`() = runTest {
        val (repo, ops) = fixture()
        // 三个 200min AI 块（共 600 > 576）。A 命中。牺牲顺序=startMin 降序 [1040,820,600]：
        // melt 1040（200，无 plan 无 minViable）→ alive 400 ≤ 576 → 停。820/600 原样。
        val celeb = seedBlock(repo, 1300, 1380, isCelebration = true) // 庆祝豁免（不入 movable）
        seedBlock(repo, 600, 800, planId = planIdOf(seedPlan(repo, "读 1 页")))
        seedBlock(repo, 820, 1020)
        seedBlock(repo, 1040, 1240)
        seedBlock(repo, 1300, 1380, isCelebration = true)
        val r = ops.reflowSqueeze(todayIso(), 0, 1) // focus 无重叠，纯 A 触发
        assertNotNull(r, "总量超预算触发")
        val data = r!!.data!!
        assertEquals(1, (data["melted"] as JsonArray).size, "melt 最晚一块即收敛")
        assertEquals(0, (data["sparked"] as JsonArray).size, "一块 melted 即达预算，无需 spark")
        val celebFresh = repo.blockById(idOf(celeb)!!)!!
        assertEquals("proposed", celebFresh["status"]!!.let { (it as JsonPrimitive).content }, "庆祝块豁免原样")
        assertEquals(1, (data["undo"] as JsonArray).size, "undo 预像含被 melt 块")
    }

    @Test
    fun `撞块且超预算——触发阻尼（spark 压为火种）`() = runTest {
        val (repo, ops) = fixture()
        // 600min AI 块（600–1200，> 576）带 min_viable。focus 650–700 撞块（B）+ 超预算（A）。
        val b = seedBlock(repo, 600, 1200, planId = planIdOf(seedPlan(repo, "读 1 页")))
        val r = ops.reflowSqueeze(todayIso(), 650, 700)
        assertNotNull(r, "撞块且超预算触发")
        val data = r!!.data!!
        assertEquals(1, (data["sparked"] as JsonArray).size, "600min 块压为火种")
        assertEquals(0, (data["melted"] as JsonArray).size, "预算未破不融化")
        val fresh = repo.blockById(idOf(b)!!)!!
        assertEquals(615L, fresh["end_min"]!!.let { (it as JsonPrimitive).longOrNull }, "spark 缩为 start+15")
        assertEquals("spark", fresh["execution_quality"]!!.let { (it as JsonPrimitive).content })
    }

    // ---- undo 预像 + restore_reflow CAS 还原 ------------------------------------

    @Test
    fun `undo 预像完整且 restore_reflow 整体还原`() = runTest {
        val (repo, ops) = fixture()
        val b = seedBlock(repo, 600, 1200, planId = planIdOf(seedPlan(repo, "读 1 页")))
        val r = ops.reflowSqueeze(todayIso(), 0, 1)!! // 无重叠，纯 A（600>576）→ spark
        val undoArr = r.data!!["undo"] as JsonArray
        assertEquals(1, undoArr.size)
        val spec = undoArr[0] as JsonObject
        // 预像=重算前字段值：status=proposed / end_min=1200 / quality=full
        assertEquals("proposed", spec["status"]!!.let { (it as JsonPrimitive).content })
        assertEquals(1200L, spec["end_min"]!!.let { (it as JsonPrimitive).longOrNull })
        assertEquals("full", spec["execution_quality"]!!.let { (it as JsonPrimitive).content })
        val casVersion = spec["cas_version"]!!.let { (it as JsonPrimitive).longOrNull }!!
        // 重算后块 version=原+1，cas_version 与之相等（addBlock version=0 → 重算后=1）
        val fresh = repo.blockById(idOf(b)!!)!!
        assertEquals(casVersion, fresh["version"]!!.let { (it as JsonPrimitive).longOrNull })

        val restored = ops.restoreReflow(
            ScheduleCommand.RestoreReflow(
                blocks = listOf(
                    ScheduleCommand.ReflowRestoreSpec(
                        id = spec["id"]!!.let { (it as JsonPrimitive).content },
                        status = spec["status"]!!.let { (it as JsonPrimitive).content },
                        endMin = spec["end_min"]!!.let { (it as JsonPrimitive).longOrNull }!!,
                        executionQuality = spec["execution_quality"]!!.let { (it as JsonPrimitive).content },
                        casVersion = casVersion,
                    ),
                ),
            ),
        )
        assertEquals("已撤销重算：1 项恢复原状", restored.note)
        val after = repo.blockById(idOf(b)!!)!!
        assertEquals(1200L, after["end_min"]!!.let { (it as JsonPrimitive).longOrNull }, "end_min 还原")
        assertEquals("full", after["execution_quality"]!!.let { (it as JsonPrimitive).content }, "quality 还原")
        assertEquals("proposed", after["status"]!!.let { (it as JsonPrimitive).content }, "status 还原")
    }

    @Test
    fun `restore_reflow 版本漂移整单拒 VERSION_CONFLICT`() = runTest {
        val (repo, ops) = fixture()
        val b = seedBlock(repo, 600, 1200, planId = planIdOf(seedPlan(repo, "读 1 页")))
        val r = ops.reflowSqueeze(todayIso(), 0, 1)!! // spark → version=1
        val spec = (r.data!!["undo"] as JsonArray)[0] as JsonObject
        val casVersion = spec["cas_version"]!!.let { (it as JsonPrimitive).longOrNull }!!
        // 模拟并发修改：patchBlock bump version（1→2），cas_version=1 失效
        repo.patchBlock(idOf(b)!!, buildJsonObject { put("status", "confirmed") }, null)
        val e = assertFailsWith<ActionException> {
            ops.restoreReflow(
                ScheduleCommand.RestoreReflow(
                    blocks = listOf(
                        ScheduleCommand.ReflowRestoreSpec(
                            id = spec["id"]!!.let { (it as JsonPrimitive).content },
                            status = "proposed", endMin = 1200L,
                            executionQuality = "full", casVersion = casVersion,
                        ),
                    ),
                ),
            )
        }
        assertEquals(ActionErrorCode.VERSION_CONFLICT, e.code)
    }

    @Test
    fun `restore_reflow 空 blocks 拒 INVALID_REQUEST`() = runTest {
        val (_, ops) = fixture()
        val e = assertFailsWith<ActionException> {
            ops.restoreReflow(ScheduleCommand.RestoreReflow(blocks = emptyList()))
        }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e.code)
    }

    // ---- legacy 零波及 + CommandHandler 挂接 ------------------------------------

    @Test
    fun `legacy 零波及——reflow_day 非低档仍短路`() = runTest {
        val (repo, ops) = fixture()
        seedBlock(repo, 600, 690)
        val r = ops.reflowDay(ScheduleCommand.ReflowDay())
        assertEquals("当前电量非低档，无需降档重算", r.note, "reflow_day 电量门不变")
    }

    @Test
    fun `CommandHandler-execute place 触发挤压挂接`() = runTest {
        val (repo, handler) = fixtureHandler()
        // 800min AI 块（600–1400）；place human 块 600–660（撞块 + 入 occupied 压预算）
        seedBlock(repo, 600, 1400)
        val r = handler.execute(
            ScheduleCommand.PlaceBlock(date = todayIso(), startMin = 600, endMin = 660),
            actor = CommandActor.HUMAN,
        )
        assertNotNull(r.data?.get("squeeze_reflow"), "place 挤压命中→data.squeeze_reflow")
        val squeeze = r.data!!["squeeze_reflow"] as JsonObject
        assertNotNull(squeeze["undo"], "挂接携带 undo 预像")
        assertTrue((r.note ?: "").contains("挤压"), "note 含挤压摘要")
    }

    @Test
    fun `CommandHandler-execute 非挤压命令零挂接`() = runTest {
        val (repo, handler) = fixtureHandler()
        seedBlock(repo, 600, 660) // 小块，预算充足
        val proposed = (repo.blocksOnDate(todayIso()) as JsonArray)[0] as JsonObject
        val r = handler.execute(
            ScheduleCommand.ConfirmBlock(id = idOf(proposed)!!, expectedVersion = proposed["version"]!!.let { (it as JsonPrimitive).longOrNull }),
            actor = CommandActor.HUMAN,
        )
        assertNull(r.data?.get("squeeze_reflow"), "非 place/shift 命令零挂接")
    }

    private suspend fun fixtureHandler(): Pair<NativeSqlRepository, CommandHandler> {
        val (repo, _) = fixture()
        return Pair(repo, CommandHandler(repo))
    }
}
