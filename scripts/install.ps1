# Installation de ZAgent sous Windows (PowerShell)
# Usage : powershell -ExecutionPolicy Bypass -File scripts\install.ps1

param(
    [string]$Python = "python"
)

$ErrorActionPreference = "Stop"

function Step($msg) { Write-Host "== $msg" -ForegroundColor Cyan }
function Ok($msg)   { Write-Host "   $msg" -ForegroundColor Green }

Step "Verification de Python"
& $Python --version | Out-Null
if ($LASTEXITCODE -ne 0) {
    Write-Host "Python introuvable. Installez Python 3.10+ avec l'option Add to PATH." -ForegroundColor Red
    exit 1
}
Ok "Python present : $(& $Python --version)"

Step "Environnement virtuel"
if (-Not (Test-Path ".venv")) {
    & $Python -m venv .venv
    Ok ".venv cree"
} else {
    Ok ".venv deja present"
}

Step "Activation et installation du paquet"
& .venv\Scripts\python.exe -m pip install --upgrade pip --quiet
& .venv\Scripts\python.exe -m pip install -e . --quiet
if ($LASTEXITCODE -ne 0) {
    Write-Host "L'installation du paquet a echoue." -ForegroundColor Red
    exit 1
}
Ok "zagent installe dans .venv"

Step "Verification"
& .venv\Scripts\zagent.exe version
Ok "Installation terminee"

Write-Host ""
Write-Host "Prochaines etapes :" -ForegroundColor Yellow
Write-Host "  setx ZAI_API_KEY `"votre-cle-z.ai`""
Write-Host "  cd C:\chemin\vers\projet"
Write-Host "  ..\Agent\.venv\Scripts\zagent.exe"
Write-Host ""
Write-Host "Ou ajoutez .venv\Scripts au PATH pour appeler zagent partout."
