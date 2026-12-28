#!/usr/bin/env python3
# toolbox-script
# format: v1
# name: transition-frames
# summary: 转场中间帧采集与「前景零叠影」实证（app-debug-bridge + 系统动画缩放慢放）
# trigger: manual
# platform: unix
# cat: test
#
# 用法: python3 scripts/agent-tools/transition-frames.py [--serial <SERIAL>] [--scale 10] [--out <DIR>]
#       --self-test 零真机校验帧分析算法（合成叠影/空帧/正常三样本）
# 原理: 设 animator_duration_scale=N 把 Compose 转场慢放 N 倍（MotionDurationScale 自动
#       跟随，项目已 wreck 无障碍降级口径），在导航触发后按固定间隔高频抓 /debug/screenshot，
#       覆盖整个转场窗口；对帧内容做「前景叠影 / 空帧露底」判定，一次定因、沉淀回归基线。
# 口径: adb 真机实证专用（项目规约「adb 仅最终验收位」——本件即转场验收位，日常验证走
#       NavMotionSpecTest 不变量矩阵）。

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


def adb(serial: str | None, *args: str, check: bool = True) -> str:
    cmd = ["adb"] + (["-s", serial] if serial else []) + list(args)
    r = subprocess.run(cmd, capture_output=True, text=True)
    if check and r.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} 失败: {r.stderr.strip()}")
    return r.stdout


class Bridge:
    def __init__(self, serial: str | None):
        self.serial = serial
        self.base = ""
        self.token = ""

    def discover(self) -> None:
        log = adb(self.serial, "logcat", "-d", "-s", "debug-bridge")
        ports = re.findall(r"127\.0\.0\.1:(\d+)", log)
        toks = re.findall(r"token=(\S+)", log)
        if not ports or not toks:
            raise RuntimeError("桥日志缺 port/token，确认 DebugNativeMainActivity 已启动")
        port = int(ports[-1])
        self.token = toks[-1]
        adb(self.serial, "forward", f"tcp:{port}", f"tcp:{port}")
        self.base = f"http://127.0.0.1:{port}"

    def action(self, name: str, args: dict | None = None, timeout: int = 20) -> dict:
        body = json.dumps({"action": name, "args": args or {}}).encode()
        req = urllib.request.Request(
            f"{self.base}/debug/action", data=body,
            headers={"Authorization": f"Bearer {self.token}", "Content-Type": "application/json"},
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode())

    def screenshot(self) -> bytes:
        req = urllib.request.Request(
            f"{self.base}/debug/screenshot", headers={"Authorization": f"Bearer {self.token}"})
        with urllib.request.urlopen(req, timeout=20) as resp:
            data = resp.read()
        if data[:1] == b"{":
            data = base64.b64decode(json.loads(data.decode())["data"])
        return data


