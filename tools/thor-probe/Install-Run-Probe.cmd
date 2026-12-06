@echo off
setlocal
call "%~dp0..\py.cmd" "%~dp0..\owner_probe.py" %*
exit /b %errorlevel%
