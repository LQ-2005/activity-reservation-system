$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$backend = Join-Path $root "backend"
$frontend = Join-Path $root "frontend"
$envFile = Join-Path $root ".env"

if (Test-Path -LiteralPath $envFile) {
  foreach ($line in Get-Content -LiteralPath $envFile) {
    $entry = $line.Trim()
    if (-not $entry -or $entry.StartsWith("#")) {
      continue
    }
    $separator = $entry.IndexOf("=")
    if ($separator -lt 1) {
      continue
    }
    $name = $entry.Substring(0, $separator).Trim()
    $value = $entry.Substring($separator + 1).Trim()
    if (($value.StartsWith('"') -and $value.EndsWith('"')) -or
        ($value.StartsWith("'") -and $value.EndsWith("'"))) {
      $value = $value.Substring(1, $value.Length - 2)
    }
    [Environment]::SetEnvironmentVariable($name, $value, "Process")
  }
}

$docker = (Get-Command docker.exe -ErrorAction SilentlyContinue).Source
if (-not $docker) {
  $docker = Join-Path $env:LOCALAPPDATA "Programs\DockerDesktop\resources\bin\docker.exe"
}
if (-not (Test-Path -LiteralPath $docker)) {
  throw "Docker CLI was not found. Start Docker Desktop first."
}

Push-Location $root
try {
  & $docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d db
  for ($attempt = 0; $attempt -lt 30; $attempt++) {
    Start-Sleep -Seconds 1
    $health = & $docker inspect --format "{{.State.Health.Status}}" (& $docker compose ps -q db) 2>$null
    if ($health -eq "healthy") {
      break
    }
    if ($attempt -eq 29) {
      throw "PostgreSQL did not become healthy in time."
    }
  }
}
finally {
  Pop-Location
}

$backendArgs = @(
  "-NoExit",
  "-Command",
  "Set-Location '$backend'; mvn spring-boot:run"
)
Start-Process -FilePath "powershell" -ArgumentList $backendArgs -WindowStyle Hidden

if (-not (Test-Path (Join-Path $frontend "node_modules"))) {
  Push-Location $frontend
  try {
    npm install
  }
  finally {
    Pop-Location
  }
}

$frontendArgs = @(
  "-NoExit",
  "-Command",
  "Set-Location '$frontend'; npm run dev"
)
Start-Process -FilePath "powershell" -ArgumentList $frontendArgs -WindowStyle Hidden

Write-Host "Backend: http://localhost:8081"
Write-Host "Frontend: http://localhost:5173"
