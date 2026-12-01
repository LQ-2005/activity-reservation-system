$ErrorActionPreference = "Stop"

$frontend = Join-Path $PSScriptRoot "..\frontend"
Push-Location $frontend
try {
    if (-not (Test-Path node_modules)) {
        npm install
        if ($LASTEXITCODE -ne 0) {
            throw "Frontend dependency installation failed."
        }
    }
    npm run dev
}
finally {
    Pop-Location
}

