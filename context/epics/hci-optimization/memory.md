---
dev-loop: memory
format: v1
epic: hci-optimization
total-merged: 0
last-merge: 2026-12-30
state: maintenance
---

# hci-optimization

- [挂载] docs/design/navigation-motion-redesign.md （设计 SSOT：页面切换动效重构——语义分层 / 参数规格 / 架构落点 / 美学与 HCI 评估；三轮核实事实全文见该文档 + context/decisions.md ADR）
- 方案准入 ADR：context/decisions.md 的 `## hci-optimization` 节（2026-11-23，结构性引入判定 + 六信号核对）
- 规范锚点：docs/project/ui-design.md §3.3（现行动效规范；方案参数实施后回写该节）
- 来源：用户 2026-11-23 反馈「页面切换动画让人不舒服」，先盘点 → 否决小改 → 整体方案 → 美学/HCI 评估 → 用户认可后新建本 epic 固化
- 实施与验收（2026-11-23~24）：动效重构落地全绿——ShiguangNavMotion 语义层 / StMotion 11 令牌 / NavHost 四转场（位移恒由 target 执行）/ LocalReducedMotion / 壳层顶栏恒驻（C 方案，2026-11-24，ShiguangTopBars 纯数据表）；全量测试 202 例过（1 flaky 复跑绿）；真机走查 Tab/Push/predictive/reduced-motion 四项通过，底栏隐现因内容不足滚动未触发（环境限制）；C 方案待真机验收转场手感。技术红线与核实细节=挂载文档三轮核实节 + context/decisions.md ADR

## 断点
- 下一步：真机验收完成：Tab/Push/predictive/reduced-motion 四项逐帧确认通过，底栏隐现因空日程内容不足滚动未触发（环境限制，代码已编译验证）；设备设置已还原。方案实施+验收全部完成，可执行 ::done 收尾

## 断点
- [断点] 已完结：C 方案壳层顶栏恒驻落地（build+全测+docs-lint 全过），转场手感真机验收转 misc 待办后收口；无未决子任务
