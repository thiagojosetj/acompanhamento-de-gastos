# Synthetic inputs only. Does not invoke Tailscale, HTTP, PostgreSQL or a Windows profile.
. (Join-Path $PSScriptRoot 'ClaraTailnet.ps1')
$count = 0
function Expect-Rejection([scriptblock] $Action) {
    $rejected = $false
    try { & $Action } catch { $rejected = $true }
    if (-not $rejected) { throw 'Caso sintetico indevidamente aceito.' }
    $script:count++
}
function Expect-True([bool] $Condition) {
    if (-not $Condition) { throw 'Caso sintetico incorreto.' }
    $script:count++
}

$name = 'machine.example.ts.net'
$state = '{"BackendState":"Running","Self":{"Online":true,"DNSName":"machine.example.ts.net."},"CurrentTailnet":{"MagicDNSEnabled":true,"MagicDNSSuffix":"example.ts.net"},"CertDomains":["machine.example.ts.net"]}'
Expect-True ((Get-PrivateHost $state) -ceq $name)
Expect-Rejection { Get-PrivateHost ($state.Replace('"Online":true','"Online":false')) }
Expect-Rejection { Get-PrivateHost ($state.Replace('"Running"','"Stopped"')) }
Expect-Rejection { Get-PrivateHost ($state.Replace('"MagicDNSEnabled":true','"MagicDNSEnabled":false')) }
Expect-Rejection { Get-PrivateHost ($state.Replace('"CertDomains":["machine.example.ts.net"]','"CertDomains":[]')) }
Expect-Rejection { Get-PrivateHost ($state.Replace('["machine.example.ts.net"]','"machine.example.ts.net"')) }
Expect-Rejection { Get-PrivateHost ($state.Replace('machine.example.ts.net.','machine.example.ts.net..')) }
Expect-Rejection { Get-PrivateHost ($state.Replace('machine.example.ts.net','machine.example.ts.net.evil.invalid')) }
Expect-True (Test-EmptyConfig 'null')
Expect-True (Test-EmptyConfig '{ }')
Expect-True (-not (Test-EmptyConfig '{"TCP":{}}'))
Expect-True (-not (Test-EmptyConfig '[]'))
Assert-NoServices '{"version":"0.0.1"}'; $count++
Assert-NoServices '{"version":"0.0.1","services":{}}'; $count++
Expect-Rejection { Assert-NoServices '{"version":"0.0.1","services":{"svc:other":{}}}' }
Expect-Rejection { Assert-NoServices '{"version":"1.0","services":{}}' }
Expect-Rejection { Assert-NoServices '[]' }

$route = '{"Foreground":{"fake-session":{"TCP":{"443":{"HTTPS":true}},"Web":{"machine.example.ts.net:443":{"Handlers":{"/":{"Proxy":"http://127.0.0.1:18181"}}}}}}}'
Assert-PrivateServe $route $name; $count++
Expect-Rejection { Assert-PrivateServe ($route.Replace('127.0.0.1:18181','127.0.0.1:8080')) $name }
Expect-Rejection { Assert-PrivateServe ($route.Replace('"HTTPS":true','"HTTPS":false')) $name }
Expect-Rejection { Assert-PrivateServe ($route.Replace('"fake-session":{','"another":{},"fake-session":{')) $name }
Expect-Rejection { Assert-PrivateServe ($route.Replace('"TCP":','"AllowFunnel":{"machine.example.ts.net:443":true},"TCP":')) $name }
Expect-Rejection { Assert-PrivateServe ($route.Replace('"Foreground":','"Web":{"another":{}},"Foreground":')) $name }
Expect-Rejection { Assert-PrivateServe ($route.Replace('"/":{','"/other":{')) $name }
Expect-Rejection { Assert-PrivateServe ($route.Replace('machine.example.ts.net','other.example.ts.net')) $name }
Write-Output "$count verificacoes sinteticas do acesso privado passaram."
