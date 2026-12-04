@echo off
setlocal
cd /d "%~dp0"

where java >nul 2>nul || (echo Java 25 is required on PATH.& exit /b 1)
where mvn >nul 2>nul || (echo Apache Maven 3.9 or newer is required on PATH.& exit /b 1)

echo Preparing the official Minecraft 26.3 server classes for Maven...
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0prepare-minecraft.ps1"
if errorlevel 1 exit /b %errorlevel%

echo Packaging PolySkript JS with Maven...
mvn -B -U package %*
exit /b %errorlevel%
