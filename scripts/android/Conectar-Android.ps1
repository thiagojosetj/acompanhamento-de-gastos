param(
    [string]$AdbPath,
    [switch]$LibraryOnly
)

$ErrorActionPreference = 'Stop'
$script:DevicePort = 18181

function Find-ClaraAdb {
    param([string]$Requested)
    $paths = @()
    if ($Requested) { $paths = @($Requested) }
    else {
        if ($env:LOCALAPPDATA) { $paths += (Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe') }
        if ($env:ANDROID_HOME) { $paths += (Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe') }
        if ($env:ANDROID_SDK_ROOT) { $paths += (Join-Path $env:ANDROID_SDK_ROOT 'platform-tools\adb.exe') }
    }
    foreach ($path in $paths) {
        if ([IO.Path]::IsPathRooted($path) -and (Test-Path -LiteralPath $path -PathType Leaf)) {
            $item = Get-Item -LiteralPath $path
            if ($item.Name -ieq 'adb.exe') { return $item.FullName }
        }
    }
    throw 'ADB nao encontrado. Instale o Platform-Tools oficial e informe -AdbPath com o caminho absoluto.'
}

function Invoke-ClaraAdb {
    param([string]$Executable, [string[]]$Arguments)
    # Arguments are fixed tokens or a validated USB serial. No shell is used.
    foreach ($arg in $Arguments) {
        if ($arg -notmatch '^[A-Za-z0-9._:-]+$') { throw 'Argumento ADB invalido.' }
    }
    $info = New-Object System.Diagnostics.ProcessStartInfo
    $info.FileName = $Executable
    $info.Arguments = $Arguments -join ' '
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    foreach ($key in @($info.EnvironmentVariables.Keys)) {
        if ($key -match '^(ADB_|ANDROID_ADB_)') { $info.EnvironmentVariables.Remove($key) }
    }
    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $info
    try {
        if (-not $process.Start()) { throw 'Falha ao iniciar ADB.' }
        $out = $process.StandardOutput.ReadToEndAsync()
        $err = $process.StandardError.ReadToEndAsync()
        if (-not $process.WaitForExit(15000)) {
            $process.Kill()
            throw 'ADB excedeu o tempo limite.'
        }
        if ($process.ExitCode -ne 0) { throw 'ADB recusou o comando. Confira a autorizacao USB.' }
        return $out.Result.Trim()
    } finally { $process.Dispose() }
}

function Get-ClaraUsbSerial {
    param([string]$Executable)
    $state = Invoke-ClaraAdb $Executable @('-d', 'get-state')
    if ($state -ne 'device') { throw 'Conecte um unico Android USB autorizado.' }
    $serial = Invoke-ClaraAdb $Executable @('-d', 'get-serialno')
    if ($serial -notmatch '^[A-Za-z0-9._-]+$' -or $serial -eq 'unknown') {
        throw 'Identidade USB nao confirmada.'
    }
    return $serial
}

function Get-ClaraReverseTarget {
    param([string]$Executable, [string]$Serial)
    $text = Invoke-ClaraAdb $Executable @('-s', $Serial, 'reverse', '--list')
    $targets = @()
    foreach ($line in ($text -split '\r?\n')) {
        if ($line -match '^\S+\s+(tcp:[0-9]+)\s+(tcp:[0-9]+)\s*$') {
            if ($Matches[1] -eq "tcp:$script:DevicePort") { $targets += $Matches[2] }
        } elseif ($line.Trim() -and $line -match "(^|\s)tcp:$script:DevicePort(\s|$)") {
            throw 'Mapeamento USB ambiguo.'
        }
    }
    if ($targets.Count -gt 1) { throw 'Mapeamento USB ambiguo.' }
    if ($targets.Count -eq 1) { return $targets[0] }
    return $null
}

function Test-ClaraLocal {
    # No proxy, cookies, redirects or authenticated requests.
    $response = $null
    try {
        $request = [System.Net.HttpWebRequest]::Create("http://127.0.0.1:$script:DevicePort/")
        $request.Proxy = $null
        $request.AllowAutoRedirect = $false
        $request.Timeout = 5000
        $request.ReadWriteTimeout = 5000
        $response = $request.GetResponse()
        if ([int]$response.StatusCode -ne 200) { throw 'Pagina local indisponivel.' }
        $reader = New-Object System.IO.StreamReader($response.GetResponseStream())
        try {
            $buffer = New-Object char[] 32768
            $count = $reader.ReadBlock($buffer, 0, $buffer.Length)
            $html = [string]::new($buffer, 0, $count)
            if ($html -notmatch 'id="login-form"' -or $html -notmatch 'Clara') {
                throw 'A pagina local nao corresponde a Clara.'
            }
        } finally { $reader.Dispose() }
    } finally { if ($response) { $response.Dispose() } }
    $response = $null
    try {
        $request = [System.Net.HttpWebRequest]::Create("http://127.0.0.1:$script:DevicePort/api/accounts")
        $request.Proxy = $null
        $request.AllowAutoRedirect = $false
        $request.Timeout = 5000
        $response = $request.GetResponse()
        throw 'A API local nao exige autenticacao.'
    } catch [System.Net.WebException] {
        $response = $_.Exception.Response
        if (-not $response -or [int]$response.StatusCode -ne 401) {
            throw 'A protecao da API local nao foi confirmada.'
        }
    } finally { if ($response) { $response.Dispose() } }
}

function Add-ClaraUsbLink {
    param([string]$Executable)
    Test-ClaraLocal
    $serial = Get-ClaraUsbSerial $Executable
    if (Get-ClaraReverseTarget $Executable $serial) {
        throw 'A porta do aparelho ja possui um vinculo. Nenhum vinculo foi alterado.'
    }
    if ((Get-ClaraUsbSerial $Executable) -ne $serial) { throw 'O aparelho USB mudou.' }
    try {
        $null = Invoke-ClaraAdb $Executable @('-s', $serial, 'reverse', '--no-rebind',
            "tcp:$script:DevicePort", "tcp:$script:DevicePort")
    } catch {
        # The device may have applied the mapping before the client failed or timed out.
        # It may also belong to a concurrent tool. Do not remove an inconclusive mapping.
        throw 'Criacao do vinculo nao confirmada. Confira o aparelho e a lista de vinculos conforme docs/ANDROID_USB.md antes de tentar novamente. Nenhuma remocao automatica foi feita.'
    }
    return $serial
}

function Remove-ClaraUsbLink {
    param([string]$Executable, [string]$Serial)
    # Refuse if the USB device changed, disappeared, or the target changed.
    try {
        if ((Get-ClaraUsbSerial $Executable) -ne $Serial) { return $false }
        if ((Get-ClaraReverseTarget $Executable $Serial) -ne "tcp:$script:DevicePort") { return $false }
        $null = Invoke-ClaraAdb $Executable @('-s', $Serial, 'reverse', '--remove', "tcp:$script:DevicePort")
        return $true
    } catch { return $false }
}

function Start-ClaraUsb {
    param([string]$Requested)
    $adb = Find-ClaraAdb $Requested
    $serial = Add-ClaraUsbLink $adb
    try {
        Write-Host 'No Chrome do aparelho, abra http://localhost:18181/'
        Write-Host 'Use apenas dados ficticios. Mantenha o diario aberto no computador.'
        $null = Read-Host 'Pressione Enter para remover este vinculo'
    } finally {
        if (-not (Remove-ClaraUsbLink $adb $serial)) {
            throw 'Vinculo nao removido por seguranca. Confira o aparelho e consulte docs/ANDROID_USB.md para remocao manual.'
        }
    }
}

if (-not $LibraryOnly) {
    try { Start-ClaraUsb $AdbPath }
    catch { Write-Error $_.Exception.Message; exit 1 }
}
