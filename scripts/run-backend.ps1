$ErrorActionPreference = "Stop"

$backend = Join-Path $PSScriptRoot "..\backend"
Push-Location $backend
try {
    mvn -q -DskipTests package
    if ($LASTEXITCODE -ne 0) {
        throw "Backend packaging failed."
    }
    java -jar target\activity-reservation-0.1.0-SNAPSHOT.jar
}
finally {
    Pop-Location
}

