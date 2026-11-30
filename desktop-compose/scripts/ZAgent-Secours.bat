@echo off
REM ZAgent - lanceur de secours (v2.0.1)
REM Demarre la JVM embarquee directement en contournant le lanceur jpackage,
REM utile quand ZAgent.exe affiche "Failed to launch JVM" (runtime altre par
REM un antivirus ou installation endommagee).
REM Essaye l'installation per-user, puis l'installation systeme.

setlocal

REM 1) Installation par utilisateur (per-user)
set "BASE=%LOCALAPPDATA%\ZAgent"
if exist "%BASE%\runtime\bin\java.exe" goto :launch_base

REM 2) Installation par utilisateur (ancien emplacement)
set "BASE=%LOCALAPPDATA%\Programs\ZAgent"
if exist "%BASE%\runtime\bin\java.exe" goto :launch_base

REM 3) Installation systeme
set "BASE=C:\Program Files\ZAgent"
if exist "%BASE%\runtime\bin\java.exe" goto :launch_base

echo [ZAgent] Installation introuvable. Relance l'installateur ZAgent.exe,
echo          clic droit puis "Executer en tant qu'administrateur", puis reessaie.
pause
exit /b 1

:launch_base
echo [ZAgent] Demarrage via %BASE%\runtime ...

REM Module jpackage : app\ZAgent.jar (module "ZAgent"). On gere aussi un nom
REM de jar different au cas ou l'empaquetage change de nom de module.
set "MODULE="
if exist "%BASE%\app\ZAgent.jar" set "MODULE=ZAgent"
if not defined MODULE (
  for %%f in ("%BASE%\app\*.jar") do if not defined MODULE set "MODULE=%%~nf"
)
if not defined MODULE (
  echo [ZAgent] Module app introuvable dans %BASE%\app.
  pause
  exit /b 1
)

"%BASE%\runtime\bin\java.exe" -Xms256m -Xmx2g -m "%MODULE%/com.zagent.app.MainKt"
if errorlevel 1 (
  echo.
  echo [ZAgent] La JVM n'a pas demarre. Cause probable : antivirus ayant mis
  echo          java.exe en quarantaine, ou installation endommagee.
  echo          Solution : desinstalle ZAgent, relance l'installateur en
  echo          administrateur, ajoute une exclusion antivirus, puis reessaie.
  pause
)
endlocal
