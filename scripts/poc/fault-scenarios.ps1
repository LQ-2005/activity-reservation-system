# Executable proof for the three failure scenarios (backend must be running).
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/poc/fault-scenarios.ps1
#   ... -BaseUrl http://localhost:8080
#
# Scenarios: expired external data, external timeout, external conflict,
# plus recovery/idempotency and the agent write boundary.
# Exit code 0 means every expectation held.

param(
    [string]$BaseUrl = 'http://localhost:8080'
)

$ErrorActionPreference = 'Stop'
$script:failures = 0

function Invoke-Api {
    param(
        [string]$Method,
        [string]$Path,
        $Body,
        [hashtable]$Headers
    )
    $params = @{
        Uri             = "$BaseUrl$Path"
        Method          = $Method
        UseBasicParsing = $true
    }
    if ($null -ne $Body) {
        $params.ContentType = 'application/json'
        $params.Body = ($Body | ConvertTo-Json -Depth 6 -Compress)
    }
    if ($Headers) {
        $params.Headers = $Headers
    }

    $status = 0
    $content = $null
    try {
        $response = Invoke-WebRequest @params
        $status = [int]$response.StatusCode
        $content = $response.Content
    } catch {
        $webResponse = $_.Exception.Response
        if ($null -eq $webResponse) { throw }
        $status = [int]$webResponse.StatusCode
        $reader = New-Object System.IO.StreamReader($webResponse.GetResponseStream())
        $content = $reader.ReadToEnd()
        $reader.Close()
    }

    $parsed = $null
    if ($content) {
        try { $parsed = $content | ConvertFrom-Json } catch { $parsed = $content }
    }
    return [pscustomobject]@{
        Status = $status
        Body   = $parsed
    }
}

function Assert-Equal {
    param([string]$Name, $Expected, $Actual)
    if ("$Expected" -eq "$Actual") {
        Write-Host "  PASS  $Name ($Actual)" -ForegroundColor Green
    } else {
        Write-Host "  FAIL  $Name : expected $Expected, got $Actual" -ForegroundColor Red
        $script:failures++
    }
}

