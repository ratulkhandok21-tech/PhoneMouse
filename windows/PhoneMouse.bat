@echo off
title Phone Mouse
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0PhoneMouse.ps1" %*
pause
