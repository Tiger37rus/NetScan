@echo off
setlocal EnableExtensions DisableDelayedExpansion
title NetScan - Local APK lab
cd /d "%~dp0" || goto fail
set "APK=%USERPROFILE%\Desktop\Project\NetScan\Releases\NetScan-0.0.4-Alpha-build4.apk"
if not exist "%APK%" (
 echo APK missing: "%APK%"
 goto fail
)
set "BRANCH="
for /f %%B in ('git branch --show-current') do set "BRANCH=%%B"
if not "%BRANCH%"=="main" goto fail
git log -1 --oneline
if defined DOCKER_HOST goto fail
docker context inspect --format "{{.Endpoints.docker.Host}}" | findstr /B /L /C:"npipe://" >nul
if errorlevel 1 goto fail
git status --short -- server
git diff --quiet HEAD -- server || goto fail
docker info --format "{{.OSType}}" || goto fail
echo [1/2] Building Ubuntu 24.04 test image. APK is outside the build context.
docker build -t netscan-local-lab:3 -f server/lab/Dockerfile server || goto fail
echo [2/2] Checking the APK offline in a temporary container...
docker run --rm --network none --mount "type=bind,source=%APK%,target=/input.apk,readonly" netscan-local-lab:3 || goto fail
echo PASS - No VPS changes.
pause
exit /b 0
:fail
echo STOP - Check Docker Desktop, APK path and messages above.
pause
exit /b 1
