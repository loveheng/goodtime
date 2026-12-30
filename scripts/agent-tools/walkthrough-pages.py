#!/usr/bin/env python3
# toolbox-script
# format: v1
# name: walkthrough-pages
# summary: 页面自动化补缺走查（app-debug-bridge 通道）：onboarding/app_gate/app_shell/mcp_settings/rhythm·prefs·exceptions_settings/plan_detail·facts·background/action_pass_bar/quick_note_fab/global_action_sheet/scan/reject_panel 共 15 页可达性+文案断言+截图留档（快照还原）
# trigger: manual
# platform: unix
# cat: test
#
# 用法: python3 scripts/agent-tools/walkthrough-pages.py [--serial <设备号>] [--json | --self-test]
#       --self-test 零真机校验 15 页断言锚点与 Compose 源码一致（日常验证面）；真机仅最终验收。
# 前置: debug 变体已装真机（toolbox run build-apk）；设备在线亮屏；桥面=NativeDebugBridgeWiring
#       （SDK app-debug-bridge 0.5.5：navigate 带参路由 + wait_ui 语义轮询 + checked/editable 锚点）。
# 口径: 补 ui-pages §8 中此前无独立走查脚本的 15 个 UI 单元；页面自动化覆盖 15→30（30/30）。
#       只读断言为主：不提交快记/不改作息/不执行全局动作/不提交异议——播种数据即走即清。
# 产物: /tmp/pages-walkthrough-<ts>/ 步骤截图 + final.json（含覆盖页清单）。

import argparse
import base64
import json
import re
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

PACKAGE = "app.shiguang.shiguang"
ACTIVITY = "app.shiguang.shiguang/.DebugNativeMainActivity"
SEED_PLAN = "补缺走查计划"
SEED_FACT = "补缺走查通关条"
BUNDLE = "walk-pages-b1"

# 本脚本覆盖的 15 个 UI 单元（ui-pages §8 页名）
PAGES = [
    "app_shell", "quick_note_fab", "global_action_sheet", "action_pass_bar",
    "rhythm_settings", "prefs_settings", "exceptions_settings", "mcp_settings",
    "plan_detail", "plan_facts", "plan_background",
    "scan", "reject_panel", "onboarding", "app_gate",
]

# 每页至少一个断言锚点 → 源码字面量所在文件（相对仓库根）——--self-test 零真机核对，
# 撤文案即红；真机走查仍按 run() 全量断言。
ANCHOR_SOURCES: dict[str, tuple[str, list[str]]] = {
    "app_shell": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/shell/ShiguangAppShell.kt",
                  ["清单", "设置"]),
    "quick_note_fab": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/shell/QuickNote.kt",
                       ["记一笔，30 秒的事", "收入清单"]),
    "global_action_sheet": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/schedule/GlobalActionSheet.kt",
                            ["遇到突发情况？", "今天下午全清空（剩余计划退回清单）"]),
    "action_pass_bar": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/schedule/ActionPassBar.kt",
                        ["建议 ", "前到站"]),
    "rhythm_settings": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/settings/RhythmSettingsPage.kt",
                        ["没有固定安排是完全正常的（自由职业预设）", "添加"]),
    "prefs_settings": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/settings/PrefsSettingsPage.kt",
                       ["填充率上限（%）", "默认 60，留白是吸收意外的护城河"]),
    "exceptions_settings": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/settings/ExceptionsSettingsPage.kt",
                            ["没有特别安排是完全正常的", "假期与出行"]),
    "mcp_settings": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/mcp/McpSettingsPage.kt",
                     ["MCP 服务", "连接地址", "relay 中转（外网可达）"]),
    "plan_detail": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/plan/PlanDetailPage.kt",
                    ["随行凭证", "子计划"]),
    "plan_facts": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/plan/PlanFactsPage.kt",
                   ["还没有凭证——车票/门票/预订信息分享给拾光就会出现在这"]),
    "plan_background": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/plan/PlanBackgroundPage.kt",
                        ["还没有背景——身体状况、偏好、注意事项都记在这", "添加背景"]),
    "scan": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/collab/ScanPage.kt",
             ["需要相机权限才能扫码", "手动填入名片串"]),
    "reject_panel": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/collab/RejectPanel.kt",
                     ["主要卡在哪一类？", "时间冲突", "权责异议"]),
    "onboarding": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/onboarding/OnboardingPage.kt",
                   ["几点起床？几点睡觉？", "一周里哪些时间是有固定安排的？"]),
    "app_gate": ("android/app/src/main/kotlin/app/shiguang/shiguang/ui/gate/AppGate.kt",
                 ["OnboardingPage"]),
}