def decode_png_rgb(data: bytes) -> tuple[int, int, bytes]:
    """解码 8-bit PNG 为 (w, h, rgb)——仅标准库，采样用。"""
    import struct
    import zlib
    pos, w, h, ct, idat = 8, 0, 0, 0, bytearray()
    while pos < len(data):
        length, ctype = struct.unpack(">I4s", data[pos:pos + 8])
        chunk = data[pos + 8:pos + 8 + length]
        if ctype == b"IHDR":
            w, h, depth, ct, _, _, interlace = struct.unpack(">IIBBBBB", chunk)
            if depth != 8 or interlace != 0:
                raise RuntimeError("不支持的 PNG 形态")
        elif ctype == b"IDAT":
            idat.extend(chunk)
        elif ctype == b"IEND":
            break
        pos += 12 + length
    ch = {0: 1, 2: 3, 4: 2, 6: 4}.get(ct)
    if ch is None:
        raise RuntimeError(f"不支持的颜色类型 {ct}")
    raw = zlib.decompress(bytes(idat))
    stride, out, prev, p = w * ch, bytearray(w * h * 3), bytearray(w * ch), 0
    for y in range(h):
        ft = raw[p]; p += 1
        line = bytearray(raw[p:p + stride]); p += stride
        if ft == 1:
            for i in range(ch, stride): line[i] = (line[i] + line[i - ch]) & 0xFF
        elif ft == 2:
            for i in range(stride): line[i] = (line[i] + prev[i]) & 0xFF
        elif ft == 3:
            for i in range(stride):
                a = line[i - ch] if i >= ch else 0
                line[i] = (line[i] + ((a + prev[i]) >> 1)) & 0xFF
        elif ft == 4:
            for i in range(stride):
                a = line[i - ch] if i >= ch else 0
                b = prev[i]
                c = prev[i - ch] if i >= ch else 0
                pp = a + b - c
                pa, pb, pc = abs(pp - a), abs(pp - b), abs(pp - c)
                pr = a if pa <= pb and pa <= pc else (b if pb <= pc else c)
                line[i] = (line[i] + pr) & 0xFF
        prev = line
        if ch == 3:
            out[y * w * 3:(y + 1) * w * 3] = line
        elif ch == 4:
            for x in range(w):
                out[(y * w + x) * 3:(y * w + x) * 3 + 3] = line[x * 4:x * 4 + 3]
    return w, h, bytes(out)


