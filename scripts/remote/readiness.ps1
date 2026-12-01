function Assert-EmptyTailnetConfiguration {
    param([Parameter(Mandatory)][string] $Json)
    # Fail closed for unknown formats, including empty arrays and empty text.
    if ($Json -notmatch '^\s*(null|\{\s*\})\s*$') {
        throw 'Já existe configuração Serve/Funnel ou o estado não pôde ser verificado; nenhuma alteração será feita.'
    }
}

function Assert-RemoteReadiness {
    param(
        [bool] $Online,
        [Parameter(Mandatory)][string] $ServeJson,
        [Parameter(Mandatory)][string] $FunnelJson,
        [AllowEmptyCollection()][array] $Listeners,
        [AllowEmptyCollection()][string[]] $Cookie,
        [int] $AnonymousStatus
    )
    if (-not $Online) { throw 'O Tailscale não está conectado.' }
    Assert-EmptyTailnetConfiguration $ServeJson
    Assert-EmptyTailnetConfiguration $FunnelJson
    if ($Listeners.Count -ne 1 -or $Listeners[0].LocalAddress -ne '127.0.0.1') {
        throw 'O aplicativo deve escutar apenas em 127.0.0.1:8080.'
    }
    if ($AnonymousStatus -ne 401) { throw 'A API não rejeitou uma consulta anônima.' }
    # Each Set-Cookie header is independent; attributes on other cookies do not protect JSESSIONID.
    $sessionCookies = @($Cookie | Where-Object { $_ -cmatch '^JSESSIONID=[^;,\s]+' })
    if ($sessionCookies.Count -ne 1 -or $sessionCookies[0].Contains(',')) {
        throw 'O cookie de sessão não pôde ser verificado.'
    }
    $attributes = @($sessionCookies[0].Split(';') | Select-Object -Skip 1 | ForEach-Object { $_.Trim() })
    if ($attributes -notcontains 'Secure' -or $attributes -notcontains 'HttpOnly' -or
        $attributes -notcontains 'SameSite=Strict') {
        throw 'O cookie de sessão não está configurado para HTTPS seguro.'
    }
}

function Assert-ExpectedJava {
    param([string] $Name, [string] $CommandLine, [string] $ExpectedJar)
    if ($Name -ine 'java.exe' -or [string]::IsNullOrWhiteSpace($CommandLine) -or
        [string]::IsNullOrWhiteSpace($ExpectedJar)) {
        throw 'O serviço local não corresponde ao aplicativo esperado.'
    }
    # Accept only the exact documented Java invocation; avoid substring matches and ambiguous quoting.
    $escaped = [regex]::Escape($ExpectedJar)
    $jarArgument = if ($ExpectedJar -match '\s') { '"' + $escaped + '"' } else { '(?:"' + $escaped + '"|' + $escaped + ')' }
    $pattern = '^\s*(?:"[^"]+"|[^\s"]+)\s+-jar\s+' + $jarArgument + '\s+--spring\.profiles\.active=remote\s*$'
    if ($CommandLine -inotmatch $pattern) {
        throw 'O serviço local não corresponde ao aplicativo esperado.'
    }
}
