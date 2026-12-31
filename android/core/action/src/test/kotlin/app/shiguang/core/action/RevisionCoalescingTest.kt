package app.shiguang.core.action

import app.shiguang.core.model.JdbcSqlStore
import app.shiguang.core.model.ShiguangSchema
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 变更刷新面消费端合并（perf-read-scope 分片2 / 2a）：首帧即时放行（守启动与
 * 闸门即时翻转）、连续 bump 静默合并为一次重载、静默后新值继续放行；仓储
 * revision 逐写 +1 计数契约不变。虚拟时间驱动，零真机依赖。
 */
class RevisionCoalescingTest {

    @Test
    fun `首帧即时放行 不引入启动延迟`() = runTest {
        val rev = MutableStateFlow(0L)
        val out = mutableListOf<Long>()
        val job = launch { rev.coalesceRevision().collect { out += it } }
        advanceUntilIdle()
        assertEquals(listOf(0L), out)
        job.cancel()
    }

    @Test
    fun `连续 bump 静默合并 仅放行末值`() = runTest {
        val rev = MutableStateFlow(0L)
        val out = mutableListOf<Long>()
        val job = launch { rev.coalesceRevision().collect { out += it } }
        advanceUntilIdle()
        assertEquals(listOf(0L), out, "首帧即时")

        // 同一命令批次内毫秒级连续写（批量 CAS / 草稿三字段）
        rev.value = 1L
        advanceTimeBy(20)
        rev.value = 2L
        advanceTimeBy(20)
        rev.value = 3L
        advanceTimeBy(REVISION_COALESCE_MS - 1)
        assertEquals(listOf(0L), out, "静默窗未满，中间值全部合并")
        advanceTimeBy(1)
        advanceUntilIdle()
        assertEquals(listOf(0L, 3L), out, "静默后仅放行末值 3")
        job.cancel()
    }

    @Test
    fun `静默后新写另起一帧`() = runTest {
        val rev = MutableStateFlow(0L)
        val out = mutableListOf<Long>()
        val job = launch { rev.coalesceRevision().collect { out += it } }
        advanceUntilIdle()
        rev.value = 1L
        advanceTimeBy(REVISION_COALESCE_MS)
        advanceUntilIdle()
        assertEquals(listOf(0L, 1L), out)

        rev.value = 2L
        advanceTimeBy(REVISION_COALESCE_MS)
        advanceUntilIdle()
        assertEquals(listOf(0L, 1L, 2L), out, "隔窗写入各自放行")
        job.cancel()
    }

    @Test
    fun `仓储 revision 计数契约不变`() = runTest {
        val store = JdbcSqlStore.inMemory()
        ShiguangSchema.createAll(store)
        val repo = NativeSqlRepository(store)
        repeat(3) { repo.settingsSet(buildJsonObject { put("k$it", JsonPrimitive("v")) }) }
        assertEquals(3L, repo.revision.value, "仓储逐写 +1（消费端合并不影响此契约）")
    }
}
