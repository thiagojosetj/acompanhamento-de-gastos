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
Write-Host 'Testes sinteticos USB aprovados. Nenhum ADB executado.'