def self_test(root: Path) -> int:
    """零真机：核对 15 页断言锚点仍存在于 Compose 源码（撤文案/改路径即红）。"""
    problems: list[str] = []
    for page in PAGES:
        entry = ANCHOR_SOURCES.get(page)
        if entry is None:
            problems.append(f"{page}: 缺 ANCHOR_SOURCES 登记")
            continue
        src, anchors = entry
        path = root / src
        if not path.exists():
            problems.append(f"{page}: 源文件不存在 {src}")
            continue
        text = path.read_text(encoding="utf-8")
        for anchor in anchors:
            if anchor not in text:
                problems.append(f"{page}: 锚点 {anchor!r} 不在 {src}")
    out = {
        "status": "OK" if not problems else "FAIL",
        "pages": len(PAGES),
        "anchors": sum(len(v[1]) for v in ANCHOR_SOURCES.values()),
        "problems": problems,
    }
    print(json.dumps(out, ensure_ascii=False))
    return 0 if not problems else 1


def adb(*args: str, check: bool = True) -> str:
    r = subprocess.run(["adb", *args], capture_output=True, text=True)
    if check and r.returncode != 0:
        raise RuntimeError(f"adb {args} 失败: {r.stderr.strip()}")
    return r.stdout


class Bridge:
    def __init__(self, serial: str | None):
        self.serial = serial
        self.base = ""
        self.token = ""
        self.pid = ""

    def _sh(self, *args: str, check: bool = True) -> str:
        if self.serial:
            return adb("-s", self.serial, *args, check=check)
        return adb(*args, check=check)

    def discover(self) -> None:
        # 0.5.2+ tokenListener 落 filesDir——logcat 轮转时可回退读取（本脚本仍优先 logcat）
        self._sh("shell", "am", "force-stop", PACKAGE)
        time.sleep(1)
        self._sh("shell", "am", "start", "-n", ACTIVITY)
        deadline = time.time() + 20
        while time.time() < deadline:
            self.pid = self._sh("shell", "pidof", "-s", PACKAGE, check=False).strip()
            if self.pid:
                break
            time.sleep(1)
        if not self.pid:
            raise RuntimeError("拾光进程未起（debug 变体?）")
        time.sleep(3)
        log = self._sh("logcat", "-d", "-s", "debug-bridge", f"--pid={self.pid}")
        m_port = re.findall(r"127\.0\.0\.1:(\d+)", log)
        m_tok = re.findall(r"token=(\S+)", log)
        if not m_port or not m_tok:
            raise RuntimeError(f"桥日志缺 port/token：\n{log[-800:]}")
        port = int(m_port[-1])
        self.token = m_tok[-1]
        self._sh("forward", f"tcp:{port}", f"tcp:{port}")
        self.base = f"http://127.0.0.1:{port}"
        print(f"[bridge] pid={self.pid} port={port}")

    def action(self, action: str, args: dict | None = None, timeout: int = 25) -> dict:
        body = json.dumps({"action": action, "args": args or {}}).encode()
        req = urllib.request.Request(
            f"{self.base}/debug/action",
            data=body,
            headers={"Authorization": f"Bearer {self.token}", "Content-Type": "application/json"},
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode())

    def screenshot(self, path: Path) -> None:
        req = urllib.request.Request(
            f"{self.base}/debug/screenshot", headers={"Authorization": f"Bearer {self.token}"})
        with urllib.request.urlopen(req, timeout=20) as resp:
            data = resp.read()
        if data[:1] == b"{":
            data = base64.b64decode(json.loads(data.decode())["data"])
        path.write_bytes(data)