def sample_content(rgb: bytes, w: int, h: int, box: tuple[float, float, float, float]) -> list[int]:
    """取内容区（去顶栏/底栏）采样像素，步长粗采样以加速。"""
    x0, y0, x1, y1 = int(w * box[0]), int(h * box[1]), int(w * box[2]), int(h * box[3])
    step = max(1, w // 120)
    out = []
    for y in range(y0, y1, step * 2):
        for x in range(x0, x1, step):
            i = (y * w + x) * 3
            out.extend((rgb[i], rgb[i + 1], rgb[i + 2]))
    return out


def bg_color(samples: list[int]) -> tuple[int, int, int]:
    """众数色=背景底色（内容区大面积同色）。"""
    from collections import Counter
    c = Counter(tuple(samples[i:i + 3]) for i in range(0, len(samples), 3))
    return c.most_common(1)[0][0]


def ink_ratio(samples: list[int], bg: tuple[int, int, int], tol: int = 28) -> float:
    """非底色像素占比（前景「墨量」）：空帧≈0，满页前景>>0。"""
    n = len(samples) // 3
    if not n:
        return 0.0
    ink = sum(1 for i in range(0, len(samples), 3)
              if max(abs(samples[i] - bg[0]), abs(samples[i + 1] - bg[1]), abs(samples[i + 2] - bg[2])) > tol)
    return ink / n


def self_test() -> int:
    bg = (20, 18, 24)
    # 三样本：纯背景(空帧)、稀疏前景(正常单页)、密集前景(双页叠影)
    empty = list(bg) * 1000
    single = list(bg) * 800 + [230, 220, 210] * 200
    double = list(bg) * 400 + [230, 220, 210] * 300 + [120, 100, 180] * 300
    vals = [ink_ratio(s, bg) for s in (empty, single, double)]
    ok = vals[0] < 0.01 and 0.1 < vals[1] < 0.3 and vals[2] > 0.5
    print(json.dumps({"status": "OK" if ok else "FAIL", "empty": vals[0], "single": vals[1], "double": vals[2]}))
    return 0 if ok else 1


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial")
    ap.add_argument("--scale", type=int, default=10)
    ap.add_argument("--out", default="/tmp/transition-frames")
    ap.add_argument("--self-test", action="store_true")
    ap.add_argument("--json", action="store_true", help="契约预检结论（不执行采集）")
    ap.add_argument("--frames", type=int, default=18)
    ap.add_argument("--interval-ms", type=int, default=75)
    args = ap.parse_args()
    if args.json:
        ok = subprocess.run(["adb", "devices"], capture_output=True, text=True).returncode == 0
        import shutil
        ready = ok and shutil.which("adb") is not None and shutil.which("curl") is not None
        print(json.dumps({"status": "OK" if ready else "FAIL", "severity": "info" if ready else "error",
                          "message": "transition-frames 就绪" if ready else "adb/curl 或设备不可用"}, ensure_ascii=False))
        return 0 if ready else 1
    if args.self_test:
        return self_test()

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    orig = adb(args.serial, "shell", "settings", "get", "global", "animator_duration_scale").strip()
    try:
        adb(args.serial, "shell", "settings", "put", "global", "animator_duration_scale", str(args.scale))
        adb(args.serial, "shell", "am", "start", "-n", ACTIVITY)
        time.sleep(3)
        b = Bridge(args.serial)
        b.discover()
        # 过引导（确定性序列；仅在首屏为 onboarding 时执行，幂等）
        try:
            r = b.action("ui_contains", {"text": "第 1 步"}).get("result", {})
            if r.get("ok") and r.get("matchCount", 0) >= 1:
                for _ in range(6):
                    for nxt in ("下一步", "上班族", "开始使用"):
                        try:
                            b.action("tap_node", {"text": nxt})
                        except Exception:
                            pass
                        time.sleep(0.4)
                    rr = b.action("ui_contains", {"text": "遇到突发情况"}).get("result", {})
                    if rr.get("ok") and rr.get("matchCount", 0) >= 1:
                        break
        except Exception:
            pass
        # 先切到「设置」Tab，等稳定
        b.action("navigate", {"page": "settings"})
        time.sleep(1.5)
        b.screenshot()  # 预热
        base_raw = b.screenshot()
        (out / "00_settings.png").write_bytes(base_raw)

        # 采集阶段只抓原始 PNG 字节（不解码——纯 Python 解码 3.5M 像素约 3s，
        # 会错过 1200ms 慢放窗口），事后离线解码分析。
        import threading
        result = {}
        def trigger():
            try:
                result["nav"] = b.action("navigate", {"page": "today"})
            except Exception as e:
                result["nav_err"] = str(e)
        t0 = time.time()
        t = threading.Thread(target=trigger)
        t.start()
        raws = []
        for i in range(args.frames):
            try:
                raw = b.screenshot()
                raws.append((round((time.time() - t0) * 1000), raw))
                (out / f"f{i:02d}.png").write_bytes(raw)
            except Exception as e:
                raws.append((round((time.time() - t0) * 1000), None))
        t.join(timeout=5)
        total_ms = round((time.time() - t0) * 1000)

        # 离线解码分析
        base_frame = decode_png_rgb(base_raw)
        bg = bg_color(sample_content(base_frame[2], base_frame[0], base_frame[1], (0.05, 0.16, 0.95, 0.86)))
        base_ink = ink_ratio(sample_content(base_frame[2], base_frame[0], base_frame[1], (0.05, 0.16, 0.95, 0.86)), bg)
        frames = []
        for i, (ts_ms, raw) in enumerate(raws):
            if raw is None:
                frames.append({"i": i, "t_ms": ts_ms, "err": "capture_failed"})
                continue
            fr = decode_png_rgb(raw)
            ink = ink_ratio(sample_content(fr[2], fr[0], fr[1], (0.05, 0.16, 0.95, 0.86)), bg)
            frames.append({"i": i, "t_ms": ts_ms, "ink": round(ink, 4)})
        (out / "final.json").write_text(json.dumps({
            "scale": args.scale, "bg": bg, "base_ink": round(base_ink, 4),
            "capture_total_ms": total_ms, "nav": result, "frames": frames,
        }, ensure_ascii=False, indent=1))
        print(json.dumps({"out": str(out), "bg": bg, "base_ink": round(base_ink, 4),
                          "capture_total_ms": total_ms,
                          "frames": frames}, ensure_ascii=False, indent=1))
        return 0
    finally:
        adb(args.serial, "shell", "settings", "put", "global", "animator_duration_scale", orig or "1")


if __name__ == "__main__":
    sys.exit(main())
