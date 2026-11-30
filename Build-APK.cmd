@echo off
setlocal
cd /d "%~dp0"
if "%~1"=="" (
  echo Usage: Build-APK.cmd check ^| debug ^| release
  exit /b 2
)
py -3 tools\build_apk.py %1
exit /b %errorlevel%
