#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
VerFlow 本地开发控制面板。

单文件 tkinter 面板：一键启停后端 / 前端服务，并查看运行状态与实时日志。
不依赖任何第三方库，Windows / Linux 通用。

作者：laosuye
"""

from __future__ import annotations

import glob
import os
import queue
import re
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time
import urllib.request
import webbrowser
from collections import deque
from datetime import datetime
from pathlib import Path
from tkinter import font as tkfont
from tkinter import messagebox
from tkinter import ttk
import tkinter as tk

# ---------------------------------------------------------------- 基础路径与常量

ROOT = Path(__file__).resolve().parent.parent
SERVER_DIR = ROOT / "verflow-server"
WEB_DIR = ROOT / "verflow-web"
LOG_DIR = ROOT / "logs" / "panel"

POLL_INTERVAL = 3          # 状态轮询间隔（秒）
LOG_INTERVAL = 1           # 日志刷新间隔（秒）
SETTLE_SECONDS = 6         # 停止后端口释放的静默期，避免刚停就被判成外部运行

# 状态轮询本身要访问健康接口，后端 RequestLogFilter 会把每次探测都记成一条访问日志。
# 这类心跳行默认不在面板里显示（日志文件内容保持完整），需要时可在日志栏点「心跳」切回。
HEARTBEAT_MARKERS = ("path=/verflow/api/health",)
HEARTBEAT_HINT = "—— 面板每 3 秒探活一次健康接口，心跳日志已隐藏，点日志栏「心跳已隐藏」可展开 ——"

# 一键启动完成后打开的页面
WEB_URL = "http://localhost:8008"
# 一键启动的等待上限（秒）：后端首次构建可能很慢
BACKEND_TIMEOUT = 300
WEB_TIMEOUT = 120

# 服务注册表：新增服务只需在这里加一项
SERVICES = {
    "backend": {
        "name": "后端服务",
        "desc": "Spring Boot · 端口 8099",
        "port": 8099,
        "cwd": SERVER_DIR,
        "kind": "java",
        "health": "http://127.0.0.1:8099/verflow/api/health",
    },
    "web": {
        "name": "前端服务",
        "desc": "Vite · 端口 8008",
        "port": 8008,
        "cwd": WEB_DIR,
        "kind": "node",
        "health": None,
    },
}

STATE_TEXT = {
    "STOPPED": "已停止",
    "STARTING": "启动中",
    "RUNNING": "运行中",
    "EXTERNAL": "外部运行",
    "STOPPING": "停止中",
    "FAILED": "已退出",
}

# 状态文本色 + 药丸底色
STATE_PILL = {
    "STOPPED": ("#6B7280", "#F3F4F6"),
    "STARTING": ("#B45309", "#FEF3C7"),
    "RUNNING": ("#15803D", "#DCFCE7"),
    "EXTERNAL": ("#1D4ED8", "#DBEAFE"),
    "STOPPING": ("#B45309", "#FEF3C7"),
    "FAILED": ("#B91C1C", "#FEE2E2"),
}

BG = "#F3F4F6"
CARD_BG = "#FFFFFF"
BORDER = "#E5E7EB"
TEXT = "#111827"
TEXT_2 = "#4B5563"
MUTED = "#9CA3AF"
PRIMARY = "#2563EB"
PRIMARY_HOVER = "#1D4ED8"
PRIMARY_PRESS = "#1E40AF"
GHOST_BG = "#F3F4F6"
GHOST_HOVER = "#E5E7EB"
DISABLED_BG = "#F3F4F6"
DISABLED_FG = "#BFC5CE"
DANGER = "#DC2626"
DANGER_BG = "#FEF2F2"
LOG_BG = "#FBFBFC"

CARD_H = 88
MIN_W = 780
MIN_H = 440      # 展开状态下窗口最小高度，再小日志区会被压坏
COMPACT_MIN_H = 300  # 折叠状态下的最小高度


def is_heartbeat_line(line: str) -> bool:
    """判断一行日志是否为面板自身的健康探测请求（每轮状态轮询触发一次）。"""
    return any(marker in line for marker in HEARTBEAT_MARKERS)


# ---------------------------------------------------------------- 环境探测


def load_env_file(path: Path) -> dict[str, str]:
    """
    解析 .env 文件为字典。

    Spring Boot 自身不会读取 .env，IDEA 是通过运行配置注入的；
    命令行启动必须由本脚本解析后写入子进程环境变量。
    """
    result: dict[str, str] = {}
    if not path.is_file():
        return result
    for raw in path.read_text(encoding="utf-8", errors="replace").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        if line.startswith("export "):
            line = line[7:].strip()
        key, value = line.split("=", 1)
        key = key.strip()
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in ("'", '"'):
            value = value[1:-1]
        if key:
            result[key] = value
    return result


def java_major(java_exe: str) -> int:
    """读取 java -version 输出中的主版本号，失败返回 0。"""
    kwargs = {"creationflags": getattr(subprocess, "CREATE_NO_WINDOW", 0)} if os.name == "nt" else {}
    try:
        proc = subprocess.run(
            [java_exe, "-version"], capture_output=True, text=True, timeout=10, **kwargs
        )
    except Exception:
        return 0
    text = (proc.stderr or "") + (proc.stdout or "")
    match = re.search(r'version "(\d+)(?:\.(\d+))?', text)
    if not match:
        return 0
    major = int(match.group(1))
    # 1.8.0_191 这种老格式取第二段
    if major == 1 and match.group(2):
        major = int(match.group(2))
    return major


def find_java() -> tuple[str | None, str | None]:
    """
    定位可用的 JDK（主版本 >= 21），返回 (JAVA_HOME, java 可执行文件)。

    本机 JAVA_HOME 可能指向 JDK 8，不能直接用 PATH 上的 java，
    需按候选列表逐个校验版本。
    """
    candidates: list[Path] = []
    for key in ("VERFLOW_JAVA_HOME", "JAVA_HOME"):
        value = os.environ.get(key)
        if value:
            candidates.append(Path(value))

    if os.name == "nt":
        patterns = [
            r"D:\Environment\JDK\jdk-2*",
            r"C:\Program Files\Java\jdk-2*",
            r"C:\Program Files\Eclipse Adoptium\jdk-2*",
            os.path.expanduser(r"~\.jdks\*"),
        ]
        for pattern in patterns:
            candidates.extend(Path(p) for p in sorted(glob.glob(pattern), reverse=True))
    else:
        for pattern in ("/usr/lib/jvm/*", "/opt/jdk*", "/opt/java/*"):
            candidates.extend(Path(p) for p in sorted(glob.glob(pattern), reverse=True))

    exe_name = "bin/java.exe" if os.name == "nt" else "bin/java"
    for home in candidates:
        exe = home / exe_name
        if exe.is_file() and java_major(str(exe)) >= 21:
            return str(home), str(exe)

    fallback = shutil.which("java")
    if fallback and java_major(fallback) >= 21:
        return str(Path(fallback).resolve().parent.parent), fallback
    return None, None


def http_ok(url: str, timeout: float = 1.5) -> bool:
    """访问健康检查地址，2xx/3xx 视为可用；强制绕过系统代理。"""
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    try:
        request = urllib.request.Request(url, headers={"User-Agent": "verflow-panel"})
        with opener.open(request, timeout=timeout) as response:
            return 200 <= response.status < 400
    except Exception:
        return False


def tcp_ok(port: int, host: str = "127.0.0.1", timeout: float = 0.6) -> bool:
    """端口连通性探测，用于没有健康接口的前端服务。"""
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
            sock.settimeout(timeout)
            return sock.connect_ex((host, port)) == 0
    except Exception:
        return False


# ---------------------------------------------------------------- 外部进程处理


def _run_quiet(command: list[str], timeout: float = 10) -> str:
    """执行系统命令并返回标准输出，失败返回空串。"""
    kwargs = {"creationflags": getattr(subprocess, "CREATE_NO_WINDOW", 0)} if os.name == "nt" else {}
    try:
        result = subprocess.run(command, capture_output=True, timeout=timeout, **kwargs)
        return result.stdout.decode("utf-8", "replace")
    except Exception:
        return ""


def port_pids(port: int) -> list[int]:
    """
    查询监听指定端口的进程 PID。

    面板只能直接管理自己拉起的子进程；对在 IDEA / 终端里启动的服务，
    需要按端口反查 PID 才能结束，否则「外部运行」将永远停不掉。
    """
    pids: set[int] = set()
    if os.name == "nt":
        for raw in _run_quiet(["netstat", "-ano", "-p", "tcp"]).splitlines():
            parts = raw.split()
            if len(parts) >= 5 and parts[-2].upper() == "LISTENING":
                if parts[1].rsplit(":", 1)[-1] == str(port):
                    try:
                        pids.add(int(parts[-1]))
                    except ValueError:
                        pass
        return sorted(pids)

    for raw in _run_quiet(["ss", "-ltnpH"]).splitlines():
        parts = raw.split()
        if len(parts) >= 4 and parts[3].endswith(f":{port}"):
            for match in re.finditer(r"pid=(\d+)", raw):
                pids.add(int(match.group(1)))
    if not pids:
        # 没有 ss 或权限不足时退回 lsof
        for line in _run_quiet(["lsof", "-ti", f":{port}", "-sTCP:LISTEN"]).splitlines():
            line = line.strip()
            if line.isdigit():
                pids.add(int(line))
    return sorted(pids)


def process_name(pid: int) -> str:
    """取进程映像名，用于在确认框里告诉用户即将结束的是什么。"""
    if os.name == "nt":
        text = _run_quiet(["tasklist", "/FI", f"PID eq {pid}", "/FO", "CSV", "/NH"]).strip()
        if text.startswith('"'):
            return text.split('","')[0].strip('"')
        return "未知"
    comm = Path(f"/proc/{pid}/comm")
    if comm.is_file():
        try:
            return comm.read_text(errors="replace").strip() or "未知"
        except OSError:
            return "未知"
    return _run_quiet(["ps", "-p", str(pid), "-o", "comm="]).strip() or "未知"


def kill_external(pid: int) -> None:
    """结束外部进程：Windows 连同子进程一起结束，POSIX 只结束该 PID。"""
    if os.name == "nt":
        _run_quiet(["taskkill", "/PID", str(pid), "/T", "/F"], timeout=15)
        return
    # 外部进程不是面板拉起的，不保证是进程组组长，直接结束单进程更安全
    try:
        os.kill(pid, signal.SIGTERM)
    except ProcessLookupError:
        return
    for _ in range(20):
        time.sleep(0.25)
        try:
            os.kill(pid, 0)
        except ProcessLookupError:
            return
    try:
        os.kill(pid, signal.SIGKILL)
    except ProcessLookupError:
        pass


class LogTail:
    """
    日志文件增量读取器。

    以字节偏移记录读取位置，保证中文不会被截断在多字节中间；
    首次读取只取末尾若干行，避免历史日志一次性刷满面板。
    """

    def __init__(self, path: Path, tail_lines: int = 200) -> None:
        self.path = path
        self.tail_lines = tail_lines
        self.offset = 0
        self.primed = False

    def reset_to_end(self) -> None:
        """清空显示后从文件当前末尾继续，不重复显示旧内容。"""
        self.offset = self.path.stat().st_size if self.path.is_file() else 0
        self.primed = True

    def read_new(self) -> list[str]:
        if not self.path.is_file():
            return []
        size = self.path.stat().st_size
        if not self.primed or self.offset > size:
            return self._read_tail(size)

        with open(self.path, "rb") as handle:
            handle.seek(self.offset)
            raw = handle.read()
        lines, consumed = self._split_complete(raw)
        self.offset += consumed
        return lines

    def _read_tail(self, size: int) -> list[str]:
        with open(self.path, "rb") as handle:
            start = max(0, size - 65536)
            handle.seek(start)
            raw = handle.read()
        lines, _ = self._split_complete(raw if raw.endswith(b"\n") else raw + b"\n")
        self.offset = size
        self.primed = True
        # 从文件中段截断时首行可能不完整，丢弃
        if start > 0 and lines:
            lines = lines[1:]
        return lines[-self.tail_lines:]

    @staticmethod
    def _split_complete(raw: bytes) -> tuple[list[str], int]:
        """只返回以换行结束的完整行，并给出对应字节数，避免半个中文字符。"""
        if not raw:
            return [], 0
        if raw.endswith(b"\n"):
            consumed = len(raw)
            body = raw[:-1]
        else:
            index = raw.rfind(b"\n")
            if index < 0:
                return [], 0
            consumed = index + 1
            body = raw[:index]
        chunks = body.split(b"\n")
        return [c.decode("utf-8", "replace").rstrip("\r") for c in chunks], consumed


# ---------------------------------------------------------------- 绘图组件


def rounded_points(x1: float, y1: float, x2: float, y2: float, radius: float):
    """生成圆角矩形的顶点序列，供平滑多边形使用。"""
    radius = min(radius, (x2 - x1) / 2, (y2 - y1) / 2)
    return [
        x1 + radius, y1, x2 - radius, y1, x2, y1,
        x2, y1 + radius, x2, y2 - radius, x2, y2,
        x2 - radius, y2, x1 + radius, y2, x1, y2,
        x1, y2 - radius, x1, y1 + radius, x1, y1,
    ]


def rounded_rect(canvas: tk.Canvas, x1: float, y1: float, x2: float, y2: float,
                 radius: float, **kwargs):
    """用平滑多边形近似圆角矩形，tkinter 原生没有圆角支持。"""
    return canvas.create_polygon(
        rounded_points(x1, y1, x2, y2, radius), smooth=True, splinesteps=16, **kwargs
    )


class RoundedButton(tk.Canvas):
    """自绘圆角按钮，带悬停与按下反馈，宽度按文字实测自动适配。"""

    def __init__(self, parent, text: str, command, *, width: int | None = None,
                 height: int = 32, kind: str = "primary", font=None, bg: str = CARD_BG,
                 pad: int = 18, reserve: str | None = None):
        self._label_font = tkfont.Font(root=parent, font=font) if font else tkfont.Font(root=parent)
        # 预留宽度：文字在几种状态间切换时按钮不跳动，也不会把字挤出去
        measured = max(
            self._label_font.measure(text),
            self._label_font.measure(reserve) if reserve else 0,
        )
        self._box_w = width if width else measured + pad * 2
        self._box_h = height
        super().__init__(parent, width=self._box_w, height=self._box_h, bg=bg,
                         highlightthickness=0, bd=0, cursor="hand2")
        self._command = command
        self._kind = kind
        self._label_text = text
        self._enabled = True
        self._hover = False
        self._pressed = False
        self._paint()
        self.bind("<Enter>", self._on_enter)
        self.bind("<Leave>", self._on_leave)
        self.bind("<Button-1>", self._on_press)
        self.bind("<ButtonRelease-1>", self._on_release)

    def _palette(self) -> tuple[str, str, str]:
        if not self._enabled:
            return DISABLED_BG, DISABLED_FG, DISABLED_BG
        if self._kind == "primary":
            fill = PRIMARY_PRESS if self._pressed else (PRIMARY_HOVER if self._hover else PRIMARY)
            return fill, "#FFFFFF", fill
        if self._kind == "danger":
            fill = "#FAE3E3" if (self._hover or self._pressed) else "#FDF5F5"
            return fill, "#BF3B3B", "#F0C7C7"
        fill = GHOST_HOVER if (self._hover or self._pressed) else GHOST_BG
        return fill, TEXT_2, fill

    def _paint(self) -> None:
        fill, fg, border = self._palette()
        self.delete("all")
        rounded_rect(self, 0.5, 0.5, self._box_w - 0.5, self._box_h - 0.5, 8,
                     fill=fill, outline=border, width=1)
        self.create_text(self._box_w / 2, self._box_h / 2 + 0.5,
                         text=self._label_text, fill=fg, font=self._label_font)

    def set_text(self, text: str) -> None:
        if text != self._label_text:
            self._label_text = text
            self._paint()

    def set_enabled(self, enabled: bool) -> None:
        if self._enabled == enabled:
            return
        self._enabled = enabled
        self.configure(cursor="hand2" if enabled else "arrow")
        self._hover = False
        self._pressed = False
        self._paint()

    def _on_enter(self, _event=None) -> None:
        if self._enabled:
            self._hover = True
            self._paint()

    def _on_leave(self, _event=None) -> None:
        self._hover = False
        self._pressed = False
        self._paint()

    def _on_press(self, _event=None) -> None:
        if self._enabled:
            self._pressed = True
            self._paint()

    def _on_release(self, _event=None) -> None:
        if not self._enabled:
            return
        was_pressed = self._pressed
        self._pressed = False
        self._hover = True
        self._paint()
        if was_pressed and self._command:
            self._command()


class Pill(tk.Canvas):
    """状态药丸：浅色底 + 彩色文字。"""

    def __init__(self, parent, width: int = 88, height: int = 24, font=None, bg: str = CARD_BG):
        super().__init__(parent, width=width, height=height, bg=bg,
                         highlightthickness=0, bd=0)
        self._box_w, self._box_h = width, height
        self._label_font = font
        self.set("已停止", *STATE_PILL["STOPPED"])

    def set(self, text: str, fg: str, fill: str) -> None:
        self.delete("all")
        rounded_rect(self, 0.5, 0.5, self._box_w - 0.5, self._box_h - 0.5, self._box_h / 2,
                     fill=fill, outline=fill)
        self.create_text(self._box_w / 2, self._box_h / 2 + 0.5,
                         text=text, fill=fg, font=self._label_font)


class ServiceCard(tk.Canvas):
    """单个服务卡片：圆角背景 + 状态点 + 状态药丸 + 启停按钮。"""

    def __init__(self, parent, sid: str, service: dict, panel: "Panel", font_family: str):
        super().__init__(parent, height=CARD_H, bg=BG, highlightthickness=0, bd=0)
        self.sid = sid
        self.service = service
        self.panel = panel
        self.font_family = font_family
        self._shape = None
        self._inner = tk.Frame(self, bg=CARD_BG)
        self._window = self.create_window(14, 12, window=self._inner, anchor="nw")
        self._build_inner()
        self.bind("<Configure>", self._on_resize)

    def _build_inner(self) -> None:
        inner = self._inner
        inner.grid_columnconfigure(1, weight=1)
        inner.grid_rowconfigure(0, weight=1)

        self._dot = tk.Canvas(inner, width=10, height=10, bg=CARD_BG, highlightthickness=0)
        self._dot_id = self._dot.create_oval(1, 1, 9, 9, fill=MUTED, outline="")
        self._dot.grid(row=0, column=0, sticky="w", padx=(4, 12))

        text_box = tk.Frame(inner, bg=CARD_BG)
        text_box.grid(row=0, column=1, sticky="w")

        tk.Label(
            text_box, text=self.service["name"], bg=CARD_BG, fg=TEXT,
            font=(self.font_family, 11, "bold"), anchor="w",
        ).pack(anchor="w")

        self.desc_label = tk.Label(
            text_box, text=self.service["desc"], bg=CARD_BG, fg=MUTED,
            font=(self.font_family, 9), anchor="w",
        )
        self.desc_label.pack(anchor="w", pady=(3, 0))

        self.pill = Pill(inner, font=(self.font_family, 8))
        self.pill.grid(row=0, column=2, sticky="e", padx=(10, 12))

        actions = tk.Frame(inner, bg=CARD_BG)
        actions.grid(row=0, column=3, sticky="e")

        self.start_button = RoundedButton(
            actions, "启动", lambda: self.panel.on_start(self.sid),
            height=32, kind="primary", font=(self.font_family, 9), reserve="重试",
        )
        self.start_button.pack(side="left", padx=(0, 8))

        self.stop_button = RoundedButton(
            actions, "停止", lambda: self.panel.on_stop(self.sid),
            height=32, kind="danger", font=(self.font_family, 9), reserve="强制停止",
        )
        self.stop_button.pack(side="left")
        self.stop_button.set_enabled(False)

    def _on_resize(self, _event=None) -> None:
        width = self.winfo_width()
        if width <= 1:
            return
        points = rounded_points(1, 1, width - 1, CARD_H - 1, 12)
        if self._shape is None:
            self._shape = self.create_polygon(
                points, smooth=True, splinesteps=16, fill=CARD_BG, outline=BORDER, width=1
            )
            self.tag_lower(self._shape)
        else:
            # 只更新顶点，避免拖动窗口时反复删除重建导致闪烁
            self.coords(self._shape, *points)
        self.coords(self._window, 14, 12)
        self.itemconfigure(self._window, width=width - 28, height=CARD_H - 24)

    def apply_state(self, state: str, detail: str) -> None:
        fg, fill = STATE_PILL[state]
        self.pill.set(STATE_TEXT[state], fg, fill)
        self._dot.itemconfigure(self._dot_id, fill=fg)

        description = f"{self.service['desc']} · {detail}" if detail else self.service["desc"]
        self.desc_label.configure(text=description)

        if state == "STARTING":
            self.start_button.set_enabled(False)
            self.start_button.set_text("启动")
            self.stop_button.set_enabled(True)
            self.stop_button.set_text("取消")
        elif state == "STOPPING":
            self.start_button.set_enabled(False)
            self.start_button.set_text("启动")
            self.stop_button.set_enabled(False)
            self.stop_button.set_text("停止中")
        elif state in ("RUNNING", "EXTERNAL"):
            self.start_button.set_enabled(False)
            self.start_button.set_text("启动")
            # 外部启动的进程按端口反查 PID 结束，点击后会先弹确认框
            self.stop_button.set_enabled(True)
            self.stop_button.set_text("停止" if state == "RUNNING" else "强制停止")
        elif state == "FAILED":
            self.start_button.set_enabled(True)
            self.start_button.set_text("重试")
            self.stop_button.set_enabled(False)
            self.stop_button.set_text("停止")
        else:
            self.start_button.set_enabled(True)
            self.start_button.set_text("启动")
            self.stop_button.set_enabled(False)
            self.stop_button.set_text("停止")


# ---------------------------------------------------------------- 主窗口


class Panel(tk.Tk):
    """控制面板主窗口。"""

    def __init__(self) -> None:
        super().__init__()
        self.title("VerFlow 控制面板")
        self.configure(bg=BG)
        self.resizable(True, True)
        self.minsize(MIN_W, MIN_H)

        self.font_family = self._pick_font((
            "Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC",
            "Noto Sans CJK SC", "WenQuanYi Micro Hei", "DejaVu Sans",
        ))
        self.mono_family = self._pick_font((
            "Cascadia Mono", "Consolas", "JetBrains Mono", "DejaVu Sans Mono", "Courier New",
        ))

        self.events: queue.Queue = queue.Queue()
        self.procs: dict[str, subprocess.Popen] = {}
        self.started_at: dict[str, float] = {}
        self.state: dict[str, str] = {sid: "STOPPED" for sid in SERVICES}
        self.detail: dict[str, str] = {sid: "" for sid in SERVICES}
        self.cards: dict[str, ServiceCard] = {}
        self._launching: set[str] = set()
        self._stopping: set[str] = set()
        self._all_mode: str | None = None
        self._settle_until: dict[str, float] = {}
        self._monitor_stop = threading.Event()

        self.event_log: deque[str] = deque(maxlen=500)
        self._last_event_rendered = 0
        self.tails = {
            "backend": LogTail(LOG_DIR / "backend.log"),
            "web": LogTail(LOG_DIR / "web.log"),
        }
        self.active_tab = "backend"
        self.logs_visible = True
        self.show_heartbeat = False    # 是否显示面板探活产生的心跳日志
        self.auto_wrap = False         # 日志是否自动换行（开启后长日志折行，横向滚动条消失）
        self._heartbeat_hinted = False  # 每组日志只提示一次「心跳已隐藏」
        self._expanded_size: tuple[int, int] | None = None

        self.java_home, self.java_exe = find_java()

        self._build_ui()
        self._center()
        self.protocol("WM_DELETE_WINDOW", self._on_close)
        threading.Thread(target=self._monitor_loop, daemon=True).start()
        self.after(200, self._drain_events)
        self.after(600, self._refresh_logs)

    # ------------------------------------------------------------ 基础

    def _pick_font(self, names: tuple[str, ...]) -> str:
        available = set(tkfont.families())
        for name in names:
            if name in available:
                return name
        return "TkDefaultFont"

    def _center(self) -> None:
        """初始尺寸按屏幕比例取，避免在大屏上只占一小块。"""
        self.update_idletasks()
        screen_w = self.winfo_screenwidth()
        screen_h = self.winfo_screenheight()
        width = min(1280, max(880, int(screen_w * 0.72)))
        height = min(880, max(520, int(screen_h * 0.78)))
        self._expanded_size = (width, height)
        x = max(0, (screen_w - width) // 2)
        y = max(0, (screen_h - height) // 3)
        self.geometry(f"{width}x{height}+{x}+{y}")

    # ------------------------------------------------------------ 界面

    def _build_ui(self) -> None:
        body = tk.Frame(self, bg=BG, padx=24, pady=18)
        body.pack(fill="both", expand=True)

        header = tk.Frame(body, bg=BG)
        header.pack(fill="x")
        tk.Label(
            header, text="VerFlow 控制面板", bg=BG, fg=TEXT,
            font=(self.font_family, 14, "bold"), anchor="w",
        ).pack(side="left")
        tk.Label(
            header, text="本地开发服务 · 一键启停与实时日志", bg=BG, fg=MUTED,
            font=(self.font_family, 9), anchor="w",
        ).pack(side="left", padx=(12, 0), pady=(4, 0))

        # 收起/展开按钮放在标题栏，确保日志区折叠后仍可点击重新展开
        self.toggle_button = RoundedButton(
            header, "收起", lambda: self._toggle_logs(), height=34,
            kind="ghost", font=(self.font_family, 9), bg=BG, pad=12,
        )
        self.toggle_button.pack(side="right", padx=(0, 8))

        self.all_button = RoundedButton(
            header, "一键启动", self._on_all, height=34,
            kind="primary", font=(self.font_family, 9), bg=BG, reserve="停止中…",
        )
        self.all_button.pack(side="right")

        cards = tk.Frame(body, bg=BG)
        cards.pack(fill="x", pady=(16, 0))
        for sid, service in SERVICES.items():
            card = ServiceCard(cards, sid, service, self, self.font_family)
            card.pack(fill="x", pady=(0, 10))
            self.cards[sid] = card

        self.log_frame = tk.Frame(body, bg=BG)
        self.log_frame.pack(fill="both", expand=True, pady=(4, 0))
        self._build_log_panel(self.log_frame)

        self.footer = tk.Frame(body, bg=BG)
        self.footer.pack(fill="x", pady=(10, 0))
        tk.Label(
            self.footer, textvariable=self.status_var, bg=BG, fg=TEXT_2,
            font=(self.font_family, 8), anchor="w",
        ).pack(side="left")
        tk.Label(
            self.footer, textvariable=self.env_var, bg=BG, fg=MUTED,
            font=(self.font_family, 8), anchor="e",
        ).pack(side="right")
        self._render_env_line()

    def _build_log_panel(self, parent: tk.Frame) -> None:
        bar = tk.Frame(parent, bg=BG)
        bar.pack(fill="x", pady=(0, 6))

        self.tab_widgets: dict[str, tuple[tk.Label, tk.Frame]] = {}
        for key, label in (("backend", "后端日志"), ("web", "前端日志"), ("event", "面板事件")):
            holder = tk.Frame(bar, bg=BG)
            holder.pack(side="left", padx=(0, 16))
            text = tk.Label(
                holder, text=label, bg=BG, fg=MUTED,
                font=(self.font_family, 9), cursor="hand2", padx=1, pady=3,
            )
            text.pack()
            underline = tk.Frame(holder, bg=BG, height=2)
            underline.pack(fill="x", pady=(1, 0))
            text.bind("<Button-1>", lambda _e, k=key: self._switch_tab(k))
            self.tab_widgets[key] = (text, underline)

        tools = tk.Frame(bar, bg=BG)
        tools.pack(side="right")
        RoundedButton(
            tools, "目录", self._open_log_dir, height=24,
            kind="ghost", font=(self.font_family, 8), bg=BG, pad=12,
        ).pack(side="right", padx=(6, 0))
        RoundedButton(
            tools, "清空", self._clear_log, height=24,
            kind="ghost", font=(self.font_family, 8), bg=BG, pad=12,
        ).pack(side="right", padx=(6, 0))
        self.heartbeat_button = RoundedButton(
            tools, "心跳已隐藏", self._toggle_heartbeat, height=24,
            kind="ghost", font=(self.font_family, 8), bg=BG, pad=12,
            reserve="心跳已隐藏",
        )
        self.heartbeat_button.pack(side="right", padx=(6, 0))
        self.wrap_button = RoundedButton(
            tools, "换行关", self._toggle_auto_wrap, height=24,
            kind="ghost", font=(self.font_family, 8), bg=BG, pad=12,
            reserve="换行开",
        )
        self.wrap_button.pack(side="right", padx=(6, 0))

        shell = tk.Frame(parent, bg=BORDER, padx=1, pady=1)
        shell.pack(fill="both", expand=True)
        shell.grid_rowconfigure(0, weight=1)
        shell.grid_columnconfigure(0, weight=1)

        self.log_text = tk.Text(
            shell, bg=LOG_BG, fg=TEXT_2, relief="flat", bd=0, wrap="none",
            font=(self.mono_family, 9), padx=12, pady=8, height=6,
            highlightthickness=0, insertwidth=0, spacing1=1, spacing3=1,
        )
        vbar = ttk.Scrollbar(shell, orient="vertical", command=self.log_text.yview)
        hbar = ttk.Scrollbar(shell, orient="horizontal", command=self.log_text.xview)
        self.log_text.configure(yscrollcommand=vbar.set, xscrollcommand=hbar.set)

        self.log_text.tag_configure("err", foreground="#B91C1C")
        self.log_text.tag_configure("warn", foreground="#B45309")
        self.log_text.tag_configure("info", foreground="#4B5563")
        self.log_text.tag_configure("meta", foreground="#9CA3AF")
        self.log_text.configure(state="disabled")

        self.log_text.grid(row=0, column=0, sticky="nsew")
        vbar.grid(row=0, column=1, sticky="ns")
        hbar.grid(row=1, column=0, sticky="ew")

        self._switch_tab("backend")

    def _toggle_logs(self) -> None:
        """折叠日志区：收起时缩到内容高度，展开时恢复折叠前的尺寸。"""
        if self.logs_visible:
            self._expanded_size = (self.winfo_width(), self.winfo_height())
            self.log_frame.pack_forget()
            self.minsize(MIN_W, COMPACT_MIN_H)
            self.update_idletasks()
            compact = max(self.winfo_reqheight(), COMPACT_MIN_H)
            self.geometry(f"{self.winfo_width()}x{compact}")
            self.logs_visible = False
            self.toggle_button.set_text("展开")
        else:
            self.log_frame.pack(fill="both", expand=True, pady=(4, 0), before=self.footer)
            self.minsize(MIN_W, MIN_H)
            width, height = self._expanded_size or (self.winfo_width(), int(MIN_H * 1.4))
            self.geometry(f"{width}x{max(height, MIN_H)}")
            self.logs_visible = True
            self.toggle_button.set_text("收起")

    def _switch_tab(self, key: str) -> None:
        self.active_tab = key
        for name, (text, underline) in self.tab_widgets.items():
            selected = name == key
            text.configure(fg=PRIMARY if selected else MUTED)
            underline.configure(bg=PRIMARY if selected else BG)
        self._render_log_view()

    def _render_log_view(self) -> None:
        """按当前页签和心跳开关重建日志内容（切页签、切心跳开关共用）。"""
        self.log_text.configure(state="normal")
        self.log_text.delete("1.0", "end")
        self.log_text.configure(state="disabled")
        self._heartbeat_hinted = False

        if self.active_tab == "event":
            for line in list(self.event_log):
                self._append_line(line, "meta")
            self._last_event_rendered = len(self.event_log)
            return

        tail = self.tails[self.active_tab]
        tail.primed = False
        tail.offset = 0
        history, hidden = self._split_heartbeat(tail.read_new())
        if history:
            self._append_line(
                f"—— 以下 {len(history)} 行为历史日志（{tail.path.name}），服务停止后文件仍保留 ——",
                "meta",
            )
            for line in history:
                self._append_line(line, self._tag_for(line))
        if hidden:
            self._heartbeat_hinted = True
            self._append_line(f"{HEARTBEAT_HINT}（其中 {hidden} 条）", "meta")
        # 只滚垂直到末尾，不重置横向滚动位置：日志很长时横向滚动到右侧后，
        # 新日志/心跳到来不应把视图拽回最左边。see("end") 会同时调整横向视图，不能用。
        self.log_text.yview_moveto(1.0)

    def _toggle_heartbeat(self) -> None:
        """切换是否显示面板探活产生的心跳日志，仅影响面板显示，不改日志文件。"""
        self.show_heartbeat = not self.show_heartbeat
        self.heartbeat_button.set_text("心跳显示中" if self.show_heartbeat else "心跳已隐藏")
        self._render_log_view()

    def _toggle_auto_wrap(self) -> None:
        """切换日志自动换行：开启后长日志在面板宽度内折行，无需横向拖动。"""
        self.auto_wrap = not self.auto_wrap
        self.log_text.configure(wrap="word" if self.auto_wrap else "none")
        self.wrap_button.set_text("换行开" if self.auto_wrap else "换行关")
        # 切换 wrap 会重排全部文本，滚到底部；横向位置在换行模式下无意义，不重置。
        self.log_text.yview_moveto(1.0)

    def _split_heartbeat(self, lines: list[str]) -> tuple[list[str], int]:
        """按心跳开关过滤一批日志行，返回（可见行, 被隐藏的心跳行数）。"""
        if self.show_heartbeat:
            return lines, 0
        visible = [line for line in lines if not is_heartbeat_line(line)]
        return visible, len(lines) - len(visible)

    # ------------------------------------------------------------ 状态栏

    @property
    def status_var(self) -> tk.StringVar:
        if not hasattr(self, "_status_var"):
            self._status_var = tk.StringVar(value="就绪")
        return self._status_var

    @property
    def env_var(self) -> tk.StringVar:
        if not hasattr(self, "_env_var"):
            self._env_var = tk.StringVar()
        return self._env_var

    def _render_env_line(self) -> None:
        if self.java_exe:
            self.env_var.set(f"JDK {java_major(self.java_exe)} · {self.java_home}")
        else:
            self.env_var.set("未找到 JDK 21+，后端无法启动")

    def _log_event(self, message: str) -> None:
        line = f"{datetime.now():%H:%M:%S}  {message}"
        self.status_var.set(line)
        self.event_log.append(line)
        if self.active_tab == "event":
            self._append_line(line, "meta")
            self._last_event_rendered = len(self.event_log)

    def _post(self, kind: str, *payload) -> None:
        self.events.put((kind, *payload))

    def _drain_events(self) -> None:
        try:
            while True:
                item = self.events.get_nowait()
                kind = item[0]
                if kind == "state":
                    self._apply_state(item[1], item[2], item[3])
                elif kind == "status":
                    self.status_var.set(item[1])
                elif kind == "ui":
                    self._handle_ui(item[1])
                else:
                    self._log_event(item[1])
        except queue.Empty:
            pass
        self.after(200, self._drain_events)

    def _handle_ui(self, action: str) -> None:
        """后台流程需要回到主线程执行的界面动作。"""
        if action == "open_web":
            self._open_web()
        elif action == "sync_all":
            self._sync_all_button()

    def _apply_state(self, sid: str, state: str, detail: str) -> None:
        self.state[sid] = state
        self.detail[sid] = detail
        self.cards[sid].apply_state(state, detail)
        self._sync_all_button()

    # ------------------------------------------------------------ 日志显示

    def _tag_for(self, line: str) -> str:
        upper = line.upper()
        if "ERROR" in upper or "EXCEPTION" in upper:
            return "err"
        if "WARN" in upper:
            return "warn"
        return "info"

    def _append_line(self, line: str, tag: str) -> None:
        self.log_text.configure(state="normal")
        self.log_text.insert("end", line + "\n", tag)
        self.log_text.configure(state="disabled")

    def _append_log_line(self, line: str, tag: str) -> None:
        """增量写入一行日志；心跳行在关闭显示时丢弃，且只提示一次。"""
        if not self.show_heartbeat and is_heartbeat_line(line):
            if not self._heartbeat_hinted:
                self._heartbeat_hinted = True
                self._append_line(HEARTBEAT_HINT, "meta")
            return
        self._append_line(line, tag)

    def _refresh_logs(self) -> None:
        try:
            if self.logs_visible:
                if self.active_tab == "event":
                    pending = list(self.event_log)[self._last_event_rendered:]
                    for line in pending:
                        self._append_line(line, "meta")
                    self._last_event_rendered = len(self.event_log)
                else:
                    for line in self.tails[self.active_tab].read_new():
                        self._append_log_line(line, self._tag_for(line))

                total = int(self.log_text.index("end-1c").split(".")[0])
                if total > 1200:
                    self.log_text.configure(state="normal")
                    self.log_text.delete("1.0", "300.0")
                    self.log_text.configure(state="disabled")
                # 只滚垂直到末尾，保留用户当前的横向滚动位置（见 _render_log_view 说明）
                self.log_text.yview_moveto(1.0)
        except Exception:
            pass
        self.after(int(LOG_INTERVAL * 1000), self._refresh_logs)

    def _clear_log(self) -> None:
        self.log_text.configure(state="normal")
        self.log_text.delete("1.0", "end")
        self.log_text.configure(state="disabled")
        self._heartbeat_hinted = False
        if self.active_tab in self.tails:
            self.tails[self.active_tab].reset_to_end()
        else:
            self._last_event_rendered = len(self.event_log)

    def _open_log_dir(self) -> None:
        LOG_DIR.mkdir(parents=True, exist_ok=True)
        try:
            if os.name == "nt":
                os.startfile(str(LOG_DIR))  # noqa: S606
            elif sys.platform == "darwin":
                subprocess.Popen(["open", str(LOG_DIR)])
            else:
                subprocess.Popen(["xdg-open", str(LOG_DIR)])
        except Exception as exc:
            self._log_event(f"打开日志目录失败：{exc}")

    # ------------------------------------------------------------ 启停动作

    def on_start(self, sid: str) -> None:
        if self.state[sid] in ("STARTING", "RUNNING", "EXTERNAL", "STOPPING"):
            return
        if sid in self._launching:
            return
        threading.Thread(target=self._start_service, args=(sid,), daemon=True).start()

    def on_stop(self, sid: str) -> None:
        if sid in self._stopping:
            return
        proc = self.procs.get(sid)
        if proc is not None and proc.poll() is None:
            threading.Thread(target=self._stop_service, args=(sid,), daemon=True).start()
            return

        # 不是面板拉起的：按端口反查进程，确认后结束
        service = SERVICES[sid]
        pids = port_pids(service["port"])
        if not pids:
            self._log_event(f"未找到占用 {service['port']} 端口的进程")
            return
        detail = "\n".join(f"PID {pid} · {process_name(pid)}" for pid in pids)
        confirmed = messagebox.askyesno(
            "结束外部进程",
            f"{service['name']} 不是由面板启动的。\n\n"
            f"将结束占用端口 {service['port']} 的进程：\n\n{detail}\n\n确定继续吗？",
            parent=self,
        )
        if confirmed:
            threading.Thread(target=self._kill_pids, args=(sid, pids), daemon=True).start()

    def _kill_pids(self, sid: str, pids: list[int]) -> None:
        """结束指定 PID 并等待端口释放，用于处理非面板启动的进程。"""
        service = SERVICES[sid]
        self._stopping.add(sid)
        self._post("state", sid, "STOPPING", "")
        try:
            for pid in pids:
                self._post("event", f"正在结束 PID {pid}（{process_name(pid)}）")
                kill_external(pid)
            deadline = time.time() + 10
            while time.time() < deadline and tcp_ok(service["port"]):
                time.sleep(0.4)
            if tcp_ok(service["port"]):
                self._post("event", f"{service['name']} 端口仍被占用，可能权限不足")
        except Exception as exc:
            self._post("event", f"结束外部进程失败：{exc}")
        finally:
            self._stopping.discard(sid)
            self._settle_until[sid] = time.time() + SETTLE_SECONDS
            self._post("state", sid, "STOPPED", "")
            self._post("event", f"{service['name']} 已停止")

    def _start_service(self, sid: str) -> None:
        """单个服务的启动，不阻塞等待就绪。"""
        self._launch_process(sid)

    def _launch_process(self, sid: str) -> subprocess.Popen | None:
        """拉起子进程并返回 Popen；命令组装失败或抛异常时返回 None。"""
        service = SERVICES[sid]
        self._launching.add(sid)
        self._post("state", sid, "STARTING", "")
        try:
            LOG_DIR.mkdir(parents=True, exist_ok=True)
            env = os.environ.copy()
            command = self._build_command(sid, service, env)
            if command is None:
                return None

            with open(LOG_DIR / f"{sid}.log", "a", encoding="utf-8", errors="replace") as log:
                log.write(f"\n===== {datetime.now():%Y-%m-%d %H:%M:%S} 启动 =====\n")
                log.flush()
                proc = self._spawn(command, service["cwd"], env, log)

            self.procs[sid] = proc
            self.started_at[sid] = time.time()
            self._post("event", f"{service['name']} 已拉起，PID {proc.pid}")
            return proc
        except Exception as exc:  # 启动失败必须明确告知，不能静默
            self._post("state", sid, "FAILED", "启动异常")
            self._post("event", f"{service['name']} 启动失败：{exc}")
            return None
        finally:
            self._launching.discard(sid)

    # ------------------------------------------------------------ 一键启动

    def _on_all(self) -> None:
        """一键操作：有服务在运行时执行停止，否则按后端->前端的顺序整套启动。"""
        if self._all_mode:
            return
        if not self._any_ready():
            self._all_mode = "start"
            self._sync_all_button()
            threading.Thread(target=self._start_all_flow, daemon=True).start()
            return

        # 停止前先收集不是面板拉起的进程，这类进程要用户确认后才结束
        externals: dict[str, list[int]] = {}
        for sid in SERVICES:
            proc = self.procs.get(sid)
            if proc is None or proc.poll() is not None:
                pids = port_pids(SERVICES[sid]["port"])
                if pids:
                    externals[sid] = pids
        if externals:
            lines = "\n".join(
                f"{SERVICES[sid]['name']}：PID " + "、".join(str(p) for p in pids)
                for sid, pids in externals.items()
            )
            if not messagebox.askyesno(
                "一键停止",
                f"以下服务不是由面板启动的：\n\n{lines}\n\n将一并结束，确定吗？",
                parent=self,
            ):
                return

        self._all_mode = "stop"
        self._sync_all_button()
        threading.Thread(target=self._stop_all_flow, args=(externals,), daemon=True).start()

    def _any_ready(self) -> bool:
        """是否有服务处于运行状态（不区分是否由面板启动）。"""
        return any(self.state[sid] in ("RUNNING", "EXTERNAL") for sid in SERVICES)

    def _sync_all_button(self) -> None:
        if self._all_mode == "start":
            self.all_button.set_enabled(False)
            self.all_button.set_text("启动中…")
            return
        if self._all_mode == "stop":
            self.all_button.set_enabled(False)
            self.all_button.set_text("停止中…")
            return
        self.all_button.set_enabled(True)
        self.all_button.set_text("一键停止" if self._any_ready() else "一键启动")

    def _start_all_flow(self) -> None:
        try:
            self._post("event", "一键启动：正在启动后端")
            if not self._ensure_running("backend", BACKEND_TIMEOUT):
                self._post("event", "后端未就绪，一键启动中止")
                return
            self._post("event", "后端已就绪，正在启动前端")
            if not self._ensure_running("web", WEB_TIMEOUT):
                self._post("event", "前端未就绪，请查看前端日志")
                return
            self._post("status", "全部就绪")
            self._post("event", "后端与前端均已就绪，正在打开浏览器")
            self._post("ui", "open_web")
        except Exception as exc:
            self._post("event", f"一键启动异常：{exc}")
        finally:
            self._all_mode = None
            self._post("ui", "sync_all")

    def _stop_all_flow(self, externals: dict[str, list[int]]) -> None:
        """一键停止：先停前端再停后端，避免前端继续向后端发请求。"""
        try:
            for sid in ("web", "backend"):
                if self._stop_process(sid):
                    continue
                pids = externals.get(sid)
                if pids:
                    self._kill_pids(sid, pids)
                else:
                    self._post("event", f"{SERVICES[sid]['name']} 未在运行，跳过")
            self._post("status", "已全部停止")
        except Exception as exc:
            self._post("event", f"一键停止异常：{exc}")
        finally:
            self._all_mode = None
            self._post("ui", "sync_all")

    def _ensure_running(self, sid: str, timeout: float) -> bool:
        """确保服务处于运行状态：已就绪直接返回，否则启动并等待健康检查。"""
        service = SERVICES[sid]
        if self._is_healthy(service):
            self._post("event", f"{service['name']} 已在运行，跳过启动")
            return True
        proc = self.procs.get(sid)
        if proc is None or proc.poll() is not None:
            proc = self._launch_process(sid)
            if proc is None:
                return False
        return self._wait_ready(sid, service, proc, timeout)

    def _wait_ready(self, sid: str, service: dict, proc, timeout: float) -> bool:
        """轮询健康检查直到就绪；进程提前退出或超时返回 False。"""
        deadline = time.time() + timeout
        started = time.time()
        last_mark = -1
        while time.time() < deadline:
            if self._is_healthy(service):
                self._post("event", f"{service['name']} 已就绪")
                return True
            if proc is not None and proc.poll() is not None:
                self._post("event", f"{service['name']} 启动后退出（退出码 {proc.returncode}）")
                return False
            waited = int(time.time() - started)
            if waited // 5 != last_mark:
                last_mark = waited // 5
                self._post("status", f"等待{service['name']}就绪… {waited}s")
            time.sleep(1)
        self._post("event", f"{service['name']} 等待超时（{int(timeout)}s）")
        return False

    def _open_web(self) -> None:
        try:
            webbrowser.open(WEB_URL)
            self._log_event(f"已用默认浏览器打开 {WEB_URL}")
        except Exception as exc:
            self._log_event(f"打开浏览器失败：{exc}")

    def _stop_service(self, sid: str) -> None:
        self._stop_process(sid)

    def _stop_process(self, sid: str) -> bool:
        """同步结束一个由面板拉起的服务，返回是否真的执行了停止。"""
        proc = self.procs.get(sid)
        if proc is None or proc.poll() is not None:
            return False
        service = SERVICES[sid]
        self._stopping.add(sid)
        self._post("state", sid, "STOPPING", "")
        self._post("event", f"正在停止{service['name']}……")
        try:
            self._terminate(proc)
        except Exception as exc:
            self._post("event", f"停止失败：{exc}")
        finally:
            self.procs.pop(sid, None)
            self.started_at.pop(sid, None)
            self._stopping.discard(sid)
            self._settle_until[sid] = time.time() + SETTLE_SECONDS
            self._post("state", sid, "STOPPED", "")
            self._post("event", f"{service['name']} 已停止")
        return True

    def _terminate(self, proc: subprocess.Popen) -> None:
        """结束进程树：Windows 用 taskkill /T，POSIX 用进程组信号。"""
        if os.name == "nt":
            subprocess.run(
                ["taskkill", "/PID", str(proc.pid), "/T", "/F"],
                capture_output=True,
                creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
            )
            try:
                proc.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proc.kill()
            return

        try:
            os.killpg(os.getpgid(proc.pid), signal.SIGTERM)
        except ProcessLookupError:
            return
        try:
            proc.wait(timeout=10)
        except subprocess.TimeoutExpired:
            try:
                os.killpg(os.getpgid(proc.pid), signal.SIGKILL)
            except ProcessLookupError:
                pass
            proc.wait(timeout=5)

    def _build_command(self, sid: str, service: dict, env: dict) -> list[str] | None:
        if service["kind"] == "java":
            # 目前只有后端使用 java 分支
            return self._prepare_backend(env)

        npm = shutil.which("npm")
        if not npm:
            self._post("state", sid, "FAILED", "未找到 npm")
            self._post("event", "未找到 npm，请确认 Node.js 已加入 PATH")
            return None
        if not (WEB_DIR / "node_modules").is_dir():
            self._post("state", sid, "FAILED", "缺少依赖")
            self._post("event", "缺少 verflow-web/node_modules，请先执行 npm install")
            return None
        if os.name == "nt":
            return ["cmd", "/c", "npm", "run", "dev"]
        return [npm, "run", "dev"]

    def _prepare_backend(self, env: dict) -> list[str] | None:
        if not self.java_exe or not self.java_home:
            self._post("state", "backend", "FAILED", "未找到 JDK 21+")
            self._post("event", "未找到 JDK 21+，请安装或设置 VERFLOW_JAVA_HOME")
            return None

        env["JAVA_HOME"] = self.java_home
        env["PATH"] = os.path.join(self.java_home, "bin") + os.pathsep + env.get("PATH", "")

        jar = self._find_jar()
        rebuild_reason = ""
        if jar is None:
            rebuild_reason = "未找到 jar，正在执行 mvn -DskipTests package"
        elif self._sources_newer_than_jar(jar):
            rebuild_reason = "源码有更新，正在重新构建后端"
        if rebuild_reason:
            self._post("state", "backend", "STARTING", "构建中")
            self._post("event", rebuild_reason)
            if not self._build_backend(env):
                self._post("state", "backend", "FAILED", "构建失败")
                self._post("event", "构建失败，详见后端日志")
                return None
            jar = self._find_jar()
            if jar is None:
                self._post("state", "backend", "FAILED", "构建产物缺失")
                self._post("event", "构建成功但未找到 jar，请检查 pom 配置")
                return None

        dot_env = load_env_file(SERVER_DIR / ".env")
        if dot_env:
            env.update(dot_env)
        else:
            self._post("event", "未找到 verflow-server/.env，后端可能无法连接数据库")

        return [self.java_exe, "-jar", str(jar)]

    def _find_jar(self) -> Path | None:
        target = SERVER_DIR / "target"
        jars = [p for p in target.glob("verflow-server-*.jar") if not p.name.endswith(".original")]
        if not jars:
            return None
        return max(jars, key=lambda p: p.stat().st_mtime)

    def _sources_newer_than_jar(self, jar: Path) -> bool:
        """判断源码或 pom 是否比 jar 新。

        面板原本只在缺少 jar 时才构建，改完代码点“一键启动”会继续跑旧包，
        导致新接口 404 且没有任何提示。这里按修改时间判断，源码有改动就重新构建。
        """
        try:
            jar_mtime = jar.stat().st_mtime
        except OSError:
            return True
        watched = [SERVER_DIR / "pom.xml"]
        watched.extend(SERVER_DIR.glob("src/main/java/**/*.java"))
        watched.extend(SERVER_DIR.glob("src/main/resources/**/*"))
        for path in watched:
            try:
                if path.is_file() and path.stat().st_mtime > jar_mtime:
                    return True
            except OSError:
                continue
        return False

    def _build_backend(self, env: dict) -> bool:
        mvn = shutil.which("mvn")
        if not mvn:
            self._post("event", "未找到 mvn，请确认 Maven 已加入 PATH")
            return False
        if os.name == "nt":
            command = ["cmd", "/c", "mvn", "-DskipTests", "package", "-B"]
        else:
            command = [mvn, "-DskipTests", "package", "-B"]

        with open(LOG_DIR / "backend.log", "a", encoding="utf-8", errors="replace") as log:
            log.write(f"\n===== {datetime.now():%Y-%m-%d %H:%M:%S} 构建 =====\n")
            log.flush()
            proc = self._spawn(command, SERVER_DIR, env, log)
            return proc.wait() == 0

    def _spawn(self, command: list[str], cwd: Path, env: dict, log) -> subprocess.Popen:
        kwargs = {
            "cwd": str(cwd),
            "env": env,
            "stdout": log,
            "stderr": subprocess.STDOUT,
            "stdin": subprocess.DEVNULL,
            "close_fds": True,
        }
        if os.name == "nt":
            kwargs["creationflags"] = getattr(subprocess, "CREATE_NO_WINDOW", 0)
        else:
            # 独立进程组，停止时可整组结束
            kwargs["start_new_session"] = True
        return subprocess.Popen(command, **kwargs)

    # ------------------------------------------------------------ 状态轮询

    def _monitor_loop(self) -> None:
        while not self._monitor_stop.is_set():
            for sid, service in SERVICES.items():
                try:
                    self._probe(sid, service)
                except Exception:
                    pass
            self._monitor_stop.wait(POLL_INTERVAL)

    def _probe(self, sid: str, service: dict) -> None:
        """
        双重信号判定：
        - 进程存活 + 健康检查通过 -> 运行中
        - 进程存活但未通过 -> 启动中
        - 无进程但端口健康 -> 外部运行（例如在 IDEA 里跑着）
        """
        if sid in self._stopping:
            return
        proc = self.procs.get(sid)
        alive = proc is not None and proc.poll() is None
        healthy = self._is_healthy(service)

        # 停止后端口尚未释放，静默期内保持已停止，避免误判为外部运行
        if not alive and sid in self._settle_until:
            if time.time() < self._settle_until[sid]:
                self._post("state", sid, "STOPPED", "")
                return
            self._settle_until.pop(sid, None)

        if alive and healthy:
            self._post("state", sid, "RUNNING", self._runtime_text(sid, proc.pid))
        elif alive:
            self._post("state", sid, "STARTING", "")
        elif healthy:
            self._post("state", sid, "EXTERNAL", "")
        elif proc is not None:
            self._post("state", sid, "FAILED", f"退出码 {proc.returncode}")
        else:
            self._post("state", sid, "STOPPED", "")

    def _is_healthy(self, service: dict) -> bool:
        if service.get("health"):
            return http_ok(service["health"])
        return tcp_ok(service["port"])

    def _runtime_text(self, sid: str, pid: int) -> str:
        seconds = max(0, int(time.time() - self.started_at.get(sid, time.time())))
        if seconds < 60:
            uptime = f"{seconds}s"
        elif seconds < 3600:
            uptime = f"{seconds // 60}m{seconds % 60:02d}s"
        else:
            uptime = f"{seconds // 3600}h{seconds % 3600 // 60:02d}m"
        return f"PID {pid} · {uptime}"

    # ------------------------------------------------------------ 生命周期

    def _on_close(self) -> None:
        self._monitor_stop.set()
        self.destroy()


def main() -> int:
    if os.name == "nt":
        try:
            import ctypes

            ctypes.windll.shcore.SetProcessDpiAwareness(1)
        except Exception:
            pass
    try:
        app = Panel()
    except tk.TclError as exc:
        print(f"无法创建窗口：{exc}", file=sys.stderr)
        return 1
    app.mainloop()
    return 0


if __name__ == "__main__":
    sys.exit(main())
