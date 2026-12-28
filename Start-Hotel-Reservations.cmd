@echo off
setlocal
set "HOTEL_POWERSHELL=%ProgramFiles%\WindowsApps\OpenAI.CodexPrimaryRuntime.v26-1221-1159-0_26.1221.1159.0_x64__3k8sg7r9htsxt\dependencies\native\powershell\pwsh.exe"
if not exist "%HOTEL_POWERSHELL%" set "HOTEL_POWERSHELL=%ProgramFiles%\PowerShell\7\pwsh.exe"
if not exist "%HOTEL_POWERSHELL%" (
    echo PowerShell 7 could not be found. Run the setup commands in PowerShell individually.
    pause
    exit /b 1
)
"%HOTEL_POWERSHELL%" -NoProfile -File "%~dp0Start-Hotel-Reservations.ps1"
if errorlevel 1 pause