class Walkthrough:
    def __init__(self, bridge: Bridge, out: Path):
        self.b = bridge
        self.out = out
        self.results: list[dict] = []
        self.pages_seen: set[str] = set()
        self.snap_settings: dict | None = None
        self.snap_slots: list | None = None

    # ── 基元 ──

    def act(self, action: str, args: dict | None = None, step: str = "") -> dict:
        resp = self.b.action(action, args)
        result = resp.get("result", resp)
        self.results.append({
            "step": step or action, "action": action, "ok": bool(result.get("ok")),
            "resp_keys": list(result.keys()),
        })
        return result

    def wait(self, text: str, timeout_ms: int = 12000) -> bool:
        """0.5.5 内置 wait_ui 语义轮询（替代客户端盲等）。"""
        try:
            result = self.b.action("wait_ui", {"text": text, "timeoutMs": timeout_ms}).get("result", {})
            return bool(result.get("ok"))
        except Exception:
            return False

    def seen(self, text: str) -> bool:
        """单次 ui_contains（无等待）——用于「不应在场」断言。"""
        try:
            r = self.b.action("ui_contains", {"text": text}).get("result", {})
            return bool(r.get("ok") and (r.get("matchCount", 0) >= 1 or r.get("nodes")))
        except Exception:
            return False

    def wait_any(self, texts: list[str], timeout_ms: int = 12000) -> bool:
        deadline = time.time() + timeout_ms / 1000
        while time.time() < deadline:
            for t in texts:
                if self.seen(t):
                    return True
            time.sleep(0.6)
        return False

    def check(self, name: str, cond: bool, detail: str = ""):
        self.results.append({"step": name, "action": "assert", "ok": cond, "detail": detail})
        print(f"  [{'✓' if cond else '✗'}] {name}" + (f" — {detail}" if detail and not cond else ""))

    def page(self, name: str, cond: bool, detail: str = ""):
        if cond:
            self.pages_seen.add(name)
        self.check(f"页面 {name} 可达+文案", cond, detail)

    def shot(self, name: str):
        try:
            self.b.screenshot(self.out / f"{name}.png")
        except Exception as e:
            print(f"  [shot 跳过] {name}: {e}")

    def nav(self, page: str, args: dict | None = None):
        r = self.act("nav", {"page": page, **(args or {})}, step=f"nav {page}")
        time.sleep(1.0)
        return r

    def navigate(self, page: str):
        r = self.act("navigate", {"page": page}, step=f"navigate {page}")
        time.sleep(1.0)
        return r

    def tap(self, text: str, label: bool = False):
        key = "label" if label else "text"
        return self.b.action("tap_node", {key: text}).get("result", {})

    def long_press(self, text: str):
        return self.b.action("long_press", {"text": text}).get("result", {})

    def snapshot(self):
        r = self.act("repo_read", {"scope": "settings"}, step="快照 settings")
        data = r.get("data") or {}
        if isinstance(data, str):
            data = json.loads(data)
        self.snap_settings = data
        e = self.act("repo_read", {"scope": "export_all"}, step="快照 fixed_slots")
        ed = e.get("data") or {}
        if isinstance(ed, str):
            ed = json.loads(ed)
        self.snap_slots = (ed.get("fixed_slots") or []) if isinstance(ed, dict) else []

    def restore(self):
        if self.snap_settings:
            self.act("repo_set", {"values": self.snap_settings}, step="还原 settings")
        if self.snap_slots is not None:
            self.act("slots_set", {"slots": self.snap_slots}, step="还原 fixed_slots")
        self.act("artifacts_clean", {"title": SEED_FACT}, step="清理通关条播种")
        self.act("plans_clean", {"title": SEED_PLAN}, step="清理计划播种")
        self.act("collab_clean", step="清理协同播种")

    # ── 步骤 ──

    def run(self):
        print("== 页面自动化补缺走查（15 页，app-debug-bridge 0.5.5） ==")
        self.snapshot()
        self.act("collab_clean", step="预清理协同残留")

        # ① app_shell（三 Tab + 顶栏）
        self.navigate("today")
        shell = self.wait("日程") and self.wait_any(["清单", "设置"])
        self.page("app_shell", shell)
        self.shot("01_app_shell")
        if shell:
            self.tap("清单")
            self.page("app_shell", self.wait("清单"))  # 顶栏切换实证
            self.tap("日程")

        # ② quick_note_fab（唤起+结构断言，不输入不提交）
        self.tap("记一笔")
        quick = self.wait_any(["记一笔，30 秒的事", "收入清单"]) and self.wait_any(["标重要", "截止"])
        self.page("quick_note_fab", quick)
        self.shot("02_quick_note_fab")
        self.b.action("back", {})
        time.sleep(0.8)  # 等抽屉关闭动画落定，避免 tap_node 命中过渡态

        # ③ global_action_sheet（唤起+两段式确认取消，不执行）
        self.tap("遇到突发情况？")
        ga = (self.wait_any(["遇到突发情况？", "今天下午全清空（剩余计划退回清单）"]) and
              self.wait_any(["整体往后推 2 小时", "今天精力见底，全部切换为 5 分钟启动版"]))
        self.page("global_action_sheet", ga)
        self.shot("03_global_action_sheet")
        if ga:
            self.tap("今天精力见底，全部切换为 5 分钟启动版")
            confirmed = self.wait_any(["切换为 5 分钟启动版？", "今天将按低电量重算"])
            self.check("global_action_sheet 两段确认（取消不执行）", confirmed)
            self.shot("03_global_action_confirm")
            if confirmed:
                self.tap("取消")

        # ④ action_pass_bar（fact_seed 播种通关条凭证）
        self.act("artifacts_clean", {"title": SEED_FACT}, step="预清理通关条")
        self.act("fact_seed", {"title": SEED_FACT, "role": "departure", "offset_min": 60}, step="播种通关条")
        self.navigate("today")
        bar = self.wait_any(["建议", "前到站"])
        self.page("action_pass_bar", bar)
        self.shot("04_action_pass_bar")

        # ⑤ rhythm_settings
        self.nav("rhythm_settings")
        rhythm = self.wait_any(["一周节奏", "没有固定安排是完全正常的（自由职业预设）"]) and self.wait("添加")
        self.page("rhythm_settings", rhythm)
        self.shot("05_rhythm_settings")

        # ⑥ prefs_settings
        self.nav("prefs_settings")
        prefs = self.wait_any(["最小块粒度（分钟）", "排程偏好"]) and self.wait("填充率上限（%）")
        self.page("prefs_settings", prefs)
        self.shot("06_prefs_settings")

        # ⑦ exceptions_settings
        self.nav("exceptions_settings")
        exc = self.wait_any(["没有特别安排是完全正常的", "假期与出行"]) and self.wait("添加")
        self.page("exceptions_settings", exc)
        self.shot("07_exceptions_settings")

        # ⑧ mcp_settings（设置→长按关于→调试菜单→MCP 调试服务；不做服务启停）
        self.navigate("settings")
        self.long_press("用户本地持有的日程台账。")
        menu = self.wait("调试菜单")
        self.check("mcp_settings 调试菜单唤出", menu)
        if menu:
            self.tap("MCP 调试服务")
            mcp = (self.wait("MCP 服务") and self.wait_any(["连接地址", "访问令牌"]) and
                   self.wait_any(["仅内部调试", "relay 中转（外网可达）"]))
            self.page("mcp_settings", mcp)
            self.shot("08_mcp_settings")
        else:
            self.page("mcp_settings", False, "调试菜单未唤出")

        # ⑨–⑪ plan_detail / plan_facts / plan_background（navigate 带参，取仓库首个 plan）
        self.act("plans_clean", {"title": SEED_PLAN}, step="预清理计划")
        self.act("plan_seed", {"title": SEED_PLAN}, step="播种计划")
        for page_name, markers in [
            ("plan_detail", ["计划详情", "随行凭证", "背景"]),
            ("plan_facts", ["随行凭证", "还没有凭证", "待提炼的原文"]),
            ("plan_background", ["背景", "添加背景", "还没有背景"]),
        ]:
            self.navigate(page_name)
            ok = self.wait_any(markers[:1]) and self.wait_any(markers[1:])
            self.page(page_name, ok)
            self.shot(f"09_{page_name}")

        # ⑫ scan（无相机权限/已授权两态皆可达）
        self.nav("collab_scan")
        scan = (self.wait("扫一扫建联") and
                self.wait_any(["需要相机权限才能扫码", "把对方名片放进框里", "手动填入名片串", "授予相机权限"]))
        self.page("scan", scan)
        self.shot("12_scan")
        if scan:
            self.tap("手动填入名片串")
            manual = self.wait_any(["粘贴对方名片二维码内容", "提交"])
            self.check("scan 手动名片入口", manual)
            self.b.action("back", {})

        # ⑬ reject_panel（播种→步骤→拒绝面板，只唤起不提交）
        self.act("collab_seed", {"bundle_id": BUNDLE, "proposal_type": "DIRECTIVE", "status": "PROPOSED"},
                 step="播种协同包")
        self.nav("collab_member_calendar")
        step_tap = self.wait_any(["步骤 s1", "团队调度"])
        if step_tap:
            self.tap("步骤 s1")
            resp = self.wait("回应这一步")
            if resp:
                self.tap("拒绝并说明")
                reject = (self.wait_any(["提出异议", "主要卡在哪一类？"]) and
                          self.wait_any(["时间冲突", "权责异议"]))
                self.page("reject_panel", reject)
                self.shot("13_reject_panel")
                if reject:
                    self.check("reject_panel 双维+子类四面",
                               self.wait_any(["更具体的原因（四选一）", "详细说明与隐私（选填）"]) and
                               self.wait_any(["个人原因", "提交异议"]))
                self.b.action("back", {})
            else:
                self.page("reject_panel", False, "响应浮条未唤起")
        else:
            self.page("reject_panel", False, "协同步骤未渲染")

        # ⑭–⑮ onboarding / app_gate（gate_clear 翻转闸门；只断言不完成引导）
        self.act("gate_clear", step="闸门翻转（清 wake/sleep）")
        gate = self.wait_any(["拾光", "第 1 步，共 4 步", "几点起床？几点睡觉？"])
        self.page("onboarding", gate and self.wait_any(["第 1 步，共 4 步", "几点起床？"]))
        self.page("app_gate", gate and not self.seen("清单") and not self.seen("设置"))
        self.shot("14_onboarding_gate")

        # 数据还原 + 复核
        self.restore()
        restored = self.wait_any(["日程", "清单"])
        self.check("还原后主框架可用", restored)

    def report(self) -> dict:
        passed = sum(1 for r in self.results if r["action"] == "assert" and r["ok"])
        failed = sum(1 for r in self.results if r["action"] == "assert" and not r["ok"])
        return {
            "passed": passed,
            "failed": failed,
            "pages_total": len(PAGES),
            "pages_covered": sorted(self.pages_seen),
            "pages_missing": sorted(set(PAGES) - self.pages_seen),
            "results": self.results,
        }


