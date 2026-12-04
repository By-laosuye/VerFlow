#!/usr/bin/env bash
# VerFlow 本地开发控制面板启动脚本（Linux / macOS）
# 作者：laosuye

set -e
cd "$(dirname "$0")"

for candidate in python3 python3.14 python3.13 python3.12 python3.11; do
    if command -v "$candidate" >/dev/null 2>&1 && "$candidate" -c "import tkinter" >/dev/null 2>&1; then
        exec "$candidate" panel.py
    fi
done

echo "未找到带 tkinter 的 Python 3。" >&2
echo "Ubuntu / Debian 可执行：sudo apt install python3-tk" >&2
exit 1
