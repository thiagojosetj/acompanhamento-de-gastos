# Modo offline de bolso

O modo de bolso é opcional. O painel pode registrar o service worker `/clara-worker.js` no escopo `/` por escolha explícita. A instalação não depende de login e baixa exclusivamente os quatro arquivos estáticos públicos de bolso com GET sem credenciais, sem seguir redirecionamentos e sem usar cache HTTP.

- `/bolso.html`
- `/bolso.css`
- `/bolso.js`
- `/clara-pocket-store.js`

Cada resposta precisa ser HTTP 200, ter URL exata no mesmo domínio, conteúdo não vazio e tipo MIME previsto (HTML, CSS ou JavaScript). O worker verifica o conjunto completo antes de escrever o cache. Se a gravação falhar, descarta apenas a nova versão. Uma instalação com falha não substitui o worker ativo. Uma versão já completa é reutilizada sem sobrescrever seu cache; alterações dos arquivos devem receber novo número de versão. A ativação remove apenas versões anteriores com nome correspondente ao padrão `clara-bolso-v<N>`. O cache atual se chama `clara-bolso-v1`.

## Requisições

Os quatro recursos de bolso, na URL exata e sem parâmetros, são servidos exclusivamente pelo cache enquanto o worker controla uma página. A falta de um recurso retorna 503. Navegações GET para `/` e `/index.html` sem parâmetros tentam a rede sem cache HTTP com limite de quatro segundos e usam a página de bolso em caso de falha. Respostas HTTP de erro, inclusive 401, 403 e 500, continuam sendo entregues normalmente.

O worker deixa todas as outras requisições a cargo do navegador, incluindo APIs, login, arquivos da interface principal, métodos diferentes de GET, URLs com parâmetros e outros domínios. Nenhum resultado financeiro, página do diário autenticado, token, extrato ou requisição de sincronização é armazenado no cache de bolso.

## Estado e remoção

Para habilitar, registre usando `navigator.serviceWorker.register("/clara-worker.js", {scope: "/", updateViaCache: "none"})`. A conclusão exige que a registration tenha worker ativo com estado `activated`, que o cache `clara-bolso-v1` exista e que contenha os quatro recursos. Antes de anunciar disponibilidade, consulte `caches.has` e depois use `cache.match` com os quatro caminhos exatos e as opções de requisição da instalação. Uma instalação em andamento não confirma disponibilidade.

Para remover o acesso offline, o painel pode obter a registration desse escopo, confirmar a identidade do script, chamar `unregister()` e apagar apenas caches com o padrão de nomes acima. Uma página aberta ainda pode estar sob controle do worker removido até recarregar. Sem o cache, ele não fornece a página de bolso. Esta remoção trata os arquivos do modo offline. Os dados que uma pessoa eventualmente tenha salvo na área de bolso exigem uma ação própria e explícita.

## Verificações

Os testes do worker usam somente recursos sintéticos e simulam falha de rede, tempo limite, falha de instalação, redirecionamentos, tipo de conteúdo errado, limpeza seletiva e requisições excluídas. Os testes de segurança conferem as permissões públicas dos cinco caminhos exatos com GET e a autenticação das demais rotas.