def main() -> int:
    ap = argparse.ArgumentParser(description="页面自动化补缺走查（15 页）")
    ap.add_argument("--serial", default=None, help="adb 设备号（缺省取首台）")
    ap.add_argument("--json", action="store_true", help="单行 JSON 契约结论（toolbox 门禁；不跑真机）")
    ap.add_argument("--self-test", action="store_true", help="零真机校验 15 页断言锚点与 Compose 源码一致")
    args = ap.parse_args()
    if args.self_test:
        return self_test(Path(__file__).resolve().parents[2])
    if args.json:
        print(json.dumps({
            "status": "OK", "severity": "info",
            "message": f"walkthrough-pages 就绪：{len(PAGES)} 页补缺走查（manual 入口；真跑见主流程）",
            "pages": PAGES, "remedy": "",
        }, ensure_ascii=False))
        return 0

    out = Path(f"/tmp/pages-walkthrough-{time.strftime('%Y%m%d-%H%M%S')}")
    out.mkdir(parents=True, exist_ok=True)
    bridge = Bridge(args.serial)
    walk = Walkthrough(bridge, out)
    code = 0
    try:
        bridge.discover()
        walk.run()
    except Exception as e:
        print(f"[FATAL] {e}")
        walk.results.append({"step": "fatal", "action": "assert", "ok": False, "detail": str(e)})
        code = 2
    finally:
        try:
            walk.b.screenshot(out / "99_final.png")
        except Exception:
            pass
    report = walk.report()
    (out / "final.json").write_text(json.dumps(report, ensure_ascii=False, indent=1))
    print(f"\n== 走查 PASS={report['passed']} FAIL={report['failed']} "
          f"页面覆盖={len(report['pages_covered'])}/{len(PAGES)} → {out}/final.json ==")
    if report["pages_missing"]:
        print(f"  未覆盖: {', '.join(report['pages_missing'])}")
    return code if code else (0 if report["failed"] == 0 else 1)


if __name__ == "__main__":
    sys.exit(main())
