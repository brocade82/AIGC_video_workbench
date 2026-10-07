@echo off
setlocal
chcp 65001 >nul
call "%~dp0..\一键关闭.bat" %*
exit /b %ERRORLEVEL%
