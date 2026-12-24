# Diagnostico local. Nenhum iniciador da Clara ou comando de ativacao e chamado.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'ClaraTailnet.ps1')

function Get-LocalItem([string] $Path) {
    try { $item = Get-Item -LiteralPath $Path -Force }
    catch [System.Management.Automation.ItemNotFoundException] { return $null }
    if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Caminho redirecionado.' }
    return $item
}

function Test-Jdk21([string] $Path) {
    if ($Path -notmatch '^[A-Z]:\\') { return $false }
    $root = Get-LocalItem $Path
    if ($root -isnot [IO.DirectoryInfo]) { return $false }
    $bin = Get-LocalItem (Join-Path $root.FullName 'bin')
    if ($bin -isnot [IO.DirectoryInfo]) { return $false }
    foreach ($file in @('java.exe', 'javac.exe')) {
        if ((Get-LocalItem (Join-Path $bin.FullName $file)) -isnot [IO.FileInfo]) { return $false }
    }
    $release = Get-LocalItem (Join-Path $root.FullName 'release')
    return $release -is [IO.FileInfo] -and $release.Length -le 65536 -and
        (Get-Content -LiteralPath $release.FullName -Encoding Ascii -Raw) -cmatch '(?m)^JAVA_VERSION="21(?:"\r?$|\.)'
}

function Get-JdkReadiness([string] $JavaHome, [string] $ProgramFiles) {
    try {
        if (Test-Jdk21 $JavaHome) { return 'ok' }
        if ($ProgramFiles -notmatch '^[A-Z]:\\') { return 'unknown' }
        $java = Get-LocalItem (Join-Path $ProgramFiles 'Java')
        if ($null -eq $java) { return 'missing' }
        if ($java -isnot [IO.DirectoryInfo]) { return 'unknown' }
        foreach ($folder in (Get-ChildItem -LiteralPath $java.FullName -Directory -Filter 'jdk-21*')) {
            if (Test-Jdk21 $folder.FullName) { return 'ok' }
        }
        return 'missing'
    } catch { return 'unknown' }
}

function Get-DiaryReadiness([string] $Profile) {
    try {
        if ($Profile -notmatch '^[A-Z]:\\' -or (Get-LocalItem $Profile) -isnot [IO.DirectoryInfo]) { return 'unknown' }
        $diary = Get-LocalItem (Join-Path $Profile 'ClaraDiario-v1')
        if ($null -eq $diary) { return 'missing' }
        if ($diary -isnot [IO.DirectoryInfo]) { return 'incomplete' }
        # Read only the fixed initialization marker. Check other paths by metadata.
        $marker = Get-LocalItem (Join-Path $diary.FullName 'ready')
        $expected = [Text.Encoding]::ASCII.GetBytes('Clara-local-v1')
        if ($marker -isnot [IO.FileInfo] -or $marker.Length -ne $expected.Length) { return 'incomplete' }
        $stream = [IO.File]::OpenRead($marker.FullName)
        try {
            foreach ($byte in $expected) { if ($stream.ReadByte() -ne $byte) { return 'incomplete' } }
            if ($stream.ReadByte() -ne -1) { return 'incomplete' }
        } finally { $stream.Dispose() }
        if ((Get-LocalItem (Join-Path $diary.FullName 'session.lock')) -isnot [IO.FileInfo]) { return 'incomplete' }
        if ((Get-LocalItem (Join-Path $diary.FullName 'pgdata')) -isnot [IO.DirectoryInfo]) { return 'incomplete' }
        return 'ok'
    } catch { return 'unknown' }
}

function Get-OfficialTailscale([string] $ProgramFiles) {
    if ($ProgramFiles -notmatch '^[A-Z]:\\') { throw 'Pasta do Windows indisponivel.' }
    $folder = Get-LocalItem (Join-Path $ProgramFiles 'Tailscale')
    if ($null -eq $folder) { return @{ Status = 'missing' } }
    if ($folder -isnot [IO.DirectoryInfo]) { throw 'Pasta do cliente invalida.' }
    $exe = Get-LocalItem (Join-Path $folder.FullName 'tailscale.exe')
    if ($null -eq $exe) { return @{ Status = 'missing' } }
    if ($exe -isnot [IO.FileInfo]) { throw 'Cliente invalido.' }
    $signature = Get-AuthenticodeSignature -LiteralPath $exe.FullName
    if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Subject -notmatch '(^|,\s*)CN=Tailscale Inc\.?(,|$)') {
        return @{ Status = 'unverified' }
    }
    return @{ Status = 'ok'; Path = $exe.FullName }
}

