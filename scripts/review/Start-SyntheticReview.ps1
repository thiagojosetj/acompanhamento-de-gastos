#requires -Version 7.2
[CmdletBinding(PositionalBinding = $false)]
param([switch] $SmokeTest)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

# Check names only. Never print an inherited value or pass the parent environment to the demo.
$blocked = '^(DOCKER_|COMPOSE_|PODMAN_|CONTAINER_(HOST|CONNECTION)|SPRING_|SERVER_|APP_|REVIEW_|SYNTHETIC_|PLUGGY_|' +
    'DB_|TEST_DB_|DATABASE_|DATASOURCE_|JDBC_|R2DBC_|FLYWAY_|HIKARI_|POSTGRES_|PG(HOST|PORT|USER|PASSWORD|DATABASE|SERVICE|OPTIONS|PASSFILE|SSL)|' +
    'MANAGEMENT_|LOGGING_|CLASSPATH$|JAVACMD$|_?JAVA_(TOOL_OPTIONS|OPTIONS|OPTS|ARGS)|JDK_(JAVA|JAVAC)_OPTIONS|JVM_OPTS|' +
    'MAVEN_(OPTS|ARGS|CONFIG|EXT_CLASS_PATH|PROJECTBASEDIR|CMD_LINE_ARGS)|BASH_ENV$|ENV$)'
if ([Environment]::GetEnvironmentVariables().Keys -match $blocked) {
    throw 'Ambiente incompatível. Abra um terminal sem configurações de aplicação, banco, Docker ou opções de execução herdadas.'
}

function New-ReviewSecret {
    return [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(16)).ToLowerInvariant()
}

function Read-ReviewPassword {
    $secure = Read-Host 'Crie uma senha fictícia para demo (mínimo de 12 caracteres, máximo de 72 bytes UTF-8)' -AsSecureString
    try {
        $plain = ConvertFrom-SecureString -SecureString $secure -AsPlainText
        if ([string]::IsNullOrWhiteSpace($plain) -or $plain.Length -lt 12 -or
            [Text.Encoding]::UTF8.GetByteCount($plain) -gt 72 -or $plain.Contains([char]0) -or
            $plain.Contains('${') -or $plain.Contains('#{')) {
            throw 'Senha inválida. Use 12 caracteres ou mais e até 72 bytes UTF-8, sem expressões de interpolação.'
        }
        return $plain
    } finally {
        $secure.Dispose()
    }
}

function Stop-ReviewProcess([Diagnostics.Process] $Process) {
    if ($null -eq $Process) { return }
    try {
        if (-not $Process.HasExited) {
            $Process.Kill($true)
            [void] $Process.WaitForExit(5000)
        }
    } finally {
        $Process.Dispose()
    }
}

$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$docker = (Get-Command docker -CommandType Application | Select-Object -First 1).Path
$maven = (Get-Command mvn -CommandType Application | Select-Object -First 1).Path
$java = (Get-Command java -CommandType Application | Select-Object -First 1).Path

# This reads local context metadata. All daemon commands below pin the inspected socket.
$endpoint = & $docker context inspect --format '{{.Endpoints.docker.Host}}' 2>$null
if ($LASTEXITCODE -ne 0 -or $endpoint -isnot [string] -or
    $endpoint -cnotin @('npipe:////./pipe/dockerDesktopLinuxEngine', 'unix:///var/run/docker.sock')) {
    throw 'Selecione um contexto Docker local do Linux antes de iniciar a revisão.'
}

