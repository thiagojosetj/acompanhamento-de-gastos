# Synthetic files and mocked signature/CLI. Never inspect the real profile or Tailscale installation.
. (Join-Path $PSScriptRoot 'ClaraMobileReadiness.ps1')
$count = 0
function Check([bool] $Condition, [string] $Case) {
    if (-not $Condition) { throw "Falha no caso sintetico: $Case" }
    $script:count++
}

if ([Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT) {
    $temporary = Join-Path ([IO.Path]::GetTempPath()) ('clara-mobile-test-' + [guid]::NewGuid())
    $programs = Join-Path $temporary 'Program Files'
    $profileFolder = Join-Path $temporary 'Local AppData'
    $diary = Join-Path $profileFolder 'ClaraDiario-v1'
    $jdk = Join-Path $programs 'Java/jdk-21.0.8'
    $tailscale = Join-Path $programs 'Tailscale'
    try {
        $null = New-Item -ItemType Directory -Path $temporary, $programs, $profileFolder
        Check ((Get-JdkReadiness '' $programs) -eq 'missing') 'jdk ausente'
        Check ((Get-JdkReadiness 'Z:relativo' '') -eq 'unknown') 'pasta incorreta'
        $null = New-Item -ItemType Directory -Force -Path (Join-Path $jdk 'bin')
        $null = New-Item -ItemType File -Path (Join-Path $jdk 'bin/java.exe'), (Join-Path $jdk 'bin/javac.exe')
        $release = Join-Path $jdk 'release'
        Set-Content -LiteralPath $release -Encoding Ascii -Value 'JAVA_VERSION="210"'
        Check ((Get-JdkReadiness $jdk $programs) -eq 'missing') 'versao do jdk invalida'
        Set-Content -LiteralPath $release -Encoding Ascii -Value 'JAVA_VERSION="21.0.8"'
        Check ((Get-JdkReadiness $jdk '') -eq 'ok') 'JAVA_HOME utilizavel'
        Check ((Get-JdkReadiness '' $programs) -eq 'ok') 'jdk no local padrao'
        Remove-Item -LiteralPath (Join-Path $jdk 'bin/javac.exe')
        Check ((Get-JdkReadiness $jdk $programs) -eq 'missing') 'somente ambiente de execucao Java'

        Check ((Get-DiaryReadiness '') -eq 'unknown') 'perfil ausente'
        Check ((Get-DiaryReadiness $profileFolder) -eq 'missing') 'diario ausente'
        $null = New-Item -ItemType Directory -Path $diary
        Check ((Get-DiaryReadiness $profileFolder) -eq 'incomplete') 'diario incompleto'
        $null = New-Item -ItemType Directory -Path (Join-Path $diary 'pgdata')
        $null = New-Item -ItemType File -Path (Join-Path $diary 'ready'), (Join-Path $diary 'session.lock')
        $readyMarker = Join-Path $diary 'ready'
        foreach ($wrongMarker in @('', 'Clara-local-x1', ('x' * 65536), "Clara-local-v1`n")) {
            [IO.File]::WriteAllText($readyMarker, $wrongMarker)
            Check ((Get-DiaryReadiness $profileFolder) -eq 'incomplete') 'marcador de inicializacao invalido'
        }
        [IO.File]::WriteAllText($readyMarker, 'Clara-local-v1')
        Check ((Get-DiaryReadiness $profileFolder) -eq 'ok') 'marcador exato e metadados do diario'

        $script:signature = @{ Status = 'NotSigned' }
        function Get-AuthenticodeSignature([string] $LiteralPath) { $script:signature }
        Check ((Get-OfficialTailscale $programs).Status -eq 'missing') 'cliente ausente'
        $null = New-Item -ItemType Directory -Path $tailscale
        $null = New-Item -ItemType File -Path (Join-Path $tailscale 'tailscale.exe')
        Check ((Get-OfficialTailscale $programs).Status -eq 'unverified') 'cliente sem assinatura'
        $script:signature = @{ Status = 'Valid'; SignerCertificate = @{ Subject = 'CN=Outra Empresa' } }
        Check ((Get-OfficialTailscale $programs).Status -eq 'unverified') 'cliente de outro fornecedor'
        $script:signature.SignerCertificate.Subject = 'CN=Tailscale Inc., O=Tailscale Inc.'
        Check ((Get-OfficialTailscale $programs).Status -eq 'ok') 'assinatura do fornecedor esperada'
    } finally {
        if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary -Recurse -Force }
    }
} else {
    Write-Output 'Caminhos e assinaturas locais sao testados apenas no Windows. Executando consultas simuladas.'
}

