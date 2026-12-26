$ErrorActionPreference = 'Stop'
& python -B (Join-Path $PSScriptRoot 'ci/jira_delivery.py') --event
if ($LASTEXITCODE -ne 0) { throw 'Check the Gastos task in the PR title.' }
& python -B (Join-Path $PSScriptRoot 'ci/test_jira_delivery.py')
if ($LASTEXITCODE -ne 0) { throw 'Jira delivery tests failed.' }
$repo = Split-Path -Parent $PSScriptRoot
$reportScript = Join-Path $repo 'scripts/quality/check_reports.py'
function Get-ReportBoundary([string]$stage) {
    $stamp = & python -B $reportScript --mark $stage
    if ($LASTEXITCODE -ne 0 -or $stamp -isnot [string] -or $stamp -cnotmatch '^[1-9][0-9]*$') {
        throw 'Could not establish the report window.'
    }
    return $stamp
}

$name = 'codex-gastos-test-' + [guid]::NewGuid().ToString('N')
try {
    $env:POSTGRES_USER = 'synthetic'
    $env:POSTGRES_PASSWORD = 'synthetic-only-password'
    $env:POSTGRES_DB = 'gastos_test'
    docker run -d --name $name -e POSTGRES_USER -e POSTGRES_PASSWORD -e POSTGRES_DB -p 127.0.0.1::5432 postgres:17-alpine | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not start isolated PostgreSQL test container.' }
    $portInfo = docker port $name 5432/tcp
    if ($LASTEXITCODE -ne 0 -or $portInfo -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'Could not determine test database port.' }
    $env:TEST_DB_URL = 'jdbc:postgresql://127.0.0.1:' + $Matches[1] + '/gastos_test'
    $env:TEST_DB_USERNAME = $env:POSTGRES_USER
    $env:TEST_DB_PASSWORD = $env:POSTGRES_PASSWORD
    $ready = $false
    for ($i = 0; $i -lt 30; $i++) {
        docker exec $name pg_isready -q -U synthetic -d gastos_test
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw 'Test database did not become ready.' }
    $javaStart = Get-ReportBoundary 'java'
    & mvn -B -f (Join-Path $repo 'backend/pom.xml') clean verify
    if ($LASTEXITCODE -ne 0) { throw 'Maven verification failed.' }
    $javaEnd = Get-ReportBoundary 'end'
    $jars = @(Get-ChildItem -LiteralPath (Join-Path $repo 'backend/target') -File -Filter 'gastos-*.jar')
    if ($jars.Count -ne 1) { throw 'Expected one application JAR.' }
    $archive = [IO.Compression.ZipFile]::OpenRead($jars[0].FullName)
    try {
        $entries = $archive.Entries.FullName
        if ('BOOT-INF/classes/br/com/acompanhamento/GastosApplication.class' -notin $entries -or
                ($entries -match '(^|/)(br/com/gastosdemo|review-demo)(/|$)')) {
            throw 'Invalid application JAR or synthetic review demo in production.'
        }
        Write-Output 'Application JAR verified without the review demo.'
    } finally {
        $archive.Dispose()
    }
    & (Join-Path $repo 'scripts/quality/check-web.ps1')
    & pwsh -NoProfile -File (Join-Path $repo 'scripts/remote/readiness.Tests.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Remote readiness tests failed.' }
    & pwsh -NoProfile -File (Join-Path $repo 'scripts/local/ClaraTailnet.Tests.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Private access tests failed.' }
    & pwsh -NoProfile -File (Join-Path $repo 'scripts/local/ClaraMobileReadiness.Tests.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Phone readiness tests failed.' }
    & python -B (Join-Path $repo 'scripts/local/test_package_windows.py')
    if ($LASTEXITCODE -ne 0) { throw 'Windows distribution tests failed.' }
    & python (Join-Path $repo 'scripts/backup/test_backup.py')
    if ($LASTEXITCODE -ne 0) { throw 'Backup tests failed.' }
    & python -B (Join-Path $repo 'scripts/quality/test_check_reports.py')
    if ($LASTEXITCODE -ne 0) { throw 'Report checks failed.' }
    & python -B (Join-Path $repo 'scripts/preview/test-sandbox.py')
    if ($LASTEXITCODE -ne 0) { throw 'Sandbox launcher tests failed.' }
    & python -B (Join-Path $repo 'scripts/android/test-assistant.py')
    if ($LASTEXITCODE -ne 0) { throw 'USB assistant tests failed.' }
    $pitStart = Get-ReportBoundary 'pit'
    & mvn -B -f (Join-Path $repo 'backend/pom.xml') org.pitest:pitest-maven:mutationCoverage
    if ($LASTEXITCODE -ne 0) { throw 'Mutation analysis failed.' }
    $pitEnd = Get-ReportBoundary 'end'
    $target = Join-Path $repo 'backend/target'
    $summary = & python -B $reportScript $target $javaStart $javaEnd $pitStart $pitEnd
    $pattern = '^Verified reports Java=[1-9][0-9]* KILLED=[0-9]+ SURVIVED=[0-9]+ NO_COVERAGE=[0-9]+ TIMED_OUT=[0-9]+$'
    # At least one PIT count must be positive, even when no mutation was killed.
    if ($LASTEXITCODE -ne 0 -or $summary -isnot [string] -or $summary -cnotmatch $pattern -or
        $summary -cnotmatch ' [A-Z_]+=[1-9]') {
        throw 'Java or PIT report verification failed.'
    }
    Write-Output $summary
} finally {
    docker rm -f -v $name 2>$null | Out-Null
}
