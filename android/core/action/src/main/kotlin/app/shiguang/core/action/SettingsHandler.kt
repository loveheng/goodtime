package app.shiguang.core.action

import app.shiguang.core.model.SettingsKeys
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * 设置域命令处理器（audit-hardening B5 自 ResidualHandler 按域拆分——机械搬运零逻辑
 * 改动）：update_settings（键注册制：未知键拒/分键校验/null=清键）+ update_fixed_slots
 * （整批原子替换）。键注册表 = SettingsKeys.ALL（新增设置键须先注册）。
 */
internal class SettingsHandler(private val repo: BridgeRepositoryPort) {

    // ---- update_settings（键注册制：未知键拒 / 分键校验 / null=清键；uiOnly 五键边界在 gate）----

    suspend fun updateSettings(cmd: ScheduleCommand.UpdateSettings): CommandResult {
        val toSet = LinkedHashMap<String, String>()
        val toClear = mutableListOf<String>()
        for ((key, v) in cmd.values) {
            if (!SettingsKeys.ALL.contains(key)) {
                throw ActionException(
                    "未知设置键：$key",
                    ActionErrorCode.INVALID_REQUEST,
                    hint = "合法键：${SettingsKeys.ALL.joinToString(" / ")}",
                )
            }
            if (v is JsonNull) {
                toClear.add(key)
                continue
            }
            when (key) {
                SettingsKeys.WAKE_TIME, SettingsKeys.SLEEP_TIME -> {
                    val n = v.jsonPrimitive.longOrNull
                    if (n == null || n < 0 || n > 1439) {
                        throw ActionException("$key 须为分钟数 0..1439", ActionErrorCode.INVALID_REQUEST)
                    }
                    toSet[key] = n.toString()
                }
                SettingsKeys.MIN_BLOCK_MINUTES, SettingsKeys.DAILY_NEW_BLOCKS_LIMIT -> {
                    val n = v.jsonPrimitive.longOrNull
                    if (n == null || n < 1) {
                        throw ActionException("$key 须为正整数", ActionErrorCode.INVALID_REQUEST)
                    }
                    toSet[key] = n.toString()
                }
                SettingsKeys.FILL_RATE_LIMIT -> {
                    val n = v.jsonPrimitive.longOrNull
                    if (n == null || n < 5 || n > 100) {
                        throw ActionException(
                            "fill_rate_limit 须为百分比 5..100（默认 60，§6「默认可调」）",
                            ActionErrorCode.INVALID_REQUEST,
                        )
                    }
                    toSet[key] = n.toString()
                }
                SettingsKeys.TODAY_ENERGY -> {
                    val s = v.jsonPrimitive.content
                    if (s != "high" && s != "normal" && s != "low") {
                        throw ActionException(
                            "today_energy 须为 high/normal/low（三档手动点选，永不接传感器 §6）",
                            ActionErrorCode.INVALID_REQUEST,
                        )
                    }
                    toSet[key] = s
                }
                SettingsKeys.USER_RULES, SettingsKeys.WEATHER_LOCATION, SettingsKeys.IDENTITY_PROMPT ->
                    toSet[key] = v.jsonPrimitive.content
                SettingsKeys.NAV_AUTO_HIDE -> {
                    val s = v.jsonPrimitive.content
                    if (s != "true" && s != "false") {
                        throw ActionException(
                            "nav_auto_hide 须为 true/false（下滑隐藏导航栏开关，ui-design §3.1）",
                            ActionErrorCode.INVALID_REQUEST,
                        )
                    }
                    toSet[key] = s
                }
                SettingsKeys.THEME_MODE -> {
                    val s = v.jsonPrimitive.content
                    if (s != "system" && s != "light" && s != "dark") {
                        throw ActionException(
                            "theme_mode 须为 system/light/dark（外观三档，ui-spec §0.3/§0.5）",
                            ActionErrorCode.INVALID_REQUEST,
                        )
                    }
                    toSet[key] = s
                }
                SettingsKeys.EXCEPTIONS -> {
                    val decoded = if (v is JsonPrimitive && v.isString) Json.parseToJsonElement(v.content) else v
                    if (decoded !is JsonArray) {
                        throw ActionException(
                            "exceptions 须为 JSON 数组（[{start,end,label?}]，§13 旅行模式）",
                            ActionErrorCode.INVALID_REQUEST,
                        )
                    }
                    toSet[key] = decoded.toString()
                }
            }
        }
        repo.settingsSet(buildJsonObject { toSet.forEach { (k, s) -> put(k, s) } })
        for (k in toClear) repo.settingsClear(k)
        val fresh = repo.settingsAll()
        return CommandResult(op = cmd.op, note = "设置已更新", data = buildJsonObject { put("settings", fresh) })
    }

    // ---- update_fixed_slots（整批原子替换；name/weekdays/起止三检，Dart 逐字）--------

    suspend fun updateFixedSlots(cmd: ScheduleCommand.UpdateFixedSlots): CommandResult {
        for (s in cmd.slots) {
            if (s.name.isBlank()) {
                throw ActionException("fixed_slot name 不能为空", ActionErrorCode.INVALID_REQUEST)
            }
            if (s.weekdays.isEmpty() || s.weekdays.any { it < 1 || it > 7 }) {
                throw ActionException(
                    "「${s.name}」weekdays 非法：须为 1..7 的 ISO 星期（1=周一）",
                    ActionErrorCode.INVALID_REQUEST,
                    hint = "工作日/周末两套模板 = 不同 weekday 集合的行并存（§4）",
                )
            }
            if (s.startMin < 0 || s.startMin > 1439 || s.endMin < 1 || s.endMin > 1440 || s.startMin == s.endMin) {
                throw ActionException(
                    "「${s.name}」起止非法（start 0..1439 / end 1..1440 / 不可零长）",
                    ActionErrorCode.INVALID_REQUEST,
                )
            }
        }
        repo.replaceFixedSlots(JsonArray(cmd.slots.map { s ->
            buildJsonObject {
                s.id?.let { put("id", it) }
                put("name", s.name)
                put("weekdays", JsonArray(s.weekdays.map { JsonPrimitive(it) }))
                put("start_min", s.startMin)
                put("end_min", s.endMin)
            }
        }))
        val slots = repo.listFixedSlots()
        return CommandResult(
            op = cmd.op,
            data = buildJsonObject { put("slots", slots) },
            note = "一周节奏已整单替换（${(slots as? JsonArray)?.size ?: 0} 项）",
        )
    }
}
