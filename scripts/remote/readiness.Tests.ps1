$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'readiness.ps1')
$secureCookie = 'JSESSIONID=synthetic; Path=/; Secure; HttpOnly; SameSite=Strict'
$local = @([pscustomobject]@{ LocalAddress = '127.0.0.1' })
function Assert-Fails([scriptblock] $operation, [string] $label) {
    $failed = $false
    try { & $operation } catch { $failed = $true }
    if (-not $failed) { throw "Expected refusal: $label" }
}
Assert-RemoteReadiness -Online $true -ServeJson '{}' -FunnelJson 'null' -Listeners $local -Cookie $secureCookie -AnonymousStatus 401
Assert-RemoteReadiness -Online $true -ServeJson '{}' -FunnelJson '{}' -Listeners $local -Cookie @('other=synthetic; Secure; HttpOnly; SameSite=Strict', $secureCookie) -AnonymousStatus 401
Assert-Fails { Assert-RemoteReadiness -Online $false -ServeJson '{}' -FunnelJson '{}' -Listeners $local -Cookie $secureCookie -AnonymousStatus 401 } 'offline'
Assert-Fails { Assert-RemoteReadiness -Online $true -ServeJson '{"TCP":{"443":{}}}' -FunnelJson '{}' -Listeners $local -Cookie $secureCookie -AnonymousStatus 401 } 'existing serve'
Assert-Fails { Assert-RemoteReadiness -Online $true -ServeJson '{}' -FunnelJson '{"AllowFunnel":{"443":true}}' -Listeners $local -Cookie $secureCookie -AnonymousStatus 401 } 'existing funnel'
Assert-Fails { Assert-RemoteReadiness -Online $true -ServeJson '[]' -FunnelJson '{}' -Listeners $local -Cookie $secureCookie -AnonymousStatus 401 } 'unexpected array'
Assert-Fails { Assert-RemoteReadiness -Online $true -ServeJson 'invalid' -FunnelJson '{}' -Listeners $local -Cookie $secureCookie -AnonymousStatus 401 } 'invalid status'
Assert-Fails { Assert-RemoteReadiness -Online $true -ServeJson '{}' -FunnelJson '{}' -Listeners @([pscustomobject]@{LocalAddress='0.0.0.0'}) -Cookie $secureCookie -AnonymousStatus 401 } 'public bind'
Assert-Fails { Assert-RemoteReadiness -Online $true -ServeJson '{}' -FunnelJson '{}' -Listeners @() -Cookie $secureCookie -AnonymousStatus 401 } 'no app'
Assert-Fails { Assert-RemoteReadiness -Online $true -ServeJson '{}' -FunnelJson '{}' -Listeners $local -Cookie 'JSESSIONID=synthetic; HttpOnly' -AnonymousStatus 401 } 'insecure cookie'
Assert-Fails { Assert-RemoteReadiness -Online $true -ServeJson '{}' -FunnelJson '{}' -Listeners $local -Cookie @('JSESSIONID=synthetic; HttpOnly; SameSite=Strict', 'other=synthetic; Secure; HttpOnly; SameSite=Strict') -AnonymousStatus 401 } 'attributes from unrelated cookie'
Assert-Fails { Assert-RemoteReadiness -Online $true -ServeJson '{}' -FunnelJson '{}' -Listeners $local -Cookie $secureCookie -AnonymousStatus 200 } 'anonymous access'
$jar = 'E:\Test Project\backend\target\gastos-0.2.0-SNAPSHOT.jar'
Assert-ExpectedJava -Name 'java.exe' -CommandLine ('"C:\Program Files\Java\bin\java.exe" -jar "' + $jar + '" --spring.profiles.active=remote') -ExpectedJar $jar
Assert-Fails { Assert-ExpectedJava -Name 'java.exe' -CommandLine ('"C:\Program Files\Java\bin\java.exe" -jar "' + $jar + '.evil" --spring.profiles.active=remote') -ExpectedJar $jar } 'jar suffix'
Assert-Fails { Assert-ExpectedJava -Name 'cmd.exe' -CommandLine ('"C:\Program Files\Java\bin\java.exe" -jar "' + $jar + '" --spring.profiles.active=remote') -ExpectedJar $jar } 'other process'
Write-Output 'Remote readiness: 15 checks passed.'
