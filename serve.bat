@echo off
cd /d "%~dp0"
echo LAN DROP site: http://localhost:8080
start "" "http://localhost:8080"
python -m http.server 8080 --bind 0.0.0.0