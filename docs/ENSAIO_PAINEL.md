# Conferência do painel no navegador

Na recuperação de rascunhos da GAST-53, o cartão usado no recibo precisa estar ausente da lista inicial. O ensaio aguarda a nova opção após a perda simulada da resposta, exige uma única ocorrência com o nome exato e usa essa opção ao criar a fatura. Assim, um cartão da carga inicial não satisfaz a verificação enquanto o painel atualiza a lista.

Antes de iniciar o navegador, rode `pwsh -NoProfile -File scripts/quality/check-web.ps1`. A mesma etapa do portão confere a sintaxe de todos os módulos JavaScript de produção e da demonstração, depois executa os arquivos `*.test.cjs` sob `backend/src/test/js`. Os novos testes de importação e acesso pelo celular entram nessa lista pelo nome de arquivo. A falta de uma das duas suítes originais interrompe a verificação.

Na GAST-74, rode também `node --test backend/src/test/js/session-tabs.test.cjs` para conferir isoladamente a saída durante o carregamento, falhas de comunicação entre abas e respostas tardias. Em `checkSandbox`, o painel simula os eventos persistidos de ida e volta pelo histórico e verifica que os valores ficam ocultos até confirmar o titular. O ensaio desativa o canal de mensagens apenas na segunda aba e alterna qual aba sai para conferir o aviso temporário por armazenamento nos dois sentidos. Os testes Node também entregam o mesmo identificador aleatório pelos dois meios, nas duas ordens, com novo login entre entregas. A sessão nova deve permanecer aberta. Se o servidor informar que o titular mudou, a aba desatualizada limpa o painel sem enviar um aviso de saída para a sessão atual. Uma terceira aba navega para a captura rápida e volta pelo histórico primeiro com a sessão ativa e depois de sair em outra aba. O ensaio distingue uma recarga da restauração nativa do cache de navegação. Na restauração, verifica se a página ainda estava oculta antes de o aplicativo tratar o retorno. Após a saída, exige a tela de entrada sem as linhas do diário.

O [ensaio local](../scripts/panel/verify.py) usa o JAR de produção gerado por [`scripts/verify.ps1`](../scripts/verify.ps1). É uma verificação adicional. O portão dos PRs continua independente do Playwright.

## Como executar

Os testes de gravação em `backend/src/test/js/amount.test.cjs` aguardam a chegada da requisição simulada antes de responder ou provocar uma falha. O caso de resposta perdida verifica também se a consulta mensal concorrente já começou. Para executar só esses dois casos, use `node --test --test-name-pattern="lost transaction writes hide reports|editing sends the displayed revision" backend/src/test/js/amount.test.cjs`.

1. Na raiz da cópia de desenvolvimento, execute `pwsh -NoProfile -File scripts/verify.ps1` para montar o JAR e ter a imagem `postgres:17-alpine` no Docker local.
2. Disponibilize o módulo Node.js `playwright` para os scripts. No Windows, o ensaio usa o Microsoft Edge instalado. Em outros sistemas, usa o Chromium do Playwright. A verificação desta versão foi feita no Windows com Edge.
3. Na mesma janela, execute `python scripts/panel/verify.py`. A saída informa em qual etapa a execução parou. O sucesso retorna código zero após a confirmação da limpeza.

Se precisar do módulo no Windows, este exemplo em PowerShell prepara uma pasta separada do repositório. A instalação requer npm e acesso à rede. O ensaio só precisa da instalação local.

```powershell
$pasta = Join-Path ([IO.Path]::GetTempPath()) ("gastos-navegador-" + [guid]::NewGuid().ToString("N"))
npm install --prefix $pasta --no-audit --no-fund --ignore-scripts playwright@1.62.1
if ($LASTEXITCODE -ne 0) { throw "Falha ao preparar o Playwright." }
$anterior = $env:NODE_PATH
try {
    $env:NODE_PATH = Join-Path $pasta "node_modules"
    python scripts/panel/verify.py
    if ($LASTEXITCODE -ne 0) { throw "O ensaio do painel falhou." }
} finally {
    $env:NODE_PATH = $anterior
}
```

A pasta temporária de módulos pode ser reutilizada. O programa não solicita nome, endereço de serviço, senha, arquivo financeiro ou conexão de banco.

## O que é conferido

Antes do login, o Chromium lê o manifesto da Clara pelo protocolo de desenvolvimento do navegador e decodifica os ícones. O ensaio confere a origem e as dimensões declaradas, sem instalar o aplicativo no dispositivo.

