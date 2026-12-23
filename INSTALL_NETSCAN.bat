@echo off
setlocal
title NetScan - First installation
cd /d "%~dp0" || exit /b 1
where py.exe >nul 2>&1
if errorlevel 1 goto python
py -3 -IB server\deploy\setup_windows.py
goto done
:python
python -IB server\deploy\setup_windows.py
:done
if errorlevel 1 echo Installation not confirmed. See output above.
pause
