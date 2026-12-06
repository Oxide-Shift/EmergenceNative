@echo off
rem Owner-run, Thor connected and authorized: pushes and runs the game-free runtime tests.
rem Uses only the already-running ADB server; never starts, stops or retries it.
setlocal
call "%~dp0..\py.cmd" "%~dp0..\owner_rt_tests.py" %*
exit /b %errorlevel%
