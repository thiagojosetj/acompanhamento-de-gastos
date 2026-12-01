$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'readiness.ps1')

$tail = Get-Command tailscale -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $tail) { throw 'Tailscale não encontrado. Instale-o e conecte o computador e o celular à sua rede privada antes de continuar.' }
$tailscalePath = $tail.Source
$stateJson = (& $tailscalePath status --json 2>$null | Out-String).Trim()
if ($LASTEXITCODE -ne 0) { throw 'Não foi possível verificar o estado do Tailscale.' }
try { $state = ConvertFrom-Json -InputObject $stateJson -ErrorAction Stop }
catch { throw 'O estado do Tailscale não pôde ser interpretado.' }
$serveJson = (& $tailscalePath serve status --json 2>$null | Out-String).Trim()
if ($LASTEXITCODE -ne 0) { throw 'Não foi possível verificar o Serve.' }
$funnelJson = (& $tailscalePath funnel status --json 2>$null | Out-String).Trim()
if ($LASTEXITCODE -ne 0) { throw 'Não foi possível verificar o Funnel.' }
$listeners = @(Get-NetTCPConnection -State Listen -LocalPort 8080 -ErrorAction SilentlyContinue)
if ($listeners.Count -ne 1 -or $listeners[0].LocalAddress -ne '127.0.0.1') {
    throw 'É necessário um único serviço escutando somente em 127.0.0.1:8080.'
}
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$expectedJar = Join-Path $repo 'backend/target/gastos-0.2.0-SNAPSHOT.jar'
$ownerPid = [int] $listeners[0].OwningProcess
$process = Get-CimInstance Win32_Process -Filter "ProcessId = $ownerPid" -ErrorAction Stop
Assert-ExpectedJava -Name $process.Name -CommandLine $process.CommandLine -ExpectedJar $expectedJar

try {
    $csrf = Invoke-WebRequest -Uri 'http://127.0.0.1:8080/api/csrf' -NoProxy -SkipHttpErrorCheck -TimeoutSec 5
    $anonymous = Invoke-WebRequest -Uri 'http://127.0.0.1:8080/api/transactions?month=2026-01' -NoProxy -SkipHttpErrorCheck -TimeoutSec 5
} catch { throw 'Não foi possível verificar a autenticação local.' }
if ($csrf.StatusCode -ne 200) { throw 'O aplicativo não respondeu ao controle de sessão esperado.' }
Assert-RemoteReadiness -Online ($state.BackendState -eq 'Running' -and $state.Self.Online -eq $true) `
    -ServeJson $serveJson -FunnelJson $funnelJson -Listeners $listeners `
    -Cookie @($csrf.Headers['Set-Cookie']) -AnonymousStatus $anonymous.StatusCode
Write-Output 'Pré-verificação concluída. O endereço HTTPS privado será mostrado pelo Tailscale; pressione Ctrl+C para encerrar.'
& $tailscalePath serve --https=443 'http://127.0.0.1:8080'
if ($LASTEXITCODE -ne 0) { throw 'Não foi possível iniciar o Tailscale Serve.' }
