package app.shiguang.core.action

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * 单次装载作用域读缓存（perf-read-scope）：一次 `loadScheduleDay` 装配内共享
 * `settingsAll` 与 `listPlansRaw(false, null)` 快照，消除 [ScheduleQueries] 多个
 * 派生查询与页面装配对同一读面的重复全表读。
 *
 * 生命周期 = 单次装载（调用方每次 new，不跨 revision、不跨装载）——与「revision
 * 驱动每次重载」语义一致，零脏读面；单次作用域内串行访问，无并发锁需求（K3）。
 */
class LoadScope(private val repo: BridgeRepositoryPort) {
    private var settingsAllCache: JsonObject? = null
    private var plansRawCache: JsonElement? = null

    suspend fun settingsAll(): JsonObject =
        settingsAllCache ?: repo.settingsAll().also { settingsAllCache = it }

    /** 仅缓存 includeArchived=false 且 parentId=null 的清单默认视图（三处派生查询同形）。 */
    suspend fun listPlansRaw(includeArchived: Boolean = false, parentId: String? = null): JsonElement =
        if (!includeArchived && parentId == null) {
            plansRawCache ?: repo.listPlansRaw(false, null).also { plansRawCache = it }
        } else {
            repo.listPlansRaw(includeArchived, parentId)
        }
}
