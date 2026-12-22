$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Conectar-Android.ps1') -LibraryOnly

function Assert-Usb {
    param([bool]$Condition)
    if (-not $Condition) { throw 'Falha no teste sintetico USB.' }
}
function Assert-UsbRefused {
    param([scriptblock]$Action)
    $refused = $false
    try { $null = & $Action } catch { $refused = $true }
    Assert-Usb $refused
}
function Test-ClaraLocal {
    if ($script:LocalDown) { throw 'Local indisponivel simulado.' }
}
function Invoke-ClaraAdb {
    param([string]$Executable, [string[]]$Arguments)
    $command = $Arguments -join ' '
    $script:Calls += $command
    switch -Exact ($command) {
        '-d get-state' { if ($script:Unauthorized) { return 'unauthorized' }; return 'device' }
        '-d get-serialno' { return $script:Serial }
        '-s USB123 reverse --list' { return $script:Mapping }
        '-s USB123 reverse --no-rebind tcp:18181 tcp:18181' {
            if ($script:Mapping) { throw 'Porta ocupada.' }
            $script:Mapping = 'UsbFfs tcp:18181 tcp:18181'
            if ($script:LostCreate) { throw 'Resposta perdida apos criacao.' }
            return ''
        }
        '-s USB123 reverse --remove tcp:18181' { $script:Mapping = ''; return '' }
        default { throw 'Comando inesperado no teste.' }
    }
}
function Reset-Usb {
    $script:Calls = @()
    $script:Serial = 'USB123'
    $script:Mapping = ''
    $script:Unauthorized = $false
    $script:LocalDown = $false
    $script:LostCreate = $false
}

Reset-Usb
$serial = Add-ClaraUsbLink 'simulado'
Assert-Usb ($serial -eq 'USB123')
Assert-Usb ($script:Calls -contains '-s USB123 reverse --no-rebind tcp:18181 tcp:18181')
Assert-Usb (Remove-ClaraUsbLink 'simulado' $serial)
Assert-Usb ($script:Mapping -eq '')

Reset-Usb
$script:Mapping = 'UsbFfs tcp:18181 tcp:9000'
Assert-UsbRefused { Add-ClaraUsbLink 'simulado' }
Assert-Usb (-not ($script:Calls -match '--remove|--no-rebind'))

Reset-Usb
$script:LostCreate = $true
$message = ''
try { $null = Add-ClaraUsbLink 'simulado' } catch { $message = $_.Exception.Message }
Assert-Usb ($message -match 'Criacao do vinculo nao confirmada.*ANDROID_USB.md')
Assert-Usb ($script:Mapping -eq 'UsbFfs tcp:18181 tcp:18181')
Assert-Usb (-not ($script:Calls -match '--remove'))

Reset-Usb
$serial = Add-ClaraUsbLink 'simulado'
$script:Serial = 'OTHER'
Assert-Usb (-not (Remove-ClaraUsbLink 'simulado' $serial))
Assert-Usb (-not ($script:Calls -match '--remove'))

Reset-Usb
$serial = Add-ClaraUsbLink 'simulado'
$script:Mapping = 'UsbFfs tcp:18181 tcp:9000'
Assert-Usb (-not (Remove-ClaraUsbLink 'simulado' $serial))
Assert-Usb (-not ($script:Calls -match '--remove'))

Reset-Usb
$script:Unauthorized = $true
Assert-UsbRefused { Add-ClaraUsbLink 'simulado' }
Assert-Usb (-not ($script:Calls -match 'reverse'))

Reset-Usb
$script:LocalDown = $true
Assert-UsbRefused { Add-ClaraUsbLink 'simulado' }
Assert-Usb ($script:Calls.Count -eq 0)

Reset-Usb
$script:Mapping = "UsbFfs tcp:1234 tcp:4321`nUsbFfs tcp:18181 tcp:18181"
Assert-Usb ((Get-ClaraReverseTarget 'simulado' 'USB123') -eq 'tcp:18181')
$script:Mapping = "UsbFfs tcp:18181 tcp:18181`nUsbFfs tcp:18181 tcp:9000"
Assert-UsbRefused { Get-ClaraReverseTarget 'simulado' 'USB123' }

# Exercise the CMD's fixed precheck with synthetic policy/signature answers.
# Replace only the process exit to keep this test runner alive; no policy is changed.
$policyLine = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'Conectar-Android.cmd') |
    Where-Object { $_ -match ' -Command ' }
Assert-Usb ($policyLine.Count -eq 1 -and $policyLine -match ' -Command "(.*)"$')
$policyCheck = [scriptblock]::Create(($Matches[1] -replace '\bexit 1\b', "throw 'politica recusada'"))
function Get-ExecutionPolicy { return $script:Policy }
function Get-AuthenticodeSignature { param([string]$LiteralPath); return [pscustomobject]@{Status=$script:Signature} }
$env:CLARA_USB_SCRIPT = 'simulado'
try {
    $script:Policy = 'Restricted'; $script:Signature = 'Valid'
    Assert-UsbRefused { & $policyCheck }
    $script:Policy = 'AllSigned'; $script:Signature = 'NotSigned'
    Assert-UsbRefused { & $policyCheck }
    $script:Policy = 'AllSigned'; $script:Signature = 'Valid'
    & $policyCheck
    $script:Policy = 'RemoteSigned'; $script:Signature = 'NotSigned'
    & $policyCheck
} finally { Remove-Item Env:CLARA_USB_SCRIPT -ErrorAction SilentlyContinue }
Write-Host 'Testes sinteticos USB aprovados. Nenhum ADB executado.'