- Na edição de um lançamento do CSV de exemplo, o navegador perde a resposta após a gravação. A revisão confirmada permite gravar uma nova descrição. Reabrir a linha durante a edição mantém o rascunho. O teste confere o número de lançamentos e o gasto do mês.
- Em 360 px, dois titulares fictícios ficam separados. A navegação por teclado exibe o foco no mês. O teste usa filtros individuais e combinados de texto, tipo, conta e categoria, inclusive nomes com barras e lançamentos sem vínculo.
- Em 320 px, alterar a formatação do valor de uma meta já confirmada deve manter uma única meta na lista. O teste atrasa a confirmação de uma edição enquanto a pessoa troca o nome e apaga temporariamente o alvo. A edição seguinte precisa gravar o novo valor. Um conflito simulado seguido de cancelamento confirmado mantém os campos para conferência.
- Na busca por “cafe”, a linha de “Café” permanece no painel com os mesmos controles. Uma interrupção simulada de rede ao listar contas suspende o filtro, desabilita o vínculo e mantém o subtotal dos critérios disponíveis. O ensaio confere a restauração, repete a falha e limpa a seleção antes da recuperação.
- Com 201 transferências de teste, o ensaio atrasa a segunda página, verifica o bloqueio dos seletores, associa um movimento da primeira página ao da segunda e desfaz o vínculo.
- A mudança de dezembro para janeiro atrasa a resposta da lista de contas. As atribuições aguardam o catálogo atual. O estorno de janeiro reduz o gasto da conta da compra de dezembro.
- O teste vincula a compra de cartão do exemplo à segunda parcela de um plano fictício. Confere se a primeira parcela fica sem opções e volta a oferecer a mesma compra após a desvinculação. O total realizado do mês permanece igual.
- Em 360 e 1.280 px, o relatório de três meses distingue o mês sem registros. A tela separa saldo informado, vencimentos sem total, composição dos gastos e limites por categoria. O teste verifica o foco claro sobre o cartão escuro e simula um conflito ao remover um limite. Confere a recarga após rejeição definitiva e a recuperação manual se a resposta de cancelamento também falhar.
- O servidor grava uma categoria e o navegador perde a resposta. O teste digita outro nome antes de atualizar o mês, confere o recibo, tenta repetir a primeira com espaço adicional e cria a segunda com um envio explícito. Cada uma deve aparecer uma única vez.
- Em 320 px, o teste edita o CSV enquanto a confirmação anterior está em andamento. Confere reimportação, conflito e o [exemplo do README](../README.md#exemplo-de-um-mês), inclusive os valores exatos do mês.
- Em 320 px, cria uma regra fictícia e preenche os seis campos de outra. Confere que o rascunho sobrevive à tentativa de edição e às ações de desativar e reativar a primeira regra. Depois descarta o rascunho e cancela a edição.
- Ao sair, verifica a limpeza do diário, dos relatórios, do CSV, das listas de faturas e parcelas e dos rascunhos de recorrência, cartão, fatura e compra parcelada.

Para conferir também a criação de lançamentos, o ensaio em 320 px preenche um rascunho com um valor parcial, tenta editar uma linha, descarta o rascunho e cancela a edição. A quantidade de lançamentos e o total do mês devem continuar iguais.

Em seguida, o ensaio interrompe a resposta de uma criação que o servidor já gravou. Outra aba confere o recibo. A primeira digita novamente o mesmo valor e atualiza o mês. As duas consultas devem retornar o recibo, a primeira aba deve conservar os campos e o descarte deve encerrar o rascunho com um único envio no total.

Em 320 px, o navegador perde a resposta após a gravação de um cartão, de uma fatura e de um plano parcelado. O ensaio identifica cada etapa separadamente. Ao atualizar as listas, o painel preserva o espaço no fim do apelido do cartão, a casa decimal em edição na fatura e o valor do plano redigitado até ficar igual ao enviado.

Duas abas usam a mesma sessão descartável. O navegador interrompe uma criação antes de chegar ao servidor. A segunda aba atualiza o mês e confirma a ausência do recibo. Dados diferentes são recusados sem envio. O ensaio confere um único envio explícito com a chave original, um lançamento na lista e a recuperação da confirmação na primeira aba. Nenhum identificador de operação é impresso.

Em outra aba de 360 px, o ensaio conta os pedidos de originais para estorno e de transferências. Confere zero pedidos no topo com o resumo visível, uma consulta ao aproximar a seção de estornos e outra ao focar o título de transferências sem rolar a página. Voltar aos títulos mantém uma consulta por lista.

### Aviso de orçamento

O aviso da visão geral mostra o excesso do orçamento e leva ao filtro das categorias acima do limite. O ensaio verifica o foco no filtro, a largura de 320 px e a remoção do aviso enquanto há uma alteração sem confirmação.

## Isolamento e limites

O script cria um contêiner PostgreSQL com nome aleatório. Banco e aplicação usam portas temporárias em `127.0.0.1`. As credenciais duram apenas pelo ensaio. O navegador usa um perfil descartável, com requisições restritas à origem de teste. A [carga fictícia](../scripts/panel/seed.sql) é aplicada pelo identificador do contêiner criado para esta execução. O programa encerra a aplicação e remove o banco, inclusive se uma asserção falhar. Se houver corte de energia ou encerramento forçado, confira no Docker local se restou algum contêiner de teste com o prefixo `codex-gastos-panel-`.

A largura simulada não comprova a navegação em um aparelho real. A restauração pessoal e o acesso por HTTPS privado no celular continuam com o titular.