function Read-Tailscale([string] $Path, [string] $Query) {
    # Only these four read-only CLI calls may be executed. Keep both streams private.
    $queries = @{
        State = 'status --json'
        Serve = 'serve status --json'
        Funnel = 'funnel status --json'
        Services = 'serve get-config --all'
    }
    if (-not $queries.ContainsKey($Query)) { throw 'Consulta invalida.' }
    $process = New-Object Diagnostics.Process
    $process.StartInfo.FileName = $Path
    $process.StartInfo.Arguments = $queries[$Query]
    $process.StartInfo.UseShellExecute = $false
    $process.StartInfo.CreateNoWindow = $true
    $process.StartInfo.RedirectStandardInput = $true
    $process.StartInfo.RedirectStandardOutput = $true
    $process.StartInfo.RedirectStandardError = $true
    $process.StartInfo.StandardOutputEncoding = [Text.Encoding]::UTF8
    $process.StartInfo.WorkingDirectory = Join-Path $env:SystemRoot 'System32'
    $process.StartInfo.EnvironmentVariables.Clear()
    foreach ($name in @('SystemRoot', 'WINDIR', 'TEMP', 'TMP', 'USERPROFILE', 'LOCALAPPDATA', 'APPDATA', 'PROGRAMDATA', 'ProgramFiles')) {
        $value = [Environment]::GetEnvironmentVariable($name)
        if ($value) { $process.StartInfo.EnvironmentVariables[$name] = $value }
    }
    $started = $false
    try {
        $started = $process.Start()
        if (-not $started) { throw 'Consulta indisponivel.' }
        $process.StandardInput.Close()
        $buffer = New-Object char[] (2MB + 1)
        $output = $process.StandardOutput.ReadBlockAsync($buffer, 0, $buffer.Length)
        $errors = $process.StandardError.BaseStream.CopyToAsync([IO.Stream]::Null)
        if (-not $output.Wait(5000) -or $output.Result -ge $buffer.Length -or -not $process.WaitForExit(1000) -or
            -not $errors.Wait(1000) -or $process.ExitCode -ne 0) { throw 'Consulta indisponivel.' }
        return [string]::new($buffer, 0, $output.Result)
    } finally {
        try { if ($started -and -not $process.HasExited) { $process.Kill() } } finally { $process.Dispose() }
    }
}

function Get-TailnetReadiness([string] $ProgramFiles) {
    $result = @{ Tailscale = 'unknown'; Serve = 'pending' }
    try {
        $client = Get-OfficialTailscale $ProgramFiles
        $result.Tailscale = $client.Status
        if ($client.Status -ne 'ok') { return $result }

        $result.Tailscale = 'stateUnknown'
        $json = Read-Tailscale $client.Path State
        if ($json -cnotmatch '^\s*\{') { return $result }
        $state = ConvertFrom-Json -InputObject $json
        if ($state.BackendState -isnot [string]) { return $result }
        if ($state.BackendState -cin @('Stopped', 'NeedsLogin', 'NeedsMachineAuth', 'Starting', 'NoState') -or
            ($state.BackendState -ceq 'Running' -and $state.Self -is [pscustomobject] -and
            $state.Self.Online -is [bool] -and -not $state.Self.Online)) {
            $result.Tailscale = 'disconnected'
            return $result
        }
        if ($state.BackendState -cne 'Running' -or $state.Self -isnot [pscustomobject] -or
            $state.Self.Online -isnot [bool]) { return $result }
        $result.Tailscale = 'connected'
        $result.Serve = 'unknown'
        try { $null = Get-PrivateHost $json } catch { $result.Serve = 'httpsPending'; return $result }

        foreach ($query in @('Serve', 'Funnel', 'Services')) {
            $config = Read-Tailscale $client.Path $query
            if (Test-EmptyConfig $config) { continue }
            if ($config -cnotmatch '^\s*\{') { return $result }
            $null = ConvertFrom-Json -InputObject $config
            if ($query -eq 'Services') {
                try { Assert-NoServices $config; continue } catch { }
            }
            $result.Serve = 'configuration'
            return $result
        }
        $result.Serve = 'ok'
    } catch { }
    return $result
}