# Verify the orchestration against fixed replies. No external CLI can run in these cases.
$running = '{"BackendState":"Running","Self":{"Online":true,"DNSName":"machine.example.ts.net."},"CurrentTailnet":{"MagicDNSEnabled":true,"MagicDNSSuffix":"example.ts.net"},"CertDomains":["machine.example.ts.net"]}'
$script:client = 'ok'
$script:queries = @()
$script:replies = @{ State = $running; Serve = 'null'; Funnel = '{}'; Services = '{"version":"0.0.1","services":{}}' }
function Get-OfficialTailscale([string] $ProgramFiles) { @{ Status = $script:client; Path = 'synthetic' } }
function Read-Tailscale([string] $Path, [string] $Query) {
    $script:queries += $Query
    if ($script:replies[$Query] -eq 'FAIL') { throw 'Erro simulado com machine.example.ts.net e 100.64.0.1' }
    return $script:replies[$Query]
}

foreach ($client in @('missing', 'unverified')) {
    $script:client = $client
    $result = Get-TailnetReadiness 'synthetic'
    Check ($result.Tailscale -eq $client -and $result.Serve -eq 'pending' -and $script:queries.Count -eq 0) 'sem consulta antes de confirmar cliente'
}
$script:client = 'ok'
foreach ($state in @('{"BackendState":"Stopped"}', '{"BackendState":"NeedsLogin"}', $running.Replace('"Online":true', '"Online":false'))) {
    $script:replies.State = $state
    $script:queries = @()
    $result = Get-TailnetReadiness 'synthetic'
    Check ($result.Tailscale -eq 'disconnected' -and $result.Serve -eq 'pending' -and ($script:queries -join ',') -eq 'State') 'cliente desconectado'
}
foreach ($state in @('FAIL', 'resposta invalida', "[$running]", $running.Replace('"Online":true', '"Online":"true"'))) {
    $script:replies.State = $state
    $result = Get-TailnetReadiness 'synthetic'
    Check ($result.Tailscale -eq 'stateUnknown' -and $result.Serve -eq 'pending') 'estado indisponivel ou fora do formato'
}
foreach ($state in @($running.Replace('"MagicDNSEnabled":true', '"MagicDNSEnabled":false'), $running.Replace('["machine.example.ts.net"]','[]'))) {
    $script:replies.State = $state
    $result = Get-TailnetReadiness 'synthetic'
    Check ($result.Tailscale -eq 'connected' -and $result.Serve -eq 'httpsPending') 'requisito de HTTPS pendente'
}
$script:replies.State = $running
foreach ($query in @('Serve', 'Funnel', 'Services')) {
    $empty = $script:replies[$query]
    $script:replies[$query] = '{"example":{"id":"private-item","host":"machine.example.ts.net"}}'
    Check ((Get-TailnetReadiness 'synthetic').Serve -eq 'configuration') 'configuracao existente'
    foreach ($invalid in @('FAIL', '[{}]', '{invalid}')) {
        $script:replies[$query] = $invalid
        Check ((Get-TailnetReadiness 'synthetic').Serve -eq 'unknown') 'configuracao indisponivel ou invalida'
    }
    $script:replies[$query] = $empty
}
$script:queries = @()
$result = Get-TailnetReadiness 'synthetic'
Check ($result.Tailscale -eq 'connected' -and $result.Serve -eq 'ok') 'pre-condicoes satisfeitas'
Check (($script:queries -join ',') -eq 'State,Serve,Funnel,Services') 'todas as consultas esperadas'

# Capture the exact report, including the information stream produced by Write-Host.
$ready = @(Show-MobileReadiness ok ok $result 6>&1)
$pending = @(Show-MobileReadiness missing incomplete @{ Tailscale='disconnected'; Serve='pending' } 6>&1)
$script:replies.Services = 'FAIL'
$unknown = @(Show-MobileReadiness ok ok (Get-TailnetReadiness 'synthetic') 6>&1)
Check ($ready[-1] -eq 0 -and $pending[-1] -eq 1 -and $unknown[-1] -eq 2) 'codigos do diagnostico'
$combined = (@($ready) + @($pending) + @($unknown)) -join "`n"
Check ($combined -notmatch 'machine\.example|100\.64\.0\.1|private-item|Erro simulado') 'saida sem detalhes privados'
Write-Output "$count verificacoes sinteticas do diagnostico pelo celular passaram."