function New-ApprovedActivity {
    param([string]$Title, [string]$VenueId, [int]$Participants, [datetime]$Start)

    $payload = @{
        title             = $Title
        activityType      = 'LECTURE'
        organizerRef      = 'club-demo'
        participantCount  = $Participants
        openScope         = 'CAMPUS'
        riskLevel         = 'MEDIUM'
        venueId           = $VenueId
        requiresEquipment = $true
        startAt           = $Start.ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
        endAt             = $Start.AddHours(2).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
    }

    $created = Invoke-Api -Method POST -Path '/api/activities' -Body $payload
    if ($created.Status -ne 200) {
        throw "create activity failed: $($created.Status) $($created.Body | ConvertTo-Json -Compress)"
    }
    $activityId = $created.Body.id
    Invoke-Api -Method POST -Path "/api/activities/$activityId/submit" | Out-Null

    foreach ($role in @('VENUE_MANAGER', 'EQUIPMENT_MANAGER', 'SECURITY_MANAGER')) {
        $pending = Invoke-Api -Method GET -Path "/api/approvals?assigneeRole=$role&status=PENDING"
        foreach ($task in @($pending.Body)) {
            if ($task.applicationId -ne $activityId -or $task.status -ne 'PENDING') { continue }
            Invoke-Api -Method POST -Path "/api/approvals/$($task.id)/decision" `
                -Body @{ decision = 'APPROVED'; comment = 'ok' } | Out-Null
        }
    }

    $activity = Invoke-Api -Method GET -Path "/api/activities/$activityId"
    if ($activity.Body.status -ne 'APPROVAL_PASSED') {
        throw "approvals incomplete, status is $($activity.Body.status)"
    }
    return $activityId
}

Write-Host ""
Write-Host "== 0. health check ==" -ForegroundColor Cyan
$health = Invoke-Api -Method GET -Path '/api/integration/sources'
Assert-Equal 'backend reachable' 200 $health.Status

Write-Host ""
Write-Host "== setup: one approved activity waiting for confirmation ==" -ForegroundColor Cyan
$start = (Get-Date).AddDays(60)
$activityId = New-ApprovedActivity -Title 'PoC fault scenario demo' -VenueId 'V-A201' -Participants 40 -Start $start
Write-Host "  activity $activityId is APPROVAL_PASSED"

Write-Host ""
Write-Host "== scenario 1: expired external data -> 409 EXTERNAL_DATA_EXPIRED ==" -ForegroundColor Cyan
Invoke-Api -Method PUT -Path '/api/integration/faults' -Body @{ source = 'VENUE'; mode = 'STALE' } | Out-Null
$synced = Invoke-Api -Method POST -Path '/api/integration/sync' -Body @{ source = 'VENUE' }
$venueSource = @($synced.Body) | Where-Object { $_.source -eq 'VENUE' }
Assert-Equal 'source marked stale' 'True' $venueSource.stale

$expired = Invoke-Api -Method POST -Path "/api/activities/$activityId/confirm" -Body @{ requestId = [guid]::NewGuid().ToString() }
Assert-Equal 'confirmation rejected' 409 $expired.Status
Assert-Equal 'error code' 'EXTERNAL_DATA_EXPIRED' $expired.Body.code
$status = Invoke-Api -Method GET -Path "/api/activities/$activityId"
Assert-Equal 'activity status unchanged' 'APPROVAL_PASSED' $status.Body.status

Write-Host ""
Write-Host "== scenario 2: external timeout -> 503 EXTERNAL_SOURCE_TIMEOUT ==" -ForegroundColor Cyan
Invoke-Api -Method PUT -Path '/api/integration/faults' -Body @{ source = 'VENUE'; mode = 'TIMEOUT' } | Out-Null
$timeout = Invoke-Api -Method POST -Path "/api/activities/$activityId/confirm" -Body @{ requestId = [guid]::NewGuid().ToString() }
Assert-Equal 'confirmation returns 503' 503 $timeout.Status
Assert-Equal 'error code' 'EXTERNAL_SOURCE_TIMEOUT' $timeout.Body.code

Write-Host ""
Write-Host "== scenario 3: external conflict -> 409 EXTERNAL_RESERVATION_CONFLICT ==" -ForegroundColor Cyan
Invoke-Api -Method PUT -Path '/api/integration/faults' -Body @{ source = 'VENUE'; mode = 'CONFLICT' } | Out-Null
$conflict = Invoke-Api -Method POST -Path "/api/activities/$activityId/confirm" -Body @{ requestId = [guid]::NewGuid().ToString() }
Assert-Equal 'confirmation rejected' 409 $conflict.Status
Assert-Equal 'error code' 'EXTERNAL_RESERVATION_CONFLICT' $conflict.Body.code

Write-Host ""
Write-Host "== scenario 4: after recovery -> success and idempotent ==" -ForegroundColor Cyan
Invoke-Api -Method PUT -Path '/api/integration/faults' -Body @{ source = 'VENUE'; mode = 'NORMAL' } | Out-Null
$requestId = [guid]::NewGuid().ToString()
$ok = Invoke-Api -Method POST -Path "/api/activities/$activityId/confirm" -Body @{ requestId = $requestId }
Assert-Equal 'confirmation succeeds' 200 $ok.Status
$again = Invoke-Api -Method POST -Path "/api/activities/$activityId/confirm" -Body @{ requestId = $requestId }
Assert-Equal 'repeat confirmation succeeds' 200 $again.Status
Assert-Equal 'same commitment returned' $ok.Body.id $again.Body.id
$confirmed = Invoke-Api -Method GET -Path "/api/activities/$activityId"
Assert-Equal 'activity is CONFIRMED' 'CONFIRMED' $confirmed.Body.status

Write-Host ""
Write-Host "== scenario 5: agent write boundary -> 403 AGENT_WRITE_FORBIDDEN ==" -ForegroundColor Cyan
$forbidden = Invoke-Api -Method POST -Path "/api/activities/$activityId/submit" -Headers @{ 'X-Actor-Role' = 'AGENT' }
Assert-Equal 'agent cannot submit' 403 $forbidden.Status
Assert-Equal 'error code' 'AGENT_WRITE_FORBIDDEN' $forbidden.Body.code
$plan = Invoke-Api -Method POST -Path '/api/agent/plan' -Headers @{ 'X-Actor-Role' = 'AGENT' } -Body @{ description = 'lecture with projector' }
Assert-Equal 'agent planning still allowed' 200 $plan.Status

Write-Host ""
if ($script:failures -eq 0) {
    Write-Host "all scenarios matched the expectation." -ForegroundColor Green
    exit 0
}
Write-Host "$($script:failures) expectation(s) failed." -ForegroundColor Red
exit 1
