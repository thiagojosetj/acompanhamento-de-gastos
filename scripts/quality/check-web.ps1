$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$sources = @(Get-ChildItem -LiteralPath (Join-Path $root 'backend/src/main/resources/static') -File -Recurse -Filter '*.js' | Sort-Object FullName)
$tests = @(Get-ChildItem -LiteralPath (Join-Path $root 'backend/src/test/js') -File -Recurse -Filter '*.test.cjs' | Sort-Object FullName)
if ('app.js' -notin $sources.Name -or 'amount.test.cjs' -notin $tests.Name -or 'review.test.cjs' -notin $tests.Name) {
    throw 'Faltam arquivos obrigatórios da suíte web.'
}
$review = (Resolve-Path (Join-Path $root 'backend/src/test/resources/review-demo/review.js')).Path
foreach ($source in @($sources.FullName) + @($review)) {
    & node --check $source
    if ($LASTEXITCODE -ne 0) { throw 'Falha na verificação de sintaxe JavaScript.' }
}
$files = @($tests.FullName)
& node --test @files
if ($LASTEXITCODE -ne 0) { throw 'Falha nos testes da aplicação web.' }
