@echo off
setlocal
call "%~dp0py.cmd" "%~dp0build_apks.py" all
exit /b %errorlevel%
