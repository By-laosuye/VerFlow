@echo off
rem VerFlow dev panel launcher for Windows.
rem Finds a Python 3 interpreter that has tkinter, then opens the panel window.
rem Author: laosuye

setlocal
cd /d "%~dp0"

set "PYVER="
for %%V in (3.14 3.13 3.12 3.11 3.10) do (
    if not defined PYVER (
        py -%%V -c "import tkinter" >nul 2>nul
        if not errorlevel 1 set "PYVER=%%V"
    )
)

if not defined PYVER (
    echo.
    echo [VerFlow] No Python 3 with tkinter was found.
    echo Install Python 3 from https://www.python.org/downloads/ and enable tcl/tk.
    echo.
    pause
    exit /b 1
)

where pyw >nul 2>nul
if errorlevel 1 (
    py -%PYVER% "%~dp0panel.py"
) else (
    start "" pyw -%PYVER% "%~dp0panel.py"
)
