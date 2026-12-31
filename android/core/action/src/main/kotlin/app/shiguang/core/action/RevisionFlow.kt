package app.shiguang.core.action

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.take

/** 变更刷新面消费端静默合并窗（分片2/2a）：80ms 足以合并同一命令批次内毫秒级连续
 *  写（批量 CAS / 草稿三字段），又低于点击刷新的可感知延迟阈值。 */
const val REVISION_COALESCE_MS: Long = 80L

/**
 * 变更刷新面消费端合并（perf-read-scope 分片2 / 2a）：首帧即时放行（守启动 <2s 与
 * 闸门即时翻转），此后连续 revision bump 在静默 [quietMs] 后只放行末值——把一批写
 * （批量确认逐条 CAS / 快记草稿即写即存 / 复合写）合并为一次 VM 重载，降写放大。
 *
 * 不动仓储 `revision` 计数契约（RepositoryRevisionTest 逐写 +1 语义不变）；本操作符
 * 纯消费端、无全局状态（K6）、无并发锁（K3）。
 */
fun Flow<Long>.coalesceRevision(quietMs: Long = REVISION_COALESCE_MS): Flow<Long> {
    val src = distinctUntilChanged()
    return merge(src.take(1), src.drop(1).debounce(quietMs))
}
