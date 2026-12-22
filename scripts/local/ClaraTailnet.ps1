# Fixed checks invoked by ClaraLocal with input supplied on stdin. No settings are changed.
$ErrorActionPreference = 'Stop'

function Require-Private([bool] $Condition) {
    if (-not $Condition) { throw 'Pre-verificacao privada recusada.' }
}

function Test-EmptyConfig([string] $Json) {
    return $Json -cmatch '^\s*(null|\{\s*\})\s*$'
}

function Test-EmptyObject($Object) {
    return $null -eq $Object -or ($Object -is [pscustomobject] -and @($Object.PSObject.Properties).Count -eq 0)
}

function Require-Keys($Object, [string[]] $Names) {
    Require-Private ($Object -is [pscustomobject])
    $keys = @($Object.PSObject.Properties.Name)
    Require-Private ($keys.Count -eq $Names.Count -and @($keys | Where-Object { $_ -cnotin $Names }).Count -eq 0)
}

function Assert-NoServices([string] $Json) {
    if (Test-EmptyConfig $Json) { return }
    $config = ConvertFrom-Json -InputObject $Json
    Require-Private ($config -is [pscustomobject])
    $keys = @($config.PSObject.Properties.Name)
    if ($keys -ccontains 'version') {
        Require-Private ($config.version -ceq '0.0.1' -and @($keys | Where-Object { $_ -cnotin @('version','services') }).Count -eq 0)
        Require-Private (Test-EmptyObject $config.services)
    } else {
        Require-Keys $config @('Services')
        Require-Private (Test-EmptyObject $config.Services)
    }
}

function Get-PrivateHost([string] $Json) {
    $state = ConvertFrom-Json -InputObject $Json
    Require-Private ($state -is [pscustomobject] -and $state.Self -is [pscustomobject] -and $state.CurrentTailnet -is [pscustomobject])
    Require-Private ($state.BackendState -ceq 'Running' -and $state.Self.Online -is [bool] -and $state.Self.Online)
    Require-Private ($state.CurrentTailnet.MagicDNSEnabled -is [bool] -and $state.CurrentTailnet.MagicDNSEnabled)
    Require-Private ($state.Self.DNSName -is [string] -and $state.CurrentTailnet.MagicDNSSuffix -is [string])
    Require-Private (-not $state.Self.DNSName.EndsWith('..') -and $state.CertDomains -is [array])
    $name = $state.Self.DNSName.TrimEnd('.').ToLowerInvariant()
    $suffix = $state.CurrentTailnet.MagicDNSSuffix.ToLowerInvariant()
    $label = '[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?'
    Require-Private ($name -cmatch ('^' + $label + '\.' + $label + '\.ts\.net$') -and
        $suffix -cmatch ('^' + $label + '\.ts\.net$') -and $name.EndsWith('.' + $suffix))
    Require-Private (@($state.CertDomains | Where-Object { $_ -is [string] -and $_.ToLowerInvariant() -ceq $name }).Count -eq 1)
    return $name
}

function Assert-PrivateServe([string] $Json, [string] $Name) {
    $config = ConvertFrom-Json -InputObject $Json
    Require-Private ($config -is [pscustomobject])
    $top = @($config.PSObject.Properties.Name)
    Require-Private ($top -ccontains 'Foreground' -and @($top | Where-Object { $_ -cnotin @('Foreground','TCP','Web','AllowFunnel','Services') }).Count -eq 0)
    foreach ($key in @('TCP','Web','AllowFunnel','Services')) { Require-Private (Test-EmptyObject $config.$key) }
    $sessions = @($config.Foreground.PSObject.Properties)
    Require-Private ($config.Foreground -is [pscustomobject] -and $sessions.Count -eq 1)
    $session = $sessions[0].Value
    Require-Private ($session -is [pscustomobject])
    $keys = @($session.PSObject.Properties.Name)
    Require-Private ($keys -ccontains 'TCP' -and $keys -ccontains 'Web' -and @($keys | Where-Object { $_ -cnotin @('TCP','Web','AllowFunnel') }).Count -eq 0)
    $endpoint = $Name + ':443'
    if (-not (Test-EmptyObject $session.AllowFunnel)) {
        Require-Keys $session.AllowFunnel @($endpoint)
        Require-Private ($session.AllowFunnel.$endpoint -is [bool] -and -not $session.AllowFunnel.$endpoint)
    }
    Require-Keys $session.TCP @('443')
    Require-Keys $session.TCP.'443' @('HTTPS')
    Require-Private ($session.TCP.'443'.HTTPS -is [bool] -and $session.TCP.'443'.HTTPS)
    Require-Keys $session.Web @($endpoint)
    Require-Keys $session.Web.$endpoint @('Handlers')
    Require-Keys $session.Web.$endpoint.Handlers @('/')
    Require-Keys $session.Web.$endpoint.Handlers.'/' @('Proxy')
    Require-Private ($session.Web.$endpoint.Handlers.'/'.Proxy -cin @('http://127.0.0.1:18181','http://127.0.0.1:18181/'))
}
