---
dev-loop: devlog
format: v1
epic: hci-optimization
total-merged: 1
last-merge: 2026-12-27
---

（开发过程日志按行追加：[变更]/[验证]/[note]/[SSOT 修正]；≥5 条自动归并进 memory.md——dev-loop §2）
- [2026-12-28] [变更]: 用户报「设置→日程切换过渡有残影」——Tab 原 120ms Crossfade（新页 fadeIn + 旧页同步 fadeOut）在 `emphasizedDecelerate` 下旧页低 alpha 长尾拖 ~114ms 与新页前景交叉叠印，`navigation-motion-redesign.md` §风险登记项真机确认失败。改 Tab 为顺序淡变（旧页 0–60ms 先 fadeOut、新页 60–120ms 后 fadeIn，前景零重叠），`NavTransitionSpec` 增 `fadeDurationMs`/`enterDelayMs`，`ShiguangNavHost` 经 `tween(delayMillis=)` 接线（该 Compose 版本 `fadeIn` 无独立 `enterDelay` 参数）；壳层顶栏标题 `AnimatedContent` 同步改顺序淡变（150ms 拆 75+75）。`NavMotionSpecTest` 补 Tab 顺序淡变断言与 Push/Pop 零延迟断言；SSOT 同步 `navigation-motion-redesign.md` §方案/§风险、`ui-design.md` §3.3、`schedule-app.md` §11 台账
- [2026-12-28] [验证]: `cd android && ./gradlew test` 全绿（prod+dogfood 全模块）
- [2026-12-28] [变更]: 用户「系统性解决」拍板完整四层体系+允许真机抓帧。实证层新建 `scripts/agent-tools/transition-frames.py`（`animator_duration_scale=10` 慢放 + 调试桥高频抓帧 + 内容区墨量判定，--self-test 三样本绿）：Crossfade 对照版中间帧墨量 0.1204 > 设置页 0.0575 / 日程页 0.0773（双页前景叠印，帧图文字完全叠印），顺序淡变版 0.0081（零重叠）——一次定因，区别于历史两次被证伪的直觉归因；衍生发现顶栏 150ms 慢于内容 120ms 致 chrome 错位。不变量层 `NavTransitionSpec.overlapGuard()` 四选一 + `NavMotionSpecTest` 160 组全组合矩阵 + legacy Crossfade 反例钉（判 NONE）；归族层收口 `ShellRouteFamily` 纯函数（ShiguangAppShell 去内联 if）+ `ShiguangTopBars.routeKeys` + `ShellRouteFamilySpecTest` 联合对拍；顶栏时长 `navTitleFadeMs` 150→120 与内容同窗。决策层 ADR 回写 decisions.md「系统性收口轮」推翻 11-23 Crossfade 子项；SSOT 同步 navigation-motion-redesign.md/ui-design.md §3.3/schedule-app.md §11
- [2026-12-28] [验证]: 实证抓帧底稿 /tmp/transition-frames-seq2（顺序淡变）与 /tmp/transition-frames-crossfade（对照）；`./gradlew test` 全绿（prod+dogfood）