# A restored checkout can have older timestamps than a previous API-only build.
# Each run compiles in a fresh directory without cleaning the regular JAR or test reports.
$buildId = [guid]::NewGuid().ToString('N')
$output = [IO.Path]::GetFullPath((Join-Path $root 'backend'))
$parent = Get-Item -LiteralPath $output -Force
if (-not $parent.PSIsContainer -or $parent.LinkType -or $parent.FullName -cne $output) {
    throw 'A compilação do ensaio exige a pasta backend da cópia local, sem link ou junção.'
}
$target = Join-Path $output ".review-build-$buildId"
[void] (New-Item -ItemType Directory -Path $target)
try {
    Push-Location -LiteralPath $root
    try {
        & $maven -B -f backend/pom.xml test-compile org.apache.maven.plugins:maven-dependency-plugin:3.10.0:build-classpath `
            "-Dreview.build.id=$buildId" "-Dmdep.outputFile=.review-build-$buildId/review-classpath.txt" '-DincludeScope=runtime' -o
        if ($LASTEXITCODE -ne 0) { throw 'A compilação local falhou. Verifique as dependências no cache do Maven.' }
    } finally {
        Pop-Location
    }

    foreach ($required in 'classes/br/com/acompanhamento/GastosApplication.class',
            'test-classes/br/com/gastosdemo/ReviewDemo.class', 'test-classes/review-demo/index.html',
            'test-classes/review-demo/styles.css', 'test-classes/review-demo/review.js') {
        if (-not (Test-Path -LiteralPath (Join-Path $target $required) -PathType Leaf)) {
            throw 'A compilação isolada não produziu o ensaio completo.'
        }
    }
    $runtime = [IO.File]::ReadAllText((Join-Path $target 'review-classpath.txt')).Trim()
    if (-not $runtime) { throw 'O Maven não gerou o classpath de execução.' }
    $classPath = (Join-Path $target 'test-classes'), (Join-Path $target 'classes'), $runtime -join [IO.Path]::PathSeparator
    $demo = [Diagnostics.ProcessStartInfo]::new()
    $demo.FileName = $java
    $demo.WorkingDirectory = $root
    $demo.UseShellExecute = $false
    foreach ($argument in '-cp', $classPath, 'br.com.gastosdemo.ReviewDemo') {
        $demo.ArgumentList.Add($argument)
    }
    $demo.Environment.Clear()
    foreach ($name in 'SystemRoot', 'Path', 'TEMP', 'TMP') {
        $value = [Environment]::GetEnvironmentVariable($name)
        if ($name -eq 'Path' -and -not $value) { $value = $env:PATH }
        if ($value) { $demo.Environment[$name] = $value }
    }

    $container = $null
    $attached = $null
    $application = $null
    try {
        $demo.Environment['REVIEW_PASSWORD'] = if ($SmokeTest) { New-ReviewSecret } else { Read-ReviewPassword }
        $demo.Environment['REVIEW_SMOKE'] = $SmokeTest.IsPresent.ToString().ToLowerInvariant()
        $demo.Environment['REVIEW_GATE'] = New-ReviewSecret
        $demo.Environment['REVIEW_DB_SECRET'] = New-ReviewSecret

        # Create before starting so cleanup always has the exact container ID. The entrypoint
        # reads one line from stdin, keeping the password out of Docker arguments and metadata.
        $bootstrap = 'IFS= read -r POSTGRES_PASSWORD; export POSTGRES_PASSWORD; exec /usr/local/bin/docker-entrypoint.sh postgres'
        $id = & $docker --host $endpoint create --pull=never --rm --interactive --log-driver none `
            --tmpfs '/var/lib/postgresql/data:rw,nosuid,nodev' --publish '127.0.0.1::5432' `
            --env POSTGRES_DB=gastos_test --env POSTGRES_USER=synthetic --entrypoint /bin/sh postgres:17-alpine -ec $bootstrap
        if ($LASTEXITCODE -ne 0 -or $id -isnot [string] -or $id -cnotmatch '\A[0-9a-f]{64}\z') {
            throw 'Falha ao criar a base descartável. Verifique o Docker local e a imagem postgres:17-alpine.'
        }
        $container = $id
        $start = [Diagnostics.ProcessStartInfo]::new()
        $start.FileName = $docker
        $start.UseShellExecute = $false
        $start.CreateNoWindow = $true
        $start.RedirectStandardInput = $true
        $start.RedirectStandardOutput = $true
        $start.RedirectStandardError = $true
        $start.StandardInputEncoding = [Text.UTF8Encoding]::new($false)
        foreach ($argument in '--host', $endpoint, 'start', '--attach', '--interactive', $container) {
            $start.ArgumentList.Add($argument)
        }
        $attached = [Diagnostics.Process]::Start($start)
        [void] $attached.StandardOutput.BaseStream.CopyToAsync([IO.Stream]::Null)
        [void] $attached.StandardError.BaseStream.CopyToAsync([IO.Stream]::Null)
        $attached.StandardInput.Write($demo.Environment['REVIEW_DB_SECRET'] + [char]10)
        $attached.StandardInput.Close()

        # PostgreSQL's temporary initialization server only listens on a Unix socket.
        $waiting = [Diagnostics.Stopwatch]::StartNew()
        do {
            & $docker --host $endpoint exec $container pg_isready -q -t 1 -h 127.0.0.1 -U synthetic -d gastos_test 2>$null
            if ($LASTEXITCODE -eq 0) { break }
            if ($attached.HasExited -or $waiting.Elapsed.TotalSeconds -ge 90) {
                throw 'A base descartável não ficou pronta.'
            }
            Start-Sleep -Milliseconds 400
        } while ($true)

        $address = & $docker --host $endpoint port $container 5432/tcp
        if ($LASTEXITCODE -ne 0 -or $address -isnot [string] -or
            $address -cnotmatch '\A127\.0\.0\.1:([1-9][0-9]{0,4})\z' -or [int] $Matches[1] -gt 65535) {
            throw 'A porta do PostgreSQL não foi confirmada em 127.0.0.1.'
        }
        $demo.Environment['REVIEW_PORT'] = $Matches[1]
        ('CREATE SCHEMA review_gate_' + $demo.Environment['REVIEW_GATE'] + ';') |
            & $docker --host $endpoint exec -i $container psql -X -w -q -U synthetic -d gastos_test -v ON_ERROR_STOP=1 -f - *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Falha ao preparar a prova da base descartável.' }

        # Inherit the console so ReviewDemo can print its URL and wait for ENTER.
        $application = [Diagnostics.Process]::Start($demo)
        $demo.Environment.Clear()
        $waiting.Restart()
        while (-not $application.WaitForExit(500)) {
            if ($SmokeTest -and $waiting.Elapsed.TotalSeconds -ge 180) { throw 'O ensaio local excedeu três minutos.' }
        }
        if ($application.ExitCode -ne 0) { throw 'A revisão local falhou.' }
    } finally {
        $demo.Environment.Clear()
        try {
            Stop-ReviewProcess $application
        } finally {
            try {
                if ($container) {
                    & $docker --host $endpoint rm --force --volumes $container *> $null
                    if ($LASTEXITCODE -ne 0) {
                        $remaining = & $docker --host $endpoint ps -aq --no-trunc --filter "id=$container" 2>$null
                        if ($LASTEXITCODE -ne 0 -or $remaining) { throw "Confira a remoção do contêiner de revisão $container." }
                    }
                }
            } finally {
                Stop-ReviewProcess $attached
            }
        }
    }
} finally {
    if (Test-Path -LiteralPath $target) {
        $build = Get-Item -LiteralPath $target -Force
        if (-not $build.PSIsContainer -or $build.LinkType -or $build.Parent.LinkType -or
            $build.Parent.FullName -cne $output -or $build.Name -cne ".review-build-$buildId") {
            throw 'Confira a pasta de compilação do ensaio. Não foi possível confirmar o destino da limpeza.'
        }
        Remove-Item -LiteralPath $build.FullName -Recurse -Force
    }
}
