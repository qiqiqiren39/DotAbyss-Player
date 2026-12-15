@echo off
cd /d "%~dp0"
start "" "tools\runtime\pythonw.exe" -B tools\server.py --update
