@echo off
setlocal
chcp 65001 >nul
call "%~dp0..\一键启动.bat" %*
exit /b %ERRORLEVEL%
