# 拾光（shiguang）

本地持有的日程台账 + MCP 服务 + 确认 UI 的纯原生 Android app（Kotlin + Compose + Gradle-only）。

**一句话定位**：拾光管「还没定但想做的事」，系统日历管「已经定了的事」。日程生成的推理全部交给桌面 AI 客户端经 MCP 完成，**零端侧 LLM**——app 是确定性管家与台账，AI 是排程师，人是终审。

> 粒度定律（第一原则）：用户输入的是概念，日程装的是行动。两者之间隔着一整条细化管道（拆解 + 澄清），这条管道就是这个 app 的核心工作面。

完整设计见 [`docs/design/schedule-app.md`](docs/design/schedule-app.md)。

## 核心特性

- **三表台账**：`plans`（愿望清单，唯一的「家」）/ `fixed_slots`（固定占用，约束而非愿望）/ `schedule_blocks`（日程块实例）。本体（plan）与肉身（block）解耦，承认「一件事 ≠ 一个日程块」。
- **MCP 服务**：手机 app 作为 MCP 服务端。生产通道 = Binder 宿主进程内嵌入（`ShiguangMcpBinderService`，同签名零弹窗）；HTTP 服务仅绑本机回环供 `adb reverse` 内部调试，不对外暴露。十工具面：`list_plans` / `add_plan` / `update_plan` / `get_settings` / `update_settings` / `update_fixed_slots` / `propose_schedule` / `adjust_blocks` / `get_schedule` / `get_history`。
- **确定性中央管家（Housekeeper）**：无 LLM，只做时间驱动的状态迁移（日切、顺延记账、晨间聚合、断流静默保护）。
- **减震器哲学**：填充率红线、呼吸律缓冲、黄金火种、水流模型、中性语言复盘——AI 是用户的减震器，不是工头。
- **应用内自更新**：SHA-256 校验 + 系统安装器 + 更新源持久化（`update/`、`UpdateService` / `ApkInstaller`）。
- **前台保活**：`ShiguangForegroundService` + 闹钟保活，保证 Doze 下 MCP 应答可达。
- **暴露面收口**：MCP 不对外暴露——mDNS 广播与 LAN 直连退役，HTTP 仅 `127.0.0.1` 回环（`adb reverse` 调试）；生产通道走 Binder 宿主。

## 技术栈

| 维度 | 选型 |
|---|---|
| 框架 | Kotlin 2.4.0 + Jetpack Compose（Compose BOM），Android 平台 |
| 构建 | Gradle 9 / AGP 9.2.0（Gradle-only，无 Flutter/Dart 链） |
| 存储 | Android SQLite + SQL 语义层（`:core:model`，分段迁移；JVM 测试用 JDBC 夹具） |
| IPC / 网络 | Binder（MCP 生产通道）、OkHttp（回环 HTTP 与天气投影）、protobuf（中继协议） |
| 加密 | BouncyCastle（AES-256-GCM / X25519 / Argon2id）、Android Keystore + EncryptedSharedPreferences |
| 测试 | JVM 单测（`kotlin.test` / JUnit）+ `test/golden/` 黄金向量跨实现对拍 + arch-guard-kotlin 架构护栏 |

## 项目结构

```
android/
  app/        入口、Compose UI（日程/清单/设置、块浮层、确认卡）、前台服务、Binder MCP、自更新
  core/mcp/   JSON-RPC 框架 + MCP server + 十工具面
  core/model/ 领域模型 + SQLite Schema/迁移 + 加密与中继协议
  core/action/ 命令层（载荷防伪/乐观锁/机器可读拒绝码）+ Housekeeper
  core/tokens/ 设计令牌层（pure JVM，ui-design §1–§3 逐字直译）
docs/          设计文档与域表（SSOT：docs/design/schedule-app.md）
test/golden/   黄金向量只读契约（JVM 单测消费，禁止改向量迁就实现）
test/baseline/ UI 状态矩阵截图基线
context/       epic / 记忆骨架 / 会话断点
scripts/       构建与工具箱脚本（scripts/agent-tools/）
updates/       shiguang-update.json（自更新源描述）
```

## 快速开始

构建一律走 `toolbox run build-apk`（Gradle-only；含 arch-guard-kotlin 架构门槛、版本防降级守卫与产物校验）：

```bash
toolbox run build-apk                 # debug 包（默认）
toolbox run build-apk --release       # release 整包
toolbox run build-apk --install       # 构建并安装到已连接设备
```

### 常用命令速查

```bash
toolbox run build-apk                 # 构建 APK（含架构门槛）
cd android && ./gradlew test          # 全量 JVM 单测（含黄金向量对拍）
toolbox run docs-lint                 # docs/ 文档规范校验
toolbox run panel                     # 会话绑定卡 / 断点恢复
```

## 开发与协作约定

本项目有 AI 协作约定（见 `AGENTS.md`）与项目专属 skill（`shiguang-workflow` / `shiguang-index` / `shiguang-docs`）。

- **设计变更**回 [`docs/design/schedule-app.md`](docs/design/schedule-app.md) §11 拍板台账留痕。
- **界面文案**先入 `ui-design §4` 术语映射 / `ui-pages §9` 文案清单再上屏（零黑话：火种→今日核心、融化→暂缓并收回清单、熔断→遇到突发情况 ...）。
- **docs 改动**跑 `toolbox run docs-lint`（无 toolbox 可跳过）。
- **黄金向量** `test/golden/*.json` 为只读契约，实现漂移时唯一出路是修实现（dev-loop 测试写保护）。
- 用户侧偏好写在明处（`settings.user_rules`），AI 经 `update_settings` 维护，拒绝黑盒猜测。

## 数据模型速览

| 表 | 角色 | 关键字段 |
|---|---|---|
| `plans` | 本体（Soul） | title / spec / notes / open_items / energy_level / tool_required / reward_spec / importance / deadline / parent_id / version |
| `fixed_slots` | 约束 | 星期集合 + 起止 + 名称（工作日/周末双模板） |
| `schedule_blocks` | 肉身（Avatar） | date + start/end / plan_id / label / source / pinned / status / execution_quality / is_day_spark / is_celebration / version |

派生状态（能算出来的绝不存）：当下要做的 / 待安排 / 紧急 / 明确态 / 悬空项目 / 清单三分区。

## 克制负清单（永久不做）

连胜打卡/勋章系统 · 无限层级项目树（深度 ≤3） · 手环/传感器生理同步 · 社交分享/排行榜。守护「轻量台账 + 减震盟友」的核心灵魂。

## 设计文档导航

- `docs/design/schedule-app.md` —— 完整设计（定位、数据模型、MCP 工具面、行为层、管家、UI、边界拍板）
- `docs/` 其余域表与项目数据
- `context/` —— epic / 记忆骨架 / 会话断点
