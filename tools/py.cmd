@echo off
rem Runs a project script with the project's own Python (toolchain\python), wherever the repo lives.
rem Usage: tools\py.cmd tools\clean.py --report
setlocal
set "EN_PY=%~dp0..\toolchain\python\python.exe"
if defined EN_PYTHON set "EN_PY=%EN_PYTHON%"
if not exist "%EN_PY%" (
 echo Python not found at "%EN_PY%". See docs\STORAGE.md, or set EN_PYTHON to a Python 3.11+ executable.
 exit /b 1
)
set PYTHONDONTWRITEBYTECODE=1
"%EN_PY%" %*
exit /b %errorlevel%