function Show-MobileReadiness([string] $Jdk, [string] $Diary, [hashtable] $Tailnet) {
    $jdkText = @{
        ok = 'JDK 21: encontrado nos locais usados pela Clara.'
        missing = 'JDK 21: não encontrado. Instale o JDK 21 de fonte confiável ou aponte JAVA_HOME para o JDK 21 já instalado.'
        unknown = 'JDK 21: verificação inconclusiva. Confira a instalação do JDK 21 e a configuração de JAVA_HOME.'
    }
    $diaryText = @{
        ok = 'Diário: pasta e marcador de inicialização encontrados neste perfil do Windows.'
        missing = 'Diário: ainda não criado neste perfil. Use Criar-Diario.cmd se for a primeira vez. Comece com dados fictícios.'
        incomplete = 'Diário: pasta existente com estrutura incompleta. Preserve a pasta e consulte a ajuda do guia antes de abrir ou recriar.'
        unknown = 'Diário: verificação inconclusiva. Use o perfil do Windows em que criou o diário e preserve a pasta existente.'
    }
    $tailText = @{
        connected = 'Tailscale no PC: cliente oficial identificado e conectado segundo seu estado local.'
        disconnected = 'Tailscale no PC: cliente oficial identificado. Abra o Tailscale, conecte a conta e confirme que o PC está autorizado.'
        missing = 'Tailscale no PC: cliente ausente no local esperado pela Clara. Confira a instalação pelas instruções do guia.'
        unverified = 'Tailscale no PC: assinatura oficial não confirmada. Confira se o cliente veio do site oficial antes de executá-lo.'
        stateUnknown = 'Tailscale no PC: cliente oficial encontrado. Estado inconclusivo. Confira a conexão no aplicativo Tailscale e tente novamente.'
        unknown = 'Tailscale no PC: instalação não confirmada. Confira se o cliente oficial está instalado e acessível.'
    }
    $serveText = @{
        ok = 'Serve privado: o Tailscale informa MagicDNS e domínio elegível para HTTPS, sem configuração concorrente detectada.'
        pending = 'Serve privado: confira primeiro o estado do Tailscale no PC.'
        httpsPending = 'Serve privado: requisitos de MagicDNS e HTTPS não confirmados. Confira os dois no painel da sua rede Tailscale.'
        configuration = 'Serve privado: configuração Serve, Funnel ou Services existente ou incompatível. Revise no Tailscale antes de continuar.'
        unknown = 'Serve privado: verificação inconclusiva. Confira se o Tailscale oficial está atualizado e se há serviços configurados.'
    }

    Write-Host 'CLARA | VERIFICAR ACESSO PELO CELULAR'
    Write-Host $jdkText[$Jdk]
    Write-Host $diaryText[$Diary]
    Write-Host $tailText[$Tailnet.Tailscale]
    Write-Host $serveText[$Tailnet.Serve]
    Write-Host ''
    Write-Host 'Esta checagem não abre a Clara nem ativa o acesso. Ainda falta testar HTTPS, login, política da rede, celular e acesso às contas bancárias.'
    if ($Jdk -eq 'ok' -and $Diary -eq 'ok' -and $Tailnet.Serve -eq 'ok') {
        Write-Host 'Checagens locais passaram. Siga a seção Consulta pessoal pelo celular do guia. Teste o acesso com dados fictícios primeiro.'
        return 0
    }
    if ('unknown' -in @($Jdk, $Diary, $Tailnet.Tailscale, $Tailnet.Serve) -or $Tailnet.Tailscale -eq 'stateUnknown') { return 2 }
    return 1
}

if ($MyInvocation.InvocationName -ne '.') {
    $jdk = Get-JdkReadiness $env:JAVA_HOME $env:ProgramFiles
    $diary = Get-DiaryReadiness $env:LOCALAPPDATA
    $tailnet = Get-TailnetReadiness $env:ProgramFiles
    exit (Show-MobileReadiness $jdk $diary $tailnet)
}
