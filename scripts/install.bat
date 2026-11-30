# Installation de ZAgent sous Windows (cmd)
# Usage : scripts\install.bat

@echo off
setlocal

echo == Verification de Python
python --version >nul 2>nul
if errorlevel 1 (
    echo Python introuvable. Installez Python 3.10+ avec l'option Add to PATH.
    exit /b 1
)

echo == Environnement virtuel
if not exist .venv (
    python -m venv .venv
    echo    .venv cree
) else (
    echo    .venv deja present
)

echo == Installation du paquet
.venv\Scripts\python.exe -m pip install --upgrade pip --quiet
.venv\Scripts\python.exe -m pip install -e . --quiet
if errorlevel 1 (
    echo L'installation du paquet a echoue.
    exit /b 1
)

echo == Verification
.venv\Scripts\zagent.exe version

echo.
echo Prochaines etapes :
echo   setx ZAI_API_KEY "votre-cle-z.ai"
echo   cd C:\chemin\vers\projet
echo   C:\chemin\vers\Agent\.venv\Scripts\zagent.exe
endlocal
