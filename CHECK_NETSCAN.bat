@echo off
setlocal
title NetScan - Private APK check
cd /d "%~dp0" || exit /b 1
where py.exe >nul 2>&1
if errorlevel 1 goto python
py -3 -IB server\deploy\windows.py
goto done
:python
python -IB server\deploy\windows.py
:done
if errorlevel 1 echo Check failed. See output above.
pause
