# Estado vivo

## GitHub Issues e validação pelo celular em 27/12/2026

O [índice #122](https://github.com/thiagojosetj/acompanhamento-de-gastos/issues/122) reúne as referências públicas das tarefas do projeto GAST. A primeira conferência recuperou 70 chaves a partir da documentação, dos commits e dos PRs até #117. As referências GAST-64 a GAST-70 aparecem agrupadas no histórico de #26 a #104. Naquele levantamento, o site pessoal do Jira estava indisponível neste computador. Para retomar, confira o índice atual e a [lista completa no Jira](JIRA.md#conferir-o-github-issues), identifique o escopo de cada chave do grupo e confira se há outras tarefas. Reconcilie títulos, estados e vínculos sem duplicar registros.

Na mesma rodada, foram abertos os PRs [#123](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/123) para o aviso de leitura parcial, [#144](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/144) para diferenciar o cartão do recibo, [#154](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/154) para a ajuda no celular e [#192](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/192) para conferir as instituições da sessão. Ao recuperar o acesso ao Jira, confira as integrações na `main` e registre as evidências em GAST-53, GAST-57 e GAST-58. A [issue #193](https://github.com/thiagojosetj/acompanhamento-de-gastos/issues/193) acompanha as conexões sem produtos informados.

O ensaio conjunto passou em navegador com dados fictícios, incluindo o relógio de duas horas, a recuperação separada, a entrada em origem privada simulada e o encerramento do acesso. O aceite da [recuperação pessoal #118](https://github.com/thiagojosetj/acompanhamento-de-gastos/issues/118) e o do [telefone físico #119](https://github.com/thiagojosetj/acompanhamento-de-gastos/issues/119) continuam pendentes. Não houve validação com contas reais.

## Auditoria entre computadores em 26/12/2026

A referência de trabalho é `main`. O GitHub ainda usa `docs/fundacao` como branch padrão. Confira a [rotina do Jira](JIRA.md) em cada computador e use a cópia limpa de `main` para avançar por `--ff-only`. Preserve os trabalhos locais. A CI confere a chave da tarefa no título. O agente que entrega registra os resultados e relê as tarefas pelo acesso pessoal daquele computador.

### Consultas, importações e sessão

O [PR #114](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/114) entrou em `5ab9db0`. A evolução de doze meses passou de 24 consultas a uma. Os filtros mantêm seleções que ainda existem após recuperar o catálogo. Com o [PR #115](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/115) em `3cc86d2`, a confirmação de 200 movimentos sem conta passou de 1.406 a 10 instruções JDBC para novos e de 206 a 7 para repetidos. As contagens vêm de ensaios sintéticos.

Depois de atualizar a Clara, recarregue todas as abas que já estavam abertas. A saída avisa outras abas da mesma origem pelo canal de mensagens e por um aviso local temporário quando disponíveis. A página suspensa exige nova conferência do titular. Ao voltar pelo histórico, o Edge recarregou a página. O ensaio simulou também a restauração direta da memória.

O [PR #116](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/116) unifica a criação de leitores independentes para as respostas HTTP. No ensaio de 64 blocos de 16 KiB, as alocações da thread caíram de 4,18 MB para 2,08 MB. Essa medida se limita à leitura em memória, com dados fictícios. A [documentação do leitor](PLUGGY.md) descreve o limite de 1 MiB por resposta.

A GAST-75 adia a busca de candidatos até a aproximação ou o foco na seção. A GAST-76 protege as escolhas na paginação de transferências. Em 360 px, o [ensaio do painel](ENSAIO_PAINEL.md) passou com as consultas por seção, o vínculo entre páginas e seu desfazimento. Para identificar a versão das entregas, confira o primeiro pai da `main` e os registros de revisão e CI nas tarefas do Jira.

### Histórico da auditoria

Na retomada, a base local recebeu 180 commits até `0ae8d7f`. O histórico de #25 a #104 está conciliado em GAST-51 e GAST-64 a GAST-70. Os PRs [#105](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/105), [#106](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/106), [#107](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/107) e [#108](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/108) integraram a conferência de consentimento, o relógio de teste, o comando do Windows e o guia do celular. O [#109](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/109) acrescentou o procedimento compartilhado do Jira e o [#110](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/110) corrigiu a verificação dos relatórios em Windows e Linux.

O [#111](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/111) revalida a permissão ao preparar movimentos e cobre revogação e paginação. O [#112](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/112) entrou em `1b51084` com a regra de emissor no OFX, a confirmação das opções da planilha e a limpeza do cofre após conferir os lançamentos atuais. Recarregue as abas antigas antes de usar o cofre. Os ensaios usam dados fictícios.

A entrega de GAST-53 (`a43bc74`) e GAST-54 (`ac5a393`) preserva rascunhos de cartão, fatura e parcelas, além de conferir recibos e cancelamentos entre abas. O [ensaio do painel](ENSAIO_PAINEL.md) passou no Edge, com banco descartável. Na validação conjunta passaram 617 testes Java e 624 JavaScript, PMD e a geração do JAR. O PIT registrou 2.632 mutações, com 2.386 detectadas, 188 sobreviventes, 58 sem cobertura e nenhuma acima do prazo. Para identificar o merge desta entrega, confira o primeiro pai da `main` e os vínculos dessas duas tarefas. Os registros de revisão e CI ficam nas tarefas e no PR.

### Próxima conferência

- Comece pela GAST-3. Confira a [recuperação em destino novo](BACKUP.md), a preservação da base em uso e o método de verificação da integridade.
- Depois siga a GAST-5 no [roteiro de acesso privado](ACESSO_REMOTO.md). Confirme no celular o certificado HTTPS, a entrada de teste, a consulta fictícia e o encerramento da sessão.
- Mantenha ambas em **Testes** até o aceite do titular. Registre só os resultados, sem contas, endereços, credenciais, arquivos ou dados financeiros. A leitura de contas pessoais também não foi validada. A fila e a agenda continuam desativadas.

**Para continuar neste chat**

> Confira a main e o épico GAST-1. Retome a GAST-3 pela existência de uma cópia disponível para restaurar. Peça somente o resultado da próxima etapa, sem solicitar o arquivo. Após o aceite, siga a GAST-5 no telefone. Registre e releia no Jira apenas os resultados confirmados.

## Conferência opcional no Windows em 25/12/2026

A GAST-56 reúne a conferência de consentimento do [PR #105](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/105), integrado em `760f3c7`, o console do [PR #107](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/107) e o atalho de `273a65d`. O empacotador passou a recusar um JAR sem a classe do console. Para conferir o atalho, seguir [o roteiro do Passport](VERIFICAR_PASSPORT.md) sem compartilhar credenciais. A validação de leitura pessoal e os aceites de backup e do telefone continuam pendentes.

A GAST-57 passou no Edge com dados fictícios. A integração `b6a23bb` inclui o relógio de teste do [PR #106](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/106). O ensaio do painel exige o projeto completo e o JAR correspondente. O pacote da GAST-56 recusou entrada redirecionada sem exibir o formulário. Os ensaios locais de criação, reabertura, concorrência e recuperação separada preservaram o diário sintético. A GAST-58 acompanha o roteiro offline do celular.

## Validação da leitura automática e do celular em 24/12/2026

O proprietário pediu continuidade a partir do PR #97 com prioridade para BTG e Rico (XP). As conexões pessoais ainda não estão configuradas. A orientação expressa foi deixar o diagnóstico e os testes prontos, usando agentes para revisão e integrando na `main` após CI aprovada. Nenhum ensaio com dados fictícios comprova a disponibilidade das contas ou o acesso por telefone físico.

O PR #101 acrescenta o diagnóstico do Windows. Extraia o ZIP em uma pasta separada, abra `00-Comece-aqui.html` e rode `Verificar-Celular.cmd`. O diagnóstico não cria o diário, não habilita o acesso privado e não solicita credenciais. O diário e o Tailscale precisam ser configurados pelo titular antes de um teste real. Rico e XP Banking têm conexões distintas. Se a instituição não disponibilizar contas ou cartões com os movimentos correspondentes, não há extrato de gastos a validar por essa via.

O portão em `scripts/verify.ps1` executa também os testes do pacote, as regras do Serve privado e as consultas simuladas do diagnóstico. A parte específica de caminhos do Windows e assinatura simulada roda no Windows. O executor Linux registra essa limitação. Falhas das verificações executadas interrompem o portão.

Para repetir no Windows, na raiz do projeto, sem ligar a Clara ou o Tailscale, execute os comandos abaixo.

```powershell
pwsh -NoProfile -File scripts/local/ClaraTailnet.Tests.ps1
pwsh -NoProfile -File scripts/local/ClaraMobileReadiness.Tests.ps1
python -B scripts/local/test_package_windows.py
```

## Coordenação entre computadores em 25/12/2026

O pedido de manter o Jira em dia nas duas máquinas passou a integrar o [contrato](../AGENTS.md) e o [procedimento de entrega](JIRA.md). Os 79 PRs de #26 a #104 foram conferidos com as integrações da `main` e as execuções da CI. As tarefas GAST-64 a GAST-70 agrupam as evidências por assunto. GAST-56 a GAST-58 acompanham os PRs #105 a #108. Não reescreva o histórico antigo para acrescentar chaves.

Retome pela GAST-55 e confira os merges seguintes no Jira compartilhado. A cópia de trabalho original em `docs/fundacao` tem mudanças próprias. Preserve-as e use uma cópia limpa da `main`. As provas com dados fictícios não substituem as conferências pessoais de GAST-3 e GAST-5.

## Retomar a revisão pelo celular

O proprietário pediu continuidade a partir do PR #90, com prioridade para BTG, Rico, XP e acesso pelo celular. O modo combinado é opcional e usa a rede privada do computador ligado. As credenciais do Passport ficam no PC. Os testes são sintéticos. A compatibilidade de cada conexão depende do que o titular efetivamente habilitou e do que a instituição disponibiliza.

Ao voltar à tela, abrir uma revisão ou preparar o CSV no modo combinado, a Clara verifica a autorização com o servidor do PC. Essa verificação não consulta o banco. A leitura automática continua no login e a cada hora com a tela ativa e a permissão válida. Se faltar rede, use **Verificar conexão** para recuperar as escolhas. Uma revogação, troca de autorização ou expiração encerra a revisão bancária. O CSV que já foi preparado é independente e exige conferência e confirmação para gravar.

O ensaio do painel cobre uma conta fictícia da Rico com 40 movimentos em larguras de 320, 360 e 390 pixels, retorno à tela e encerramento pelo outro dispositivo antes de preparar. Se a aba perder a visibilidade durante a confirmação de troca para o BTG, a Clara mantém a revisão da Rico protegida e conserva as escolhas. Acesso físico pelo celular, Tailscale real e conexão financeira do titular continuam sem verificação.

## Prazo da verificação no GitHub em 23/12/2026

Na [primeira execução do PR #87](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/51411622065/attempts/1), o job foi cancelado aos 35 minutos durante o PIT. Os 559 testes Java já haviam passado. Em duas execuções bem-sucedidas, o tempo entre a primeira e a última linha do log chegou a [33 min 50 s no #85](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/51410589140/job/158853410555) e [33 min 59 s no #86](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/51411017285/job/158854895678).

O limite do job passa de 35 para 45 minutos para acomodar a variação entre execuções. A alteração permite até dez minutos extras de uso do executor quando necessário. O prazo interno de cada mutação, os testes, o PostgreSQL descartável, as verificações dos relatórios e a exigência de CI verde continuam iguais.

## Conferência das conexões em 23/12/2026

O proprietário pediu continuidade do desenvolvimento com commits, publicação dos ramos, revisão de PRs por agentes e integração com CI verde. O PR #82 acrescentou testes de consentimento e cobertura de contas e cartões. No painel, o atalho **Bancos conectados** aparece após a autorização local.

Confira o período e a última atualização de cada instituição. O intervalo de 30 dias segue o calendário de São Paulo e independe do mês escolhido no diário. A atualização do Passport e a consulta pela Clara podem acontecer em momentos diferentes. Quando houver pelo menos 24 horas entre elas, o painel mostra um aviso. Esse critério é um lembrete para comparar com o extrato e não mede se a lista está completa.

Quando houver duas contas ou dois cartões na mesma conexão, cada um recebe uma referência curta derivada de seu identificador interno da Clara. A referência independe da ordem da resposta e pode mudar ao recriar a conexão. Em caso de referências iguais, o painel pede uma conferência no banco antes de liberar a revisão. A revisão também recusa lotes fora do período anunciado. A validação usa registros fictícios. Falta o titular conferir a disponibilidade das conexões reais.

## Leitura automática pelo diário local em 22/12/2026

O proprietário pediu prioridade à integração automática com BTG, Rico e XP, com revisão por agente, PR e integração após a CI verde. A opção de uso pessoal escolhida foi o [Pluggy Passport](https://docs.pluggy.ai/pt/docs/guides/meu-pluggy-personal-use). Cada instituição exige sua própria autorização. O teste do serviço usa conexões fictícias e não comprova a disponibilidade de produtos de uma conta real.

O [serviço de leitura](SERVICO_PASSPORT.md) mantém a permissão local por até duas horas por execução do diário no Windows. A captura de dados e a confirmação de lançamentos são etapas separadas. A demonstração, o acesso remoto comum e o modo de bolso não consultam o Passport.

## Acesso pelo celular e extratos em 22/12/2026

O diário persistente segue no Windows. No telefone, o caminho escolhido foi manter a Clara como aplicativo web instalável. O modo de bolso guarda até 100 anotações por navegador com senha própria enquanto o PC estiver desligado. A consulta do histórico, a prévia e a gravação no diário exigem conexão ao PC. A instalação da tela é opcional e a importação exige confirmação.

| Área | Implementação desta rodada | Como conferir |
| --- | --- | --- |
| Acesso | PRs #45, #48, #49, #52, #55, #59 e #62. Testes do painel, navegação compacta, resumo mensal, acesso HTTPS privado e assistente USB para Android | [Pacote do Windows](PACOTE_WINDOWS.md) e [acesso remoto](ACESSO_REMOTO.md) |
| Extratos | PRs #46, #50, #53, #57, #60, #66, #68, #69, #71, #72 e #74. OFX de conta e cartão, planilhas por mapeamento, alerta de duplicidade e conta opcional para movimentos novos | [Exercício com BTG, Rico e XP](EXEMPLOS_BANCARIOS.md), [opções de leitura](LEITURA_BANCARIA.md) e [atribuição de conta](ESCOLHER_CONTA.md) |
| Consulta | PRs #47, #51, #54, #56, #58 e #61. Demonstração local e consulta opcional de uma aplicação de teste isolada, tipos de conta, prazo de consentimento e revogação | [Consulta de teste no Windows](SANDBOX_WINDOWS.md) |
| Captura | PRs #63 a #65, #67, #70, #73 e #75. Cofre local, tela pública sem dados financeiros, bloqueio, recuperação dos arquivos, cópia e importação verificadas | [Instalar](INSTALAR_CLARA.md), [capturar](CAPTURA.md), [reparar](REPARAR_CAPTURA.md) e [recuperar a cópia](COPIA_COFRE.md) |

Os testes usam dados inventados. A compatibilidade com os arquivos de cada banco depende de cabeçalhos, moeda e formato do extrato. Nenhuma conta real foi consultada. A simulação de um ambiente bancário não inicia sincronização automática. O CSV original de cinco colunas continua aceito.

### Verificação

O ensaio combinado até o PR #68 usou PostgreSQL 17 descartável no Windows, Java 21, Maven, PMD, Node e verificação dos relatórios do PIT. Passaram 532 testes Java e 437 testes JavaScript. O PIT registrou 1.969 mutações detectadas, 131 sobreviventes, 44 sem cobertura e uma com tempo excedido. Esses números são do ensaio intermediário. Cada PR tem seus próprios relatórios no GitHub.

Nos incrementos seguintes, o painel em Edge verificou detecção de movimentos repetidos, vínculos de conta, leitura de texto acentuado, interrupção da rede, retorno ao diário, recuperação de recurso ausente, download e restauração do cofre. A rotina também verifica a recusa da senha incorreta e a preservação dos identificadores. O empacotamento passou em 16 testes, o assistente de sandbox em 34 verificações e o assistente USB em testes com dispositivos simulados.

Antes do uso pessoal, validar no aparelho a instalação, a reconexão e a recuperação de uma cópia fictícia. A validação física, a comparação com layouts efetivamente exportados e uma integração de produção com provedor autorizado continuam pendentes. Não compartilhar credenciais, extratos ou cópias no repositório.

## Diário manual e distribuição para Windows em 21/12/2026

O trabalho partiu da `main` em `07597ea` (PR #25). Os [PRs #26 a #35](https://github.com/thiagojosetj/acompanhamento-de-gastos/pulls?q=is%3Apr+is%3Amerged+base%3Amain+created%3A2026-12-21) entraram na base após revisão e CI. O diário mostra subtotais da seleção, detalhamento por categoria e comparação entre meses. O painel separa faturas com valor desconhecido, destaca limites atingidos e permite escolher o CSV local. Também chegaram a preparação para instalação web, o atalho para o diário, a prévia descartável no Windows e a correção da espera nos testes de gravação.

Os PRs [#36](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/36) e [#37](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/37) ampliam os testes de importação e faturas. Os PRs [#38](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/38) e [#39](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/39) tratam o foco no histórico de metas e a edição de saldo e data sem perder o rascunho. Os PRs [#40](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/40) e [#41](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/41) fornecem os iniciadores do diário persistente e da recuperação em uma pasta nova. Consulte a [montagem do ZIP](PACOTE_WINDOWS.md) para repetir a distribuição.

No Windows com PostgreSQL 17.12 descartável, a combinação até o #37 passou em 516 testes Java, 359 testes JavaScript, PMD, empacotamento e verificação de relatórios. O PIT registrou 1.863 mutações detectadas, 120 sobreviventes, 34 sem cobertura e nenhuma com tempo excedido. Com as alterações de interface até o #39, passaram 366 testes JavaScript e o ensaio isolado do painel no Edge. O exemplo de junho de 2026 confirmou R$ 47,50 de gasto, R$ 200,00 de receita e cinco registros após reimportação. No teste nativo de recuperação, o valor editado reapareceu no original e na cópia. O ensaio recusou senha incorreta, arquivo alterado e tentativa de sobrescrita. Esses números descrevem as combinações locais testadas. Os relatórios de cada PR estão na CI.

O uso validado é local, com dados fictícios. Continuam pendentes a recuperação de uma cópia pessoal pelo titular, o acesso privado em aparelho físico e a validação da instalação pelo navegador. Não houve conexão com banco real, publicação de ambiente, ativação de fila ou alteração da agenda.

## Subtotais da seleção no diário em 21/12/2026

A base desta entrega é a `main` em `07597ea`, com o [PR #25](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/25) integrado. A branch `codex/subtotais-do-diario` mostra quanto somam as compras e despesas e quanto somam as receitas dos lançamentos filtrados. O resumo desaparece ao limpar a seleção, trocar o mês, sair ou aguardar a confirmação de uma operação. A especificação descreve os valores excluídos.

O portão local usou PostgreSQL 17 descartável no próprio computador. O Docker local estava indisponível. O teste de backup em contêiner fica a cargo da CI. Os quatro novos testes falharam na base e passaram com o ajuste. O ensaio do painel no Edge conferiu também os subtotais em uma sessão isolada. Os detalhes do build e das mutações acompanham o commit e o PR.

Continuam pendentes a conferência da restauração pessoal e o acesso pelo celular. A fila e a agenda permanecem desativadas.

## Conferência dos relatórios do portão local em 20/12/2026

O [PR #24](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/24) entrou na `main` em [`0f1684e`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/0f1684e9d635ac82860e1545a19f4c3d1f0e955b). Dois agentes aprovaram `44b809b` e a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50669785142/attempts/1) passou na primeira tentativa. Os pais e a árvore do merge conferiram. Na revalidação da GAST-50, o comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 504 testes Java e 336 JavaScript, sem falhas nem pulos, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. As 407 entradas do JAR excluem a demonstração. Das 2.017 mutações do PIT, 1.852 foram detectadas, 130 sobreviveram e 34 ficaram sem cobertura. Uma mutação excedeu o tempo. O ensaio em duas abas com `python -B scripts/panel/verify.py` passou no Edge, incluindo saída e remoção do banco descartável. A releitura do Jira confirmou a conclusão. A mutação que excedeu o tempo estava em `IdempotentCaptureRepository`. O novo verificador também leu esse resultado separadamente.

A [GAST-51](https://tjprojects.atlassian.net/browse/GAST-51) exige relatórios Java e PIT da própria execução. O portão interrompe a entrega se faltar XML completo, houver contagens incompatíveis ou o verificador não produzir um resumo válido. O resultado separa sobreviventes e estouros de tempo. Um erro do executor de mutações impede a aprovação, inclusive quando o PIT o marca como detectado.

O ensaio isolado simulou comandos com saída zero e falhas nos relatórios. Na versão anterior, o portão aceitou a falta do relatório Java, a falta de PIT, XML truncado e erro do executor. A revisão mostrou também que o leitor aceitava contadores de testes instáveis inválidos e resultados escondidos em campos de texto. Com a correção, os 14 testes Python passaram. No PowerShell, dois cenários válidos passaram e 12 inválidos retornaram código 1. A limpeza foi chamada em todos os casos. A conferência não precisa de acesso externo e não imprime o conteúdo dos relatórios.

Para continuar neste chat, confira na GAST-51 o portão completo, a revisão da ponta por agentes, a CI e a validação do merge. Prossiga com a GAST-53 e a GAST-54. As GAST-3 e GAST-5 aguardam o titular. Deixe a fila e a agenda desativadas.

## Pausa da GAST-51 em 19/12/2026

A [GAST-51](https://tjprojects.atlassian.net/browse/GAST-51) está salva localmente em `codex/conferencia-de-relatorios`. Os onze testes da prévia passaram. O ensaio do verificador aceitou um cenário e recusou dez, com limpeza em todos. A conferência recusou o XML de uma execução sintética com RUN_ERROR. Esta branch parte de `61f8a5f`, merge do [PR #23](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/23), revalidado após a integração. A GAST-49 está concluída. A GAST-51 ainda precisa da validação completa na base de publicação.

Para continuar neste chat, confirme o Git, o Jira e as diferenças com a main. Atualize a base depois das integrações anteriores e valide esta versão antes de abrir o PR. Revise a ponta com agentes, confira a CI e revalide o merge. Mantenha a fila e a agenda desativadas. Os aceites das GAST-3 e GAST-5 seguem com o titular.

## Rascunho na aba que enviou o lançamento em 20/12/2026

A [GAST-50](https://tjprojects.atlassian.net/browse/GAST-50) foi retomada no [PR #24](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/24). A revisão de `592deb2` mostrou que a aba de origem ainda apagava um lançamento redigitado com os mesmos dados quando a outra aba confirmava o recibo. O painel passou a comparar a versão da digitação registrada no envio e no aviso de outra aba. A perda de foco, sozinha, permite limpar um formulário confirmado.

Na versão anterior, cinco dos seis casos novos falharam. No Edge em 320 px, o servidor confirmou uma única criação e as duas abas obtiveram o recibo, mas o texto e o valor sumiram. A verificação anterior com `pwsh -NoProfile -File scripts/verify.ps1` passou em 504 testes Java e 330 JavaScript, sem pulos, com PMD, pacote, 15 verificações de prontidão e três testes de backup sintético. O JAR tinha 407 entradas. Das 2.017 mutações, 1.852 foram detectadas, 131 sobreviveram e 34 ficaram sem cobertura. Nenhuma excedeu o tempo.

Com a correção, os 336 testes JavaScript passaram. Os casos novos cobrem os quatro campos, um segundo aviso e a mudança de foco sem digitação. O ensaio com `python -B scripts/panel/verify.py` confere também se houve um único envio após a recuperação do recibo. Os resultados da validação desta versão acompanham o commit e o PR.

Para continuar neste chat, confira o PR #24, as revisões da ponta publicada, a CI e a revalidação do merge na `main`. Depois siga com a GAST-51, a GAST-53 e a GAST-54, preservando as mudanças de cada branch. A GAST-3 e a GAST-5 aguardam aceite do titular. Mantenha a fila e a agenda desativadas.

## Pausa da GAST-50 em 19/12/2026

A [GAST-50](https://tjprojects.atlassian.net/browse/GAST-50) está salva localmente em `codex/rascunho-de-lancamento`. O [PR #24](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/24) continua em rascunho na ponta publicada `b6173fc`, cuja [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50521906203/attempts/1) passou de primeira. A revisão encontrou perda de texto redigitado após o aviso de outra aba. A correção local distingue digitação de perda de foco. Os dois testes novos reproduziram o erro. Após o ajuste passaram os 330 testes JS, e um revisor confirmou a correção em 26 casos dirigidos. O merge do PR #23 foi revalidado e a GAST-49 está concluída. O comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 504 testes Java e 330 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 407 entradas e exclui a demonstração. Das 2.017 mutações do PIT, 1.852 foram detectadas, 131 sobreviveram, 34 ficaram sem cobertura. Nenhuma mutação excedeu o tempo.

Para continuar neste chat, confirme o Git, o Jira e as diferenças com a main. Confira a validação local e repita o ensaio do painel antes de atualizar o PR #24. Revise a ponta com agentes, confira a CI e revalide o merge. Mantenha a fila e a agenda desativadas. Os aceites das GAST-3 e GAST-5 seguem com o titular.

## Rascunho de lançamento novo em 19/12/2026

O [PR #23](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/23) entrou na `main` em [`61f8a5f`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/61f8a5ffd4f74a48e3be02a2da85c31859110880). Dois agentes revisaram `afb3ee3` e a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50516643452/attempts/1) passou na primeira tentativa. Os dois pais do merge e a árvore conferem com a versão revisada. Confira a validação local do merge e o estado da GAST-49 no Jira.

A [GAST-50](https://tjprojects.atlassian.net/browse/GAST-50) trata de rascunho de lançamento novo. Ao tentar abrir uma linha, o painel conserva o novo lançamento em andamento e oferece “Descartar rascunho”. Um formulário inicial continua permitindo editar diretamente. O botão de descarte aguarda a resolução de uma criação pendente.

A escolha de uma linha apagava o texto e o valor em edição. Os testes incluem um único campo parcial, data apagada, tipo alterado, cancelamento, falha ao atualizar o mês e saída. A revisão reproduziu dois estados incorretos do botão quando outra aba iniciava uma criação ou removia uma chave antes da conferência do recibo local. A repetição de um lançamento com a mesma chave também conserva os valores em edição até a consulta ao recibo. Se a pessoa digita depois do aviso de outra aba, a confirmação da operação daquela aba conserva o que foi digitado, mesmo que o conteúdo seja igual.

O ensaio em 320 px verificou a tentativa de edição com os quatro campos de criação alterados, o descarte e o cancelamento da edição seguinte. A quantidade de lançamentos e o total do mês permaneceram iguais. Os testes JS distinguem a digitação posterior ao aviso de outra aba de uma simples perda de foco. O tempo excedido no PIT ocorreu no construtor de `ManualInvoiceController` e foi contado separadamente.

O comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 504 testes Java e 328 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 407 entradas e exclui a demonstração. Das 2.017 mutações do PIT, 1.851 foram detectadas, 131 sobreviveram, 34 ficaram sem cobertura. Uma mutação excedeu o tempo.

O comando `python scripts/panel/verify.py` passou no Edge com PostgreSQL descartável, saída confirmada e remoção do banco.

Para continuar neste chat, confira a GAST-50 e a branch `codex/rascunho-de-lancamento`. Antes de integrar, confirme a revisão por agentes e a CI da ponta do PR. Confira os relatórios Java e PIT do portão na GAST-51. A GAST-3 e a GAST-5 seguem em Testes até o aceite do titular. Preserve a cópia divergente e mantenha a fila e a agenda desativadas.

## Edição de lançamentos após perda da resposta em 19/12/2026

O [PR #22](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/22) entrou na `main` em [`acba01e`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/acba01e41431f33fc76898a7bffce0342df8c1eb). Dois agentes revisaram `a8857c9` e a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50513849224/attempts/1) passou na primeira tentativa. Os dois pais do merge e a árvore conferem com a versão revisada. Confira a validação local do merge e o estado da GAST-48 no Jira.

A [GAST-49](https://tjprojects.atlassian.net/browse/GAST-49) trata de edição de lançamentos após perda da resposta. O diário associa a confirmação à edição enviada. Se a pessoa continuou digitando, mantém os campos e usa a revisão produzida por aquela gravação. Se o formulário não mudou, o painel volta ao modo de criação. A pessoa pode encerrar uma edição explicitamente e o recibo tardio não substitui a próxima.

O painel podia usar uma revisão antiga, aceitar a mais recente de outra aba ou perder o texto de uma edição não concluída. Os testes cobrem campo incompleto, espaços, centavos, cancelamento e alteração simultânea. Na revisão, um recibo de criação em outra aba também limpou uma edição com os mesmos dados. A conferência da criação agora respeita a edição ativa, inclusive depois de obter a trava. Ao repetir o envio da mesma edição, o painel usa o formulário da primeira tentativa para preservar o espaço e os centavos em edição. Se a edição foi reaberta, a confirmação acompanha a nova tentativa.

O comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 504 testes Java e 304 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 407 entradas e exclui a demonstração. Das 2.017 mutações do PIT, 1.852 foram detectadas, 131 sobreviveram, 34 ficaram sem cobertura. Nenhuma mutação excedeu o tempo.

O comando `python scripts/panel/verify.py` passou no Edge com PostgreSQL descartável, saída confirmada e remoção do banco.

Para continuar neste chat, confira a GAST-49 e a branch `codex/recibo-de-edicao-do-lancamento`. Antes de integrar, confirme a revisão por agentes e a CI da ponta do PR. Valide o descarte explícito de um lançamento novo na GAST-50. A GAST-3 e a GAST-5 seguem em Testes até o aceite do titular. Preserve a cópia divergente e mantenha a fila e a agenda desativadas.

## Categoria seguinte após recuperação por recibo em 19/12/2026

O [PR #21](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/21) da GAST-52 entrou na `main` em [`2e2941c`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/2e2941c4f77f03143a3ab0c8401808ded93ae49e). A [primeira execução](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50375144080/attempts/1) gravou o cache do Maven e a [segunda](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50375144080/attempts/2) o restaurou.

O [PR #20](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/20) entrou na `main` em [`cf40733`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/cf4073397cad260d808c7b29579ceec0cc4dded3). Dois agentes revisaram `37a98bc` e a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50500597088/attempts/1) passou na primeira tentativa. Os dois pais do merge e a árvore conferem com a versão revisada. A atualização do PR #20 incorporou a configuração da GAST-52 sem alterar o diff das parcelas. A validação local do merge passou e a GAST-47 foi concluída no Jira.

A [GAST-48](https://tjprojects.atlassian.net/browse/GAST-48) trata de categoria seguinte após recuperação por recibo. A confirmação direta ou por recibo passa a considerar o nome como foi digitado e a categoria principal escolhida. É possível enviar o próximo rascunho explicitamente. O formulário bloqueia o reenvio do mesmo par cadastrado. Uma recusa do servidor por nome repetido sob outra categoria permite corrigir os dados após atualizar o mês.

Uma confirmação por recibo bloqueava também o rascunho seguinte. Quatro testes reproduziram o segundo envio idêntico ou a perda de um espaço digitado. Outro caso de revisão reproduziu a perda do espaço ao retomar uma reserva sem recibo. A repetição conserva os campos da primeira tentativa, e o catálogo atualizado permite cadastrar de novo uma categoria que foi excluída. A revisão do PR mostrou que manter a tentativa original em outras operações podia deixar uma meta reaberta com a revisão antiga. A regra agora se limita à criação de categorias. O teste confirma as revisões 7, 7 e 8 da meta.

Em uma validação anterior, o PIT local perdeu a conexão com um processo. O XML registrou uma mutação com `RUN_ERROR` e nenhum teste executado para ela. Descartei essa execução e conferi os relatórios das validações seguintes. O resultado abaixo corresponde à correção da revisão do PR.

O comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 504 testes Java e 292 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 407 entradas e exclui a demonstração. Das 2.017 mutações do PIT, 1.852 foram detectadas, 131 sobreviveram, 34 ficaram sem cobertura. Nenhuma mutação excedeu o tempo.

O comando `python scripts/panel/verify.py` passou no Edge com PostgreSQL descartável, saída confirmada e remoção do banco.

Para continuar neste chat, confira a GAST-48 e a branch `codex/recibo-de-categoria`. Antes de integrar, confirme a revisão por agentes e a CI da ponta do PR. Confira o recibo de edição de lançamento na GAST-49. A GAST-3 e a GAST-5 seguem em Testes até o aceite do titular. Preserve a cópia divergente e mantenha a fila e a agenda desativadas.

## Compras livres para parcelas em 18/12/2026

O [PR #19](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/19) entrou na `main` em [`698277f`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/698277f3928b4e915b0f7109093717c44027e082). Dois agentes revisaram `6323f9d` e a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50343144353) passou. Os dois pais do merge conferem e a árvore é idêntica à da versão revisada. A GAST-46 foi concluída no Jira.

A [GAST-47](https://tjprojects.atlassian.net/browse/GAST-47) usa os vínculos de todos os planos para oferecer apenas compras de cartão livres com o valor exato da parcela. Sem opções, a lista explica o motivo e o botão fica desativado. A compra volta a aparecer após a desvinculação confirmada. A operação incerta mantém o aviso e a possibilidade de recuperação.

Os cinco novos casos falharam antes da correção. Conferem vínculos em outra parcela ou plano, compras de igual valor, revisão, ausência de opções, desvinculação, dados incompletos e repetição com a mesma chave. O navegador vincula uma compra fictícia à segunda parcela e confirma que ela só volta à primeira depois de desfazer o vínculo. O gasto realizado permanece igual. As repetições isoladas deram o mesmo resultado da base para os dois casos que excederam o tempo. A mutação em `CategoryController.assign` foi detectada e a de `SyntheticBoundBatch` na linha 73 sobreviveu. Na repetição desta última classe, outra condição em `incomplete` excedeu o tempo. Ela foi detectada no portão completo. As contagens das execuções são independentes. O comando `python scripts/panel/verify.py` passou com Edge e PostgreSQL descartável. O ensaio confirmou a saída e a remoção do banco local.

O comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 504 testes Java e 276 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 407 entradas e exclui a demonstração. Das 2.017 mutações do PIT, 1.851 foram detectadas, 130 sobreviveram, 34 ficaram sem cobertura. 2 mutações excederam o tempo.

Para continuar neste chat, confira a GAST-47 e a branch `codex/compras-livres-por-parcela`. Verifique a revisão por agentes e a CI da ponta do PR antes de integrar na `main`. Depois, valide a criação de outra categoria após recuperação por recibo na GAST-48. GAST-3 e GAST-5 seguem em Testes até o aceite do titular. Preserve a cópia divergente e mantenha a fila e a agenda desativadas.

## Confirmação de metas em 18/12/2026

O [PR #18](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/18) entrou na `main` em [`1623ce9`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/1623ce9e1bdec3183dafddac9a7ba6e59877d10c). Dois agentes revisaram `f2d856b` e a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50331002534) passou. Os dois pais do merge conferem e a árvore é idêntica à da versão revisada. A GAST-45 foi concluída no Jira.

A [GAST-46](https://tjprojects.atlassian.net/browse/GAST-46) preserva os campos digitados entre o envio e a confirmação de uma meta. A edição usa a revisão confirmada mesmo acima do limite inteiro exato do JavaScript. A lista pode conter alterações mais recentes de outra aba e não autoriza sobrescrevê-las. O rascunho e a tentativa ficam apenas em memória. O armazenamento do navegador continua com a chave de recuperação existente.

Cinco casos falharam na primeira execução. Dois outros casos reproduziram a perda de uma data ainda incompleta. Mais quatro verificaram a perda de texto que ainda representava o mesmo nome ou valor. Os 17 testes iniciais verificam edição continuada, campo incompleto, criação seguinte, recibo aplicado ou cancelado, conflito entre abas, cancelamento incerto e saída. O navegador atrasa uma confirmação, envia outra edição ao servidor e simula uma recusa seguida de cancelamento confirmado.

Na revisão do [PR #19](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/19), uma segunda operação em outra aba podia ocultar o recibo desta aba. Sair do campo após alterar apenas a formatação também podia permitir uma criação repetida. Cinco dos sete casos de revisão falharam em `3538e82`. O painel agora confere primeiro a pendência compartilhada e depois o recibo local que ainda falta. O envio também compara os dados com a última criação confirmada nesta sessão. Mais dois testes cobrem a indisponibilidade temporária do recibo seguida de confirmação ou cancelamento. Em 320 px, o Edge manteve uma única meta após a alteração de `45,00` para `45,0`.

O comando `python scripts/panel/verify.py` passou novamente com Edge e PostgreSQL descartável. O ensaio confirmou a saída e a remoção do banco.

O comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 504 testes Java e 271 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 407 entradas e exclui a demonstração. Das 2.017 mutações do PIT, 1.852 foram detectadas, 131 sobreviveram, 34 ficaram sem cobertura. Nenhuma mutação excedeu o tempo.

O [PR #19](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/19) entrou na `main` em [`698277f`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/698277f3928b4e915b0f7109093717c44027e082) após a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50343144353) e duas revisões de `6323f9d`. Os dois pais do merge e a árvore foram conferidos. A GAST-46 foi concluída no Jira.

## Estabilidade da CI dos PRs em 18/12/2026

A [GAST-52](https://tjprojects.atlassian.net/browse/GAST-52) investigou as 25 execuções concluídas até o [PR #20](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/20). Dessas, 23 passaram na primeira tentativa. Em 05/12 no [PR #2](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/47524867119/attempts/1) e em 18/12 no [PR #18](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50331002534/attempts/1), o Maven Central devolveu HTTP 429 ao resolver `spring-boot-starter-parent:3.5.16`, antes dos testes. Ambas passaram na segunda tentativa sem mudança de commit.

O [workflow](../.github/workflows/ci.yml) mantém o gatilho de PR para `main` e `docs/fundacao`, a permissão de leitura e as validações do projeto. O cache do `setup-java` usa o POM e a configuração de repositórios. Com cache vazio, o [perfil da CI](../.github/maven-settings.xml) prioriza a cópia pública do Maven Central mantida pelo Google para dependências e plugins, com o Central como segunda fonte e verificação estrita dos checksums. A maior duração observada foi de 27 min 57 s. O limite do job passou de 30 para 35 minutos para acomodar a verificação adicional.

O Maven reproduziu a falha com um POM fictício e HTTP 429 local. Após a mudança, os cinco testes de `python -B scripts/ci/test_maven.py -v` passaram. Cobrem repositório vazio e reuso local, arquivo ausente na primeira fonte, HTTP 429 nessa fonte, ausência nas duas e checksum incorreto. O actionlint 1.7.12 aprovou o workflow.

Os 938 arquivos obtidos da cópia pública coincidiram por SHA-256 com os arquivos locais de mesma versão que o Maven havia baixado do Central. A conferência de relatórios do workflow aceitou a amostra válida e recusou sete amostras inválidas.

O comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 504 testes Java e 271 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 407 entradas e exclui a demonstração. Das 2.017 mutações do PIT, 1.852 foram detectadas, 131 sobreviveram, 34 ficaram sem cobertura. Nenhuma mutação excedeu o tempo.

A repetição completa com o Maven em modo offline (`-o`) reutilizou o repositório isolado. O log registrou zero downloads. Os totais dos testes e o resultado individual das 2.017 mutações coincidiram com a execução anterior.

Para continuar neste chat, confira a GAST-52 e a branch `codex/ci-dependencias-maven`. Confirme a CI, a gravação e a restauração do cache e a revisão do PR pelos agentes antes do merge. A [CI de `912cf22`](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50355212783) passou na primeira tentativa. Confira a base e o estado do PR #20 antes de retomar as funcionalidades. GAST-3 e GAST-5 seguem em Testes até o aceite do titular. Preserve a cópia divergente e mantenha fila e agenda desativadas.

## Rascunhos de recorrências em 18/12/2026

O [PR #17](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/17) entrou na `main` em [`a4ca7c5`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/a4ca7c52c1f857c57cc8bcf05b2fe120d9ed3e50). Dois agentes revisaram `7af2c08` e a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50314273238) passou. Os dois pais do merge conferem e a árvore é idêntica à da versão revisada. A GAST-44 foi concluída no Jira.

A [GAST-45](https://tjprojects.atlassian.net/browse/GAST-45) mantém os campos de uma recorrência nova quando se tenta editar, ativar ou desativar outra. O botão “Descartar rascunho” limpa os campos por escolha explícita. Ao editar uma regra existente, o botão passa a se chamar “Cancelar edição”. Uma tentativa de criação incerta continua protegida até confirmação.

Onze casos falharam antes da alteração. Os 12 testes iniciais cobrem os seis campos, inclusive valores parciais, mudanças de estado da regra, descarte, cancelamento e saída. Em 320 px, o ensaio cria uma regra, protege o rascunho da próxima, desativa e reativa a primeira e confere todos os campos antes do descarte.

Na revisão do [PR #18](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/18), os dois agentes identificaram um mês final incompleto que a confirmação tardia poderia apagar. Um teste adicional reproduziu a limpeza indevida em `3271791`. O formulário agora distingue mês incompleto de mês vazio e mantém o rascunho. A verificação usa o estado de entrada inválida do controle simulado no Node. Dois testes adicionais reproduziram o descarte de texto que ainda representava o mesmo valor, seja um espaço no fim do nome ou uma casa decimal em edição. A confirmação tardia verifica os campos originais antes de limpá-los.

O comando `python scripts/panel/verify.py` foi repetido na versão corrigida com Edge e PostgreSQL descartável. O ensaio confirmou a saída e a remoção do banco.

O comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 504 testes Java e 245 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 407 entradas e exclui a demonstração. Das 2.017 mutações do PIT, 1.852 foram detectadas, 130 sobreviveram, 34 ficaram sem cobertura. Uma mutação excedeu o tempo.

A mutação que excedeu o tempo alterava o limite de 50 mil movimentos em `MeuPluggySyntheticClient.transactions`. Na repetição isolada das 127 mutações da classe, ela sobreviveu, como na base do PR. A contagem conjunta de contas e movimentos já interrompe a leitura após 10 mil itens. Os totais da execução completa foram preservados.

Para continuar neste chat, confira a GAST-45 e a branch `codex/rascunhos-de-recorrencias`. Verifique a revisão por agentes e a CI da ponta do PR antes de integrar na `main`. Depois, confira a revisão usada ao continuar editando uma meta na GAST-46. GAST-3 e GAST-5 seguem em Testes até o aceite do titular. Preserve a cópia divergente e mantenha a fila e a agenda desativadas.

## Leitura de respostas locais em 18/12/2026

O [PR #16](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/16) entrou na `main` em [`c46b693`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/c46b6932978eb595c5496c2e968c5d6287d677ab). Dois agentes revisaram `ecdfc12` e a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50305341605) passou. Os dois pais do merge conferem e a árvore é idêntica à da versão revisada. A GAST-43 foi concluída no Jira.

A [GAST-44](https://tjprojects.atlassian.net/browse/GAST-44) substitui duas cópias do leitor de respostas por `BoundedResponseBody`. O leitor aceita exatamente 1 MiB, cancela a leitura do primeiro bloco que ultrapassaria o limite e ignora dados tardios após o encerramento. A nova assinatura é cancelada se já existir outra. O cliente de sandbox e o ensaio sintético continuam isolados do diário e sem conexões externas durante os testes.

Quatro dos sete casos iniciais falharam antes da correção. Com a mudança, os oito testes em memória do leitor e os 38 testes locais dos dois clientes passaram. O comando foi `mvn -o -B -f backend/pom.xml -Dtest=BoundedResponseBodyTest,PluggySandboxClientTest,MeuPluggySyntheticClientTest test`. O ensaio não comprova integração com o provedor. Os testes em memória detectaram as 12 mutações do novo leitor. Na GAST-43, os dois leitores anteriores tinham 16 mutações, incluindo duas que excederam o tempo. O novo relatório completo não registrou tempos excedidos.

O comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 504 testes Java e 230 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 407 entradas e exclui a demonstração. Das 2.017 mutações do PIT, 1.852 foram detectadas, 131 sobreviveram, 34 ficaram sem cobertura e 0 excederam o tempo.

Para continuar neste chat, confira a GAST-44 e a branch `codex/leitura-respostas-sinteticas`. Verifique a revisão por agentes e a CI da ponta do PR antes de integrar na `main`. Em seguida, valide a preservação de rascunhos de recorrências na GAST-45. GAST-3 e GAST-5 seguem em Testes até o aceite do titular. Preserve a cópia divergente e mantenha a fila e a agenda desativadas.

## Operações JSON de contas e categorias em 18/12/2026

O [PR #15](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/15) entrou na `main` em [`494ef04`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/494ef044ce5c58e650cf233d4221a60f84935045). Dois agentes revisaram `c406462` e a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50219021677) passou. Os dois pais do merge conferem e a árvore é idêntica à da versão revisada. A GAST-42 foi concluída no Jira.

A [GAST-43](https://tjprojects.atlassian.net/browse/GAST-43) verifica as operações JSON de contas e categorias. Os 22 casos de `LedgerOperationJsonTest` passaram com `mvn -B -f backend/pom.xml -Dtest=LedgerOperationJsonTest test`. Usam texto fictício com acento e serviços simulados. Conferem 4.096 e 4.097 bytes, inclusive sem tamanho declarado, os limites de saldo, ano e nome, a revisão da exclusão de categoria e a consulta da reserva.

Em uma cópia temporária, oito alterações intencionais provocaram as oito falhas previstas. A cópia foi descartada. O código de produção permaneceu intacto. No comparativo com a GAST-42, as detecções de `AccountOperationController` e `CategoryOperationController` passaram de 86 para 99 entre 99 mutações. O novo teste detectou 62 delas. Os dois tempos excedidos do relatório completo ocorreram no leitor de resposta do cliente de sandbox.

O comando `pwsh -NoProfile -File scripts/verify.ps1` passou com 496 testes Java e 230 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 408 entradas e exclui a demonstração. Das 2.021 mutações do PIT, 1.848 foram detectadas, 136 sobreviveram, 35 ficaram sem cobertura e 2 excederam o tempo.

Para continuar neste chat, confira o Git e a GAST-43 no Jira. Verifique a revisão por agentes, a CI e o merge de `codex/testes-de-operacoes-json` na `main`. Investigue os dois tempos excedidos com respostas fictícias, sem conexões externas. GAST-3 e GAST-5 continuam em Testes até o aceite do titular. Preserve a cópia divergente e mantenha a fila e a agenda desativadas.

## Limites de contas e categorias em 18/12/2026

O [PR #14](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/14) entrou na `main` em [`a9dd530`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/a9dd530cfbe9d6bedbdf6e3bdf1cd879373231cc). Três agentes revisaram `c82eb42` e a [CI](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50210401478) passou. Os pais do merge conferem e a árvore é idêntica à da versão revisada. No Jira, as tarefas GAST-24 a GAST-41 estão concluídas.

A [GAST-42](https://tjprojects.atlassian.net/browse/GAST-42) cobre os limites de entrada das contas e categorias. Os testes verificam nomes de 80 e 81 caracteres, espaços externos, nomes ausentes ou em branco e a renomeação de uma categoria inexistente. Para o saldo manual, conferem os dois extremos de valor, as datas de 0001 a 9998 e os valores imediatamente fora desses limites.

Uma implementação de teste registra os argumentos que os controladores enviam ao JDBC. As entradas inválidas devem ser rejeitadas antes de qualquer gravação. Os testes de integração continuam responsáveis pela confirmação no PostgreSQL.

Os 19 casos de `LedgerInputBoundaryTest` passaram com `mvn -B -f backend/pom.xml -Dtest=LedgerInputBoundaryTest test`. Em uma cópia temporária, mudei as seis comparações para rejeitar as extremidades válidas. Exatamente seis testes acusaram a regressão, dois para os nomes, dois para o saldo e dois para o ano. A cópia foi descartada e o código de produção permaneceu intacto.

No comparativo com `a9dd530`, as 35 mutações de `CategoryController.validName`, `CategoryController.rename`, `AccountController.validate` e `AccountController.updateBalance` foram detectadas. Antes, 24 eram detectadas, seis sobreviviam e cinco excediam o tempo. A classe nova detectou 33 das 35 nesta execução. A comparação se restringe a esses métodos.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 474 testes Java e 230 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 408 entradas e exclui a demonstração. Das 2.021 mutações do PIT, 1.835 foram detectadas, 144 sobreviveram, 40 ficaram sem cobertura e 2 excederam o tempo.

Para continuar neste chat, confira o estado de `codex/testes-de-categorias` na `main` e a GAST-42 no Jira. Prossiga com os testes de entrada JSON da GAST-43 em `codex/testes-de-operacoes-json`. Confira o resultado local, a revisão por agentes e a CI de cada PR antes de integrar. Preserve a cópia principal e não ative a fila nem a agenda. GAST-3 e GAST-5 permanecem em Testes até o aceite do titular.

## Conferência do painel e do guia em 17/12/2026

A revisão do PR encontrou dois problemas. A tela agora volta a consultar o mês quando o servidor rejeita a alteração de um limite e confirma o cancelamento. Se o resultado ainda for incerto, o painel mantém os valores ocultos até a recuperação da operação. O link “Conferir cálculo” ganhou contorno branco ao receber foco sobre o cartão escuro. Os dois testes de regressão falharam antes das correções e passaram depois.

Na [GAST-35](https://tjprojects.atlassian.net/browse/GAST-35), o [README](../README.md) explica como iniciar o diário e reproduzir um mês com cinco lançamentos fictícios. A orientação de uso local, a arquitetura e o roteiro identificam o que está disponível e o que ainda exige preparação externa.

Na [GAST-40](https://tjprojects.atlassian.net/browse/GAST-40), o [ensaio no navegador](ENSAIO_PAINEL.md) usa uma aplicação em loopback, um perfil temporário e um PostgreSQL 17 descartável. Verifica a atribuição por conta, a navegação pelo teclado, os filtros, o mês com estorno líquido, os limites e a edição de um CSV durante a gravação. O exemplo vem diretamente do README. Esse ensaio é opcional e fica fora da distribuição de produção.

O ensaio `python scripts/panel/verify.py` passou com Edge e o JAR local. O guia reproduziu os totais de cinco lançamentos fictícios. O teste cobriu os dois resultados de cancelamento e o foco por teclado. Uma execução separada com interrupção simulada após o login retornou erro e removeu o banco descartável. A conferência dos documentos validou 32 referências internas. O comparativo com o PR #13 mostra quatro novos limites de tempo em `CategoryController.validName`. As classes Java de produção não foram alteradas. As 37 mutações das linhas Java ajustadas no PR #12 continuaram detectadas.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 455 testes Java e 230 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 408 entradas e exclui a demonstração. Das 2.021 mutações do PIT, 1.824 foram detectadas, 150 sobreviveram, 40 ficaram sem cobertura e 7 excederam o tempo.

Para continuar neste chat, confira o estado do [PR #14](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/14) e a `main` antes de avançar. Se o PR estiver aberto, conclua a revisão por agentes, a CI e a integração da ponta conferida. Releia as tarefas do épico GAST-1 no Jira. Mantenha GAST-3 e GAST-5 em Testes até o aceite do titular. Preserve a cópia divergente, a fila e a agenda desativadas.

## CSV, orçamentos e composição dos gastos em 17/12/2026

O [PR #13](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/13) entrou na `main` em [`088c69c`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/088c69cb4e9f40cf19ac68f3e44da81b6b966ce7). Duas revisões independentes e o [portão hospedado](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50199253143) passaram. Os pais do merge conferem e a árvore é idêntica à da ponta revisada `e130300`.

A [GAST-31](https://tjprojects.atlassian.net/browse/GAST-31) associa a confirmação ao lote da prévia e preserva um novo texto digitado enquanto a gravação anterior está em andamento. Uma resposta atrasada não habilita a prévia antiga. Reimportar com o mesmo identificador distingue repetição e conflito.

A [GAST-33](https://tjprojects.atlassian.net/browse/GAST-33) separa as categorias acima do limite, no limite, abaixo dele ou sem limite. Um limite de zero é uma escolha explícita. Cada categoria considera seus próprios lançamentos.

A [GAST-34](https://tjprojects.atlassian.net/browse/GAST-34) detalha o gasto do mês em despesas, compras com cartão e estornos. O cálculo usa centavos inteiros e independe dos filtros do diário. A tela avisa quando os valores não permitem conferir o total.

A [GAST-41](https://tjprojects.atlassian.net/browse/GAST-41) torna o foco do mês visível, reserva espaço para o calendário e aumenta o contraste dos textos auxiliares. O ensaio de teclado no Edge verificou sete larguras, de 320 a 1.360 px. É uma verificação parcial de acessibilidade.

O ensaio no Edge com o JAR de produção, PostgreSQL 17 descartável e dados fictícios verificou os filtros de orçamento, a composição em dois meses e a edição do CSV durante a gravação do lote anterior. Houve duas confirmações explícitas, uma por lote. O ensaio detectou repetição e conflito e conferiu o exemplo de cinco registros do guia. O total foi R$ 47,50 de despesas e compras com cartão e R$ 200,00 de receita. A sessão foi encerrada e o banco removido.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 455 testes Java e 228 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 408 entradas e exclui a demonstração. Das 2.021 mutações do PIT, 1.828 foram detectadas, 150 sobreviveram, 40 ficaram sem cobertura e 3 excederam o tempo.

## Navegação, faturas e evolução do diário em 17/12/2026

O [PR #12](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/12) entrou na `main` em [`54774f5`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/54774f51984bd5da5eb4243f3b389fdd8f22ce59). Duas revisões independentes e o [portão hospedado](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50193935619) passaram. Os pais do merge conferem e a árvore é idêntica à da ponta revisada `42558cf`.

A [GAST-27](https://tjprojects.atlassian.net/browse/GAST-27) adiciona atalhos de teclado e navegação por seções. O painel mostra quantas contas e carteiras têm saldo informado e lembra que cada saldo tem data própria.

A [GAST-29](https://tjprojects.atlassian.net/browse/GAST-29) mostra a quantidade de faturas, o primeiro vencimento e quantos totais ainda são desconhecidos. O teste com dois cartões e o mesmo vencimento verifica que compras e pagamentos aparecem apenas na fatura vinculada.

A [GAST-28](https://tjprojects.atlassian.net/browse/GAST-28) permite comparar 3, 6 ou 12 meses e escolher um intervalo de até 12 meses. Os totais e as barras usam centavos inteiros. A apresentação distingue meses sem registros, resultado zero e estornos que superam as despesas.

A [GAST-30](https://tjprojects.atlassian.net/browse/GAST-30) retira valores antigos enquanto a referência é editada. Consultas atrasadas não substituem o mês escolhido. O painel também permite voltar ao mês atual e repetir a consulta.

O teste de faturas distintas detectou as duas mutações que tinham sobrevivido na consulta de itens e pagamentos do PR #12. O ensaio no Edge com o JAR de produção e PostgreSQL 17 descartável verificou a troca de ano com resposta atrasada, o estorno de outro mês e a evolução de três meses com um intervalo sem dados. Também conferiu o resumo, os filtros e a limpeza ao sair. O banco foi removido.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 451 testes Java e 190 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 408 entradas e exclui a demonstração. Das 2.021 mutações do PIT, 1.819 foram detectadas, 158 sobreviveram, 41 ficaram sem cobertura e 3 excederam o tempo.

## Datas civis e prova do limite de tempo do backup em 17/12/2026

O [PR #11](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/11) entrou na `main` em [`dd1157b`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/dd1157bd021aab2546f9ca449e8eac8ead8d35f8). Duas revisões independentes e o [portão hospedado](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50188101604) passaram. Os pais do merge conferem e a árvore é idêntica à da ponta revisada `6e96838`.

A [GAST-32](https://tjprojects.atlassian.net/browse/GAST-32) valida o último mês das parcelas antes de calcular a data e mantém a data civil da compra vinculada. Os testes cobrem valores, meses extremos, vínculo e desvínculo sob concorrência e os limites inclusivos da recorrência.

A [GAST-38](https://tjprojects.atlassian.net/browse/GAST-38) e a [GAST-39](https://tjprojects.atlassian.net/browse/GAST-39) preservam as datas de lançamentos manuais, importações, estornos, transferências, saldos e faturas. A leitura e a gravação das colunas de data usam `LocalDate`. Não houve migração nem modificação de registros anteriores. Se uma data antiga tiver sido deslocada, é preciso conferir a origem antes de alterá-la.

Em bancos descartáveis, os seis casos do diário falharam antes da correção no fuso de Kiritimati e passaram depois em duas JVMs, com os fusos de Kiritimati e São Paulo. As quatro regressões de saldos e faturas falharam antes e passaram entre 32 testes dirigidos. Os testes de parcelas e recorrências passaram em 17 verificações dirigidas.

Na [GAST-37](https://tjprojects.atlassian.net/browse/GAST-37), a prova do prazo de backup separa a confirmação de prontidão do processo e os avisos da JVM. Três controles negativos confirmaram a recusa de sinais inválidos. A ferramenta de backup e seus prazos permanecem iguais. O aceite da restauração pessoal continua pendente na GAST-3.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 450 testes Java e 164 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 408 entradas e exclui a demonstração. Das 2.021 mutações do PIT, 1.817 foram detectadas, 160 sobreviveram, 41 ficaram sem cobertura e 3 excederam o tempo. O PIT detectou 35 das 37 mutações nas linhas Java modificadas. As duas sobreviventes deixam passar todos os itens ou pagamentos da consulta de faturas do mesmo titular. A GAST-29 inclui uma prova com duas faturas do mesmo mês para verificar essa separação.

## Revisão dos filtros e do resumo mensal em 17/12/2026

A revisão do [PR #11](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/11) mostrou que dois caminhos de subcategoria com barras podiam ter o mesmo texto. Na [GAST-25](https://tjprojects.atlassian.net/browse/GAST-25), a tela passou a delimitar os nomes nesses casos. Os seletores de cada lançamento também aguardam a lista atual de contas ou categorias. A prova no Edge com 360 px e o JAR de produção em loopback confirmou os rótulos distintos e o bloqueio das atribuições durante uma resposta atrasada. O PostgreSQL de teste foi removido.

Na [GAST-36](https://tjprojects.atlassian.net/browse/GAST-36), a representação textual do resumo e de seus itens omite os dados do diário. O teste cobre sete tipos e verifica que o JSON usado pelo painel preserva os campos funcionais.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 434 testes Java e 164 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 408 entradas e exclui a demonstração. Das 2.022 mutações do PIT, 1.797 foram detectadas, 180 sobreviveram, 42 ficaram sem cobertura e 3 excederam o tempo. O PIT detectou as 23 mutações nas linhas Java alteradas pelo PR, inclusive as três representações que antes estavam sem cobertura.

## Filtros do diário e gastos por conta em 17/12/2026

O [PR #10](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/10) entrou na `main` em [`c50821c`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/c50821c1bccf67d1871ed3e36a514264399f0d90). Duas revisões independentes e o [portão hospedado](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/50176001322) passaram. Os pais do merge conferem e a árvore é idêntica à da ponta revisada `a3be053`. A base padrão no GitHub continua `docs/fundacao`. Os PRs desta rodada têm `main` como destino. A fila e a agenda permanecem desligadas.

Na [GAST-25](https://tjprojects.atlassian.net/browse/GAST-25), a busca do mês passou a combinar a descrição, o tipo, a conta e a categoria. A pesquisa ignora acentos e diferenças de maiúsculas. A lista permite procurar itens sem vínculo e limpar os filtros. O total se refere ao mês inteiro. A escolha é descartada na troca de mês e de sessão.

Na [GAST-26](https://tjprojects.atlassian.net/browse/GAST-26), a mesma consulta passou a informar o gasto líquido por conta ou carteira, inclusive o grupo sem conta. O cálculo considera a conta da compra ou despesa original ao lançar um estorno, inclusive em outro mês. A tela confere a soma em centavos e preserva a distinção entre compensação exata e ausência de eventos. Consulte as [regras de cálculo](DATABASE.md#gastos-líquidos-por-conta-e-carteira) e a [especificação](PRODUCT_SPEC.md#filtros-mensais-do-diário).

Conferi os filtros isolados em 160 testes JavaScript. O ensaio da combinação com o JAR de produção, PostgreSQL 17 descartável e Edge em 360 px verificou as quatro opções de filtragem, os totais, a separação entre dois usuários fictícios, a virada do ano, o estorno na conta de origem e a limpeza ao sair. O banco foi removido.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 433 testes Java e 162 JavaScript, sem falhas nem testes pulados, 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 408 entradas e exclui a demonstração. Das 2.018 mutações do PIT, 1.790 foram detectadas, 177 sobreviveram, 45 ficaram sem cobertura e 6 excederam o tempo. Nas linhas Java alteradas, o PIT detectou 16 das 19 mutações. As três sem cobertura estão nas representações textuais de `AccountExpense`, `AccountLabel` e `Refund`. Nenhuma das seis que excederam o tempo está nessas linhas.

## Integração na main em 17/12/2026

Na [GAST-24](https://tjprojects.atlassian.net/browse/GAST-24), a `main` começou em [`b563bea`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/b563bea0f322980e33f6f1222c4f36f487dbc8cb), merge do [PR #9](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/9) em `docs/fundacao`. A árvore é idêntica à de `4f358ce`. A cópia local divergente foi preservada. A branch `codex/ci-main` inclui a nova base no filtro de PRs da [CI](../.github/workflows/ci.yml). Conferir o check hospedado e os pais e a árvore do merge antes de iniciar os próximos PRs sobre a nova base.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 428 testes Java e 156 JavaScript, sem falhas nem testes pulados, mais 15 verificações de prontidão e três testes de backup sintético. PMD e build passaram. O JAR tem 407 entradas e exclui o ensaio de revisão. Das 2.004 mutações do PIT, 1.778 foram detectadas, 180 sobreviveram, 43 ficaram sem cobertura e três excederam o tempo. A única alteração no workflow é a lista de bases de PR.

As únicas validações anteriores ainda em Testes são a restauração em destino novo (GAST-3) e o HTTPS privado no celular (GAST-5). Ambas dependem do titular. O [fluxo manual](COORDENACAO.md#desenvolvimento-manual-autorizado-nesta-sessão) permite continuar os demais incrementos com dados fictícios.

## Revisão de capturas no ensaio local em 14/12/2026

O [PR #8](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/8) integrou as GAST-20, 21 e 22 pelo [merge `ca57ed4`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/ca57ed41587b4c15f1c97ec05ca078cea28027d2). A [CI de `23fbd95`](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/49300156662/job/151690041700) passou. Os dois pais e a árvore do merge conferiram em `origin/docs/fundacao`.

A [GAST-23](https://tjprojects.atlassian.net/browse/GAST-23) entrega a [tela de revisão](REVISAO_SINTETICA.md#praticar-uma-revisão) em `codex/tela-revisao-sintetica`. Somente o ensaio descartável oferece a interface. Capturas e lançamentos permanecem separados. Vincular, desfazer, rejeitar e reabrir exigem escolha e confirmação. A página distingue o recibo histórico da situação presente e não soma nem escolhe pares automaticamente.

A revisão independente encontrou a perda da seleção depois de recuperar um recibo de outra página e a dificuldade para retomar a sessão em outra aba. Após as correções, a recarga reconstitui a página da captura identificada pelo recibo e não repete a gravação. O `sessionStorage` guarda apenas a chave da operação pendente em um espaço por dono e execução. A repetição explícita exige que o mesmo pedido ainda esteja na memória. Uma recusa sem referências não permite localizar a captura após recarregar. Esquecer a chave não cancela uma decisão em curso.

### Inicialização e uso da tela

O ensaio chegou a abrir a versão anterior, que só expunha a API e devolvia HTTP 401 na raiz. O Maven tinha reaproveitado classes com data mais recente que as fontes. O [lançador](../scripts/review/Start-SyntheticReview.ps1) agora compila e confere a tela em uma pasta própria por execução, separada de `backend/target`. A prova `pwsh -NoProfile -File scripts/review/Start-SyntheticReview.ps1 -SmokeTest` passou em cópia limpa com espaços no caminho e em paralelo com a tela interativa na mesma pasta. A primeira instância continuou respondendo HTTP 200 depois do encerramento da segunda. Os seis arquivos conferidos por hash no build anterior, incluindo o JAR e os relatórios, ficaram intactos. As execuções saíram sem deixar bancos ou pastas novas. A falha induzida de compilação também descartou a pasta. As 16 configurações incompatíveis testadas foram recusadas.

No Edge local, com PostgreSQL 17 descartável, completei o percurso apenas pelo teclado em duas larguras, 360 px com cores normais e 1360 px com cores forçadas. Em cada execução conferi o foco, a paginação das duas listas, o cancelamento sem gravação, as quatro decisões e a saída. Outros percursos exercitaram os nomes acessíveis dos controles, a volta à segunda página após perda de resposta, a repetição após ausência, a recarga e a troca de sessão entre abas. Simulei carregamento, vazio e erro e verifiquei valores grandes em larguras de 320 a 1440 px. Não houve validação em aparelho físico ou com leitor de tela.

### Contrato e validação da GAST-23

O novo teste HTTP falhou pela falta de `receiptScope` e passou após a correção. O commit `81bb5cc` separa a referência por usuário e servidor de teste e mantém o contexto vinculado à sessão. Seus 146 arquivos de código, scripts, POM e guia conferem com a execução isolada de `mvn -o -B -f backend/pom.xml clean verify '-Dtest=br.com.gastosdemo.*Test'` com PostgreSQL 17, 31 testes, PMD e pacote. Esses testes também fazem parte do portão completo.

A primeira medição isolada das duas APIs e de `ReviewSession`, com 14 testes HTTP, registrou 30 KILLED, 41 TIMED_OUT, 4 SURVIVED e 7 NO_COVERAGE. Os 12 testes diretos de contrato permitiram verificar as regras sem iniciar o servidor. Conferi os 12 arquivos Java por hash. Os testes de contrato detectaram as 82 mutações da medição dirigida à versão final, sendo 35 nas decisões, 29 nas consultas e 18 na sessão. O limite de tempo padrão foi mantido. O PIT do portão mede a aplicação e fica separado dessa prova.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 428 testes Java, 156 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O XML do PIT registrou 2.004 mutações, com 1.777 KILLED, 4 TIMED_OUT, 180 SURVIVED e 43 NO_COVERAGE. Conferi os 149 arquivos por hash. Nenhum teste Java ou JavaScript falhou ou foi pulado. Das 407 entradas do JAR, nenhuma pertence ao ensaio.

Na comparação com o PR #8, uma mutação de `PluggySandboxClient` na linha 187 passou de KILLED para TIMED_OUT. As outras três expirações ocorreram nas linhas 228 e 241 da mesma classe e na linha 55 de `CategoryController`. Os quatro serviços de revisão mantiveram 160 KILLED e 4 SURVIVED, incluindo 37 de 37 detectadas em `SyntheticDecisionReceipts`. Não houve mudança em `backend/src/main`.

### Pendências do titular

O [registro da GAST-23](https://tjprojects.atlassian.net/browse/GAST-23) reúne a evidência de integração com SHA, CI e merge. Depois da conferência em `docs/fundacao`, restam as validações do titular. Na [GAST-3](https://tjprojects.atlassian.net/browse/GAST-3), [restaurar uma cópia em destino novo](BACKUP.md#testar-restauração) e conferir a integridade. Na [GAST-5](https://tjprojects.atlassian.net/browse/GAST-5), [validar o HTTPS privado no celular](ACESSO_REMOTO.md) com certificado, conta de teste, consulta e saída. Registrar apenas data, método, resultado e eventuais impedimentos, sem dados sensíveis. Contas reais, fila e agenda permanecem desativadas.

## Ensaio local e decisões por chave em 14/12/2026

O [PR #7](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/7) integrou as GAST-15, 16 e 17 pelo [merge `29af060`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/29af06061b5e2d77602df884987b5c0f02a63751). A [CI de `b9bf187`](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/49292488550/job/151663254784) passou. Os dois pais e a árvore do merge conferiram em `origin/docs/fundacao`.

As [GAST-20](https://tjprojects.atlassian.net/browse/GAST-20), [GAST-21](https://tjprojects.atlassian.net/browse/GAST-21) e [GAST-22](https://tjprojects.atlassian.net/browse/GAST-22) ocupam três commits em `codex/ensaio-revisao-local`. O [ensaio de revisão](REVISAO_SINTETICA.md) é executado separadamente com PostgreSQL 17 descartável, esquema próprio e servidor de teste restrito a `127.0.0.1`. Nenhuma rota de revisão foi acrescentada ao painel.

As consultas exibem oito capturas fictícias e cinco lançamentos, com revisões e centavos como texto decimal. A aplicação por chave e a consulta do recibo usam a sessão e o contexto atual. Uma gravação exige também CSRF. A API distingue resultado histórico, recusa definitiva, ausência inconclusiva e conflito. Duas provas que falhavam após uma troca de sessão passaram quando a leitura passou a conferir o contexto de novo após consultar o banco. A prova de espera na gravação confirmou a reversão com a [verificação dos recibos](INTEGRACAO_SEGURA.md#recibos-de-decisão).

A revisão independente confirmou a repetição simultânea, a recuperação após perda de resposta, a preservação do diário e dos totais e a restrição entre usuários. Abertura de sessão ou saída durante a última etapa de confirmação exige conferir a chave ao voltar. Ausência de recibo não autoriza concluir que a transação foi cancelada.

Nos commits intermediários, passaram 53 provas do primeiro conjunto e 64 na versão com consultas, com PMD e sobreposição entre as execuções. Na versão conjunta, `pwsh -NoProfile -File scripts/review/Start-SyntheticReview.ps1 -SmokeTest` terminou sem deixar contêiner novo. O lançador recusou as 16 configurações herdadas testadas. A verificação do JAR passou nos seis pacotes de controle e a inspeção das 407 entradas do pacote final confirmou a aplicação e a V34 sem arquivos da demonstração.

Os 30 testes Java da demonstração incluem 19 provas do servidor e das rotas e 11 de contrato. O PIT padrão mede as classes de produção. Para avaliar as duas APIs e a verificação de sessão que ficam no código de teste, usei uma cópia isolada sem empacotar e conferi os 12 arquivos Java por hash. A execução dirigida das provas de contrato, com limite de tempo padrão, detectou 35 mutações de decisão, 29 de consulta e 17 de sessão, todas as 81 geradas. Essa contagem é separada do portão.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 427 testes Java, 145 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O XML do PIT registrou 2.004 mutações, com 1.778 KILLED, 3 TIMED_OUT, 180 SURVIVED e 43 NO_COVERAGE. Conferi os 145 arquivos por hash. Os tempos excedidos atingiram categoria e o cliente de teste. Na comparação com a etapa anterior, duas mutações que anulam o valor mapeado nas consultas de trava de `LedgerRepository.delete` passaram de KILLED para SURVIVED. O método só precisa da presença da linha ou do efeito da trava. O código de produção não mudou entre as duas medições.

Antes da entrega da GAST-23, conferir o diff e o SHA do PR das APIs, a CI e a integração na base `docs/fundacao`. Conta real, agenda e fila permanecem desativadas.

## Recibos e consultas de revisão em 14/12/2026

O [PR #6](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/6) integrou as GAST-18 e 19 pelo [merge `7eedd4c`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/7eedd4c141e9ecfc817b9191fc41c2f5eded9e9d). A [CI de `9564707`](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/49285567021/job/151639201236) passou. Os dois pais e a árvore do merge conferiram em `origin/docs/fundacao`.

As [GAST-15](https://tjprojects.atlassian.net/browse/GAST-15) e [GAST-17](https://tjprojects.atlassian.net/browse/GAST-17) introduzem a [V34](DATABASE.md#v34--recibos-de-decisão-sintética) e [recibos por dono](INTEGRACAO_SEGURA.md#recibos-de-decisão). Uma tentativa aplicada pode ser consultada depois de outra decisão. Uma recusa não salva dados do pedido e conserva a chave inativa. A revisão do lançamento é conferida após a espera pela trava antes de criar o vínculo. A migração preserva os eventos da V33. O [backup sintético](BACKUP.md#teste-automatizado-sintético) recupera a revisão manual `9007199254740993`, o recibo recusado e uma desvinculação posterior à restauração.

Na [GAST-16](https://tjprojects.atlassian.net/browse/GAST-16), as [consultas](INTEGRACAO_SEGURA.md#consultas-para-revisão) respeitam o dono autenticado a cada página, limitam a quantidade de 1 a 50 e não calculam totais. Conservam as incertezas de data, valor, moeda, estado e histórico. As ações disponíveis na página podem mudar antes de gravar. Os serviços são internos ao perfil sintético sem remoto. Esta entrega não abre rotas.

A revisão e as provas de regressão cobriram o nome de usuário vazio e a nova verificação local antes da confirmação do recibo. Se o contexto muda durante uma espera, a verificação reverte a decisão, o evento e o recibo. Uma troca após a última conferência ainda pode coincidir com o commit. Nesse caso, consulte a chave original.

A primeira medição dirigida mostrou que o banco de teste já iniciava em `READ COMMITTED`. Ao omitir a escolha explícita de isolamento numa cópia de controle, a prova nova observou `REPEATABLE READ` durante a decisão. O código original passou na mesma prova, inclusive ao restaurar o isolamento inicial da conexão após o commit. Uma transação externa já aberta é recusada em prova separada. Na etapa dos recibos antes das consultas passaram 175 testes Java e o PMD.

Em uma cópia isolada, a medição dirigida do PIT exercitou quatro classes com seis classes de teste e 156 provas. Os 123 arquivos de `backend/src` coincidiram com a entrega após normalizar finais de linha. Foram detectadas 160 de 164 mutações, incluindo todas as 37 dos recibos. Em três sobreviventes, mudou o valor mapeado de uma linha cuja presença é a única informação usada. Outra substituiu um conjunto vazio de ações por outro vazio. Nenhuma excedeu o tempo nessa medição.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 397 testes Java, 145 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O XML do PIT registrou 2.004 mutações, com 1.780 KILLED, 3 TIMED_OUT, 178 SURVIVED e 43 NO_COVERAGE. Os 132 arquivos de execução e testes conferiram por hash. O portão repetiu os resultados das quatro classes. Os três tempos excedidos atingiram categoria e cliente de teste.

A branch `codex/revisao-sintetica-local` separa os recibos das consultas em dois commits. Conferir o PR, a CI e os dois pais do merge em `docs/fundacao` antes de iniciar a entrega das GAST-20 a 22. Somente dados fictícios. Fila, agenda e conexões reais continuam desativadas.

## Visibilidade das escritas do diário em 14/12/2026

O [PR #5](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/5) integrou as GAST-12, 13 e 14 pelo [merge `1c21e51`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/1c21e51c17de78429c1e2fe95e766f7135ee3bf0). A [CI de `9958c92`](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/49269198667/job/151582753290) passou. Os dois pais e a árvore do merge conferiram em `origin/docs/fundacao`. O portão da etapa seguinte começou no mesmo conteúdo e os arquivos em edição foram preservados.

A [GAST-18](https://tjprojects.atlassian.net/browse/GAST-18) reproduziu em duas conexões a edição de um lançamento vinculado e a exclusão que deixava o vínculo ativo. As duas provas falharam com uma transação herdada em `REPEATABLE READ`. A [verificação de isolamento](ARCHITECTURE.md#concorrência-nas-escritas-do-diário) agora recusa a operação em uma fotografia fixa. Em `READ COMMITTED`, editar o lançamento vinculado continua proibido, outro dono não consegue alterá-lo e a exclusão registra uma única vez `UNLINK_DELETED`.

A [GAST-19](https://tjprojects.atlassian.net/browse/GAST-19) estendeu a verificação após 11 falhas em operações concorrentes. Um exemplo permitia estornar duas vezes R$ 0,60 sobre R$ 1,00. Os testes cobrem também reatribuição após estorno ou transferência, disputa pela chave de reserva, sobreposição de períodos de fatura, vínculo de parcela já cancelado e ciclo entre categorias. Foram 143 testes dirigidos na primeira tarefa e 138 na verificação conjunta, com PMD. As execuções compartilham testes.

Após a revisão independente, uma conexão separada confirmou quatro chaves de trava indisponíveis antes do commit e disponíveis depois. Um gatilho apenas do teste exigiu a trava no instante da inclusão. O repositório gerenciado pelo Spring passou e o objeto direto sem transação falhou. As provas adicionais de reserva, recibo antigo e limites de edição passaram em uma rodada de 28 testes e PMD. Esse risco depende de uma transação herdada com isolamento diferente do padrão. Os testes não demonstram que o servidor HTTP comum iniciava operações nesse modo.

Em 14/12, conferi a execução anterior de `pwsh -NoProfile -File scripts/verify.ps1` e os 127 arquivos por hash. Passaram 354 testes Java, 144 JavaScript, 15 verificações de prontidão, três testes de backup sintético, PMD e build. O XML do PIT registrou 1.680 KILLED, sete TIMED_OUT, 194 SURVIVED e 46 NO_COVERAGE. Sobreviveram remoções de travas e da conferência de reservas na inserção.

Na revisão da GAST-19, o repositório gerenciado aceitou duas chaves já usadas, uma cancelada e outra de criação de categoria. A criação pela API já as recusava. A verificação do recibo foi transferida para a inserção sob trava. As duas falhas deixaram de ocorrer. Quatro provas adicionais conferiram, em outra conexão, as travas de exclusão de categoria, inclusão em fatura e aplicação de categoria e orçamento. A repetição passou em 148 testes Java e PMD. A segunda revisão independente confirmou que a transação abrange a gravação do recibo.

Em `codex/isolamento-escritas-diario`, sobre o conteúdo de `1c21e51`, o primeiro portão passou com 360 testes Java e 145 JavaScript. Os 127 arquivos conferiram por hash. O XML registrou 1.687 KILLED, seis TIMED_OUT, 184 SURVIVED e 46 NO_COVERAGE. Seis remoções de conferências de reserva sobreviveram, em conta, orçamento, categoria, importação, estorno e transferência.

Acrescentei seis testes. Uma prova preparou uma chave nas duas tabelas de reserva, simulando um estado anterior inconsistente. As duas aplicações foram recusadas sem alterar o orçamento ou criar categoria. Só o cancelamento explícito liberou as duas reservas e a chave cancelada continuou indisponível. Outras provas conferiram a troca de pai entre a reserva e a criação, novas tentativas com dados diferentes e a recusa de chaves reservadas por seis operações. O mesmo pedido com chave livre confirmou a operação e a duração da trava. Passaram 28 provas dirigidas e PMD. A revisão independente não encontrou bloqueios. Só mudou o arquivo de testes entre os dois portões.

O portão local `pwsh -NoProfile -File scripts/verify.ps1` passou com 366 testes Java, 145 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O XML do PIT registrou 1.923 mutações, com 1.696 KILLED, 4 TIMED_OUT, 179 SURVIVED e 44 NO_COVERAGE. Os 127 hashes da repetição conferiram. Os tempos excedidos foram um em categoria, um no cofre e dois no cliente de teste. Os seis casos de reserva passaram de SURVIVED para KILLED. O PIT detectou também as 91 mutações de `LedgerOperationController` e as duas de `LedgerWriteIsolation`. No repositório, sobreviveram as mudanças dos valores retornados por dois mapeamentos de linhas de trava. Ficou sem cobertura o caso em que a exclusão trava um lançamento ativo e o comando de atualização não altera nenhuma linha.

A próxima entrega reúne as GAST-15, 17 e 16 para os recibos e consultas de revisão sintética. Antes de integrar, conferir o diff, o SHA, a CI e a base `docs/fundacao`. Nenhuma conta real foi usada. Fila e agenda permanecem desativadas.

## Recuperação da sessão em 14/12/2026

Na retomada do [PR #5](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/5), o [portão hospedado](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/48999233514/job/150711700913) de `8f92c8f` havia passado. Os dez arquivos do PR conferiram com a diferença local para `c2ed5cb`. A revisão independente da [GAST-14](https://tjprojects.atlassian.net/browse/GAST-14) identificou uma falha ao sair com o mês vazio. Após a entrada seguinte, a primeira consulta recebia o mês vazio e a pessoa voltava ao login sem acesso ao seletor.

A correção em `codex/revisao-exclusao-estorno` restaura o mês local atual e o tipo Conta na volta ao login. O teste de saída e nova entrada falhou antes da mudança e passou depois. Uma falha real na primeira consulta continua mantendo o painel fechado. Ao simular fevereiro de 2027, duas provas usaram respostas de dezembro de 2026. Depois de corrigir os dados dos testes, `node --check` passou e os 145 testes JavaScript passaram com os dois relógios.

Em 14/12, `pwsh -NoProfile -File scripts/verify.ps1` passou com 336 testes Java, 145 JavaScript, 15 verificações de prontidão, três testes de backup sintético, PMD e build. Durante o PIT, só mudou o arquivo de testes JavaScript para corrigir as datas. Repeti a sintaxe e a suíte JavaScript nos dois relógios. Os 125 arquivos finais conferiram com os hashes dessa repetição.

No XML do PIT houve 1.917 mutações, com 1.658 KILLED, 11 TIMED_OUT, 198 SURVIVED e 50 NO_COVERAGE. Os tempos excedidos atingiram categorias (5), metas (1) e os dois clientes sintéticos (2 e 3). As oito mutações da verificação de contexto e a da comparação da revisão na exclusão foram detectadas. Sobreviveram sete mutações no controlador de operações do diário, cinco limites de edição, a consulta do recibo legado e uma conferência de reservas. A GAST-19 tem provas específicas para esses casos.

O PR reúne também a [GAST-12](https://tjprojects.atlassian.net/browse/GAST-12) e a [GAST-13](https://tjprojects.atlassian.net/browse/GAST-13). Prosseguir pela GAST-18 e pela GAST-19 após validar o novo SHA e a integração em `docs/fundacao`. Somente dados sintéticos. Fila e agenda continuam desativadas.

## Estorno e troca de usuário entre abas em 12/12/2026

Na [GAST-13](https://tjprojects.atlassian.net/browse/GAST-13), o resumo junto ao seletor mantém a descrição inteira, a referência e os três valores do original escolhido. A prova com duas descrições longas distinguiu o sufixo correto pelo teclado. Com R$ 99,99 já estornados de R$ 100,00, o ensaio recusou excesso, registrou R$ 0,01 e conferiu recarga e reversão. No navegador de 360 × 800, o conteúdo do histórico passou de 521 para 345 px. Não foram usados aparelho físico nem leitor de tela.

Na [GAST-14](https://tjprojects.atlassian.net/browse/GAST-14), a sessão autenticada continua determinando o dono. A [verificação de contexto](ARCHITECTURE.md#troca-de-usuário-entre-abas) impede que a nova sessão receba consultas, escritas e cancelamentos solicitados pela aba antiga. Os testes reproduziram respostas atrasadas após a entrada de outro usuário, inclusive na recuperação de parcelas e faturas. Os campos de categoria não permitem substituir uma subcategoria por uma raiz se a lista falhar. Sem reserva, a interface preserva a pendência e orienta aguardar o cancelamento antes de começar de novo.

No aplicativo local, com estorno e categoria fictícios preenchidos, a rotação do contexto no PostgreSQL descartável fez a próxima consulta voltar ao login sem exibir o painel anterior. Após nova entrada, data, valor, original e categoria principal estavam limpos. A sessão foi encerrada, o processo de teste foi desligado e o banco foi descartado. A revisão local independente não deixou bloqueios. Os clientes sem cabeçalho e a primeira consulta têm os limites descritos na arquitetura.

As oito mutações de `LedgerContextGuard` foram detectadas. O [portão conjunto](#exclusão-após-muitas-edições-em-12122026) inclui a correção de exclusão em `6567e05`. As GAST-18 e GAST-19 tratam em separado de transações com fotografia antiga no diário. Contas reais, agenda, fila e publicação recorrente continuam desativadas.

## Exclusão após muitas edições em 12/12/2026

A [GAST-12](https://tjprojects.atlassian.net/browse/GAST-12) corrige a exclusão por recibo. A comparação de dois objetos `Long` recusava com 409 uma revisão válida fora da faixa de valores habitualmente reutilizados pelo Java. A ação compara o valor integral de 64 bits. Os testes cobrem revisões 128 e 4.294.967.424, revisão obsoleta, outro dono e repetição sem uma segunda exclusão.

No navegador em 360 × 800, a exclusão de R$ 0,88 na revisão 128 foi confirmada uma vez. O lançamento permaneceu ausente após recarregar, o total sintético caiu de R$ 75,64 para R$ 74,76 e o PostgreSQL descartável registrou uma única exclusão lógica.

Na branch `codex/revisao-exclusao-estorno`, o portão conjunto das GAST-12, GAST-13 e GAST-14 passou com `pwsh -NoProfile -File scripts/verify.ps1`. Foram 336 testes Java, 144 JavaScript, 15 verificações de prontidão, três provas de backup sintético, PMD e build. Os 125 arquivos conferiram por hash e não houve falhas nem testes pulados. O XML do PIT registrou 1.917 mutações, com 1.656 KILLED, sete TIMED_OUT, 204 SURVIVED e 50 NO_COVERAGE. Houve cinco timeouts em categorias e dois no cliente sandbox.

O PIT detectou a inversão da comparação da revisão. Em `LedgerOperationController`, 83 mutações foram detectadas. Sobreviveram cinco mudanças nos limites de validação da entrada, a remoção da verificação de outras reservas e a substituição do retorno de uma consulta de recibo. As provas adicionais desses caminhos estão em preparação na [GAST-19](https://tjprojects.atlassian.net/browse/GAST-19).

## Histórico de item sintético em 12/12/2026

Na [GAST-10](https://tjprojects.atlassian.net/browse/GAST-10), os cinco testes iniciais reproduziram leitura obsoleta nos dois fluxos, reaproveitamento de evidência e decisão anteriores e repetição sem proveniência. A [V33](DATABASE.md#v33--gerações-de-item-sintético) registra a geração e o histórico. A revisão independente revelou também um desvio na entrada genérica de lotes e o vencimento de autorização ao salvar o vínculo inicial. Os dois casos falharam antes da correção e passaram depois. A primeira rodada ampliada passou em 132 testes e PMD. A revisão seguinte levou a três provas negativas em `REPEATABLE READ`. Uma transação antiga podia ignorar a criação de um vínculo, uma revogação ou uma nova divergência. As gravações de lote e as decisões passaram a exigir o isolamento padrão `READ COMMITTED` e a conferir o estado após a espera pela fonte.

A instalação V32 preservou o vínculo observado, a evidência, a rejeição e o evento sem atribuir geração à captura antiga. Repetir a migração não criou eventos. Depois da restauração sintética, a sequência A → B → A e a revisão da geração 3 continuavam disponíveis. Outra troca registrou a geração 4 sem herdar a revisão. Os testes verificaram as leituras já em andamento, mesmo com a geração 3 confirmada, duas fontes, dois donos, concorrência, falha de histórico, limite de geração, recusas de identidade entre origens e reversão de decisões antigas. Os 138 testes dirigidos e o PMD passaram.

Na branch `codex/historico-item-sintetico`, o primeiro portão completo passou com 320 testes Java e 120 JavaScript, 15 verificações de prontidão, três provas de backup, PMD e build. Os 124 arquivos conferiram. O XML do PIT registrou 1.622 KILLED, sete TIMED_OUT, 212 SURVIVED e 62 NO_COVERAGE. Cinco timeouts foram em categorias e dois no cliente sandbox. Sobreviveram remoções de controles de autorização na mudança e na revisão do vínculo e das verificações individuais de expiração do item.

A revisão independente motivou três testes que falharam ao chamar o repositório diretamente. Ele agora trava a fonte pela captura inclusive durante a primeira associação e recusa a fotografia fixa e a proveniência antiga sem vínculo. A confirmação da geração 1 migrada foi exercitada com o mesmo estado da migração, mantendo a origem anterior desconhecida e exigindo a renovação das duas evidências.

Duas outras provas mostraram que, durante a espera pelo lançamento, o vínculo podia ser trocado por outro para o mesmo manual. O serviço e o repositório agora conservam o ID observado até a escrita. A nova revisão não apontou bloqueios. A prova de vencimento após a captura simula apenas a comparação com o relógio do banco e observa a reversão real da transação. O repositório continua interno e depende do serviço para verificar o usuário e a revisão informada.

A execução final de `pwsh -NoProfile -File scripts/verify.ps1` passou com 331 testes Java e 120 JavaScript, sem falhas ou pulos, 15 verificações de prontidão, três provas de backup sintético, PMD e build. Os 124 arquivos do portão conferiram por hash. O XML do PIT registrou 1.909 mutações, com 1.641 KILLED, sete TIMED_OUT, 203 SURVIVED e 58 NO_COVERAGE. Houve cinco timeouts em categorias e dois no cliente sandbox, separados das detecções.

As 26 mutações em `SyntheticBindings` e as 11 em `SyntheticPersonalFlow` foram detectadas, assim como as verificações de expiração e autorização reforçadas após o primeiro portão. Nos serviços e repositórios alterados, sobreviveram substituições do valor de linhas usadas apenas para conferir presença ou quantidade. Em `LocalConsentRepository`, sobreviveram também o limite da revisão inicial e o retorno de `saveCapture`, fora da mudança da V33. O retorno para argumentos inválidos de `lockForBatch` e a representação de `RejectionState` ficaram sem cobertura. O portão não demonstra consentimento bancário, histórico anterior à V33 ou integração real.

O [PR #4](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/4) integrou `e4c8144` em `docs/fundacao`. Conferi os 23 arquivos do diff remoto, o [portão hospedado](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/48994995274/job/150697959867) aprovado e a ausência de comentários ou revisões pendentes. O [merge `c2ed5cb`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/c2ed5cb21baa50e528ca640c8f3a0612977e9038) manteve os pais esperados e a árvore revisada. Os ensaios de exclusão, de estorno e de troca de sessão das GAST-12 a GAST-14 estão separados deste código. A [GAST-15](https://tjprojects.atlassian.net/browse/GAST-15) e a [GAST-17](https://tjprojects.atlassian.net/browse/GAST-17) tratam de recibos e da revisão do lançamento escolhido antes da futura interface. A [GAST-16](https://tjprojects.atlassian.net/browse/GAST-16) trata das consultas paginadas. Continuar apenas com dados fictícios, agenda e fila desativadas.

## Portão conjunto da GAST-9 e da GAST-11

Na branch `codex/plano-meu-pluggy`, o complemento da GAST-9 ficou em `a0a5115`. A execução de `pwsh -NoProfile -File scripts/verify.ps1` com a correção da GAST-11 passou em 293 testes Java e 120 JavaScript, sem testes pulados, 15 verificações de prontidão, três provas de backup sintético, PMD e build. Os 123 arquivos do portão conferiram por hash. O XML registrou 1.852 mutações, com 1.561 KILLED, 23 TIMED_OUT, 208 SURVIVED e 60 NO_COVERAGE. O resumo textual soma os timeouts às detecções, por isso a contagem aqui usa os estados individuais do XML.

Em `SyntheticReconciliation` foram 59 KILLED e um SURVIVED no retorno de uma consulta usada apenas para detectar presença. Em `ReconciliationRepository`, 14 KILLED, três SURVIVED de mapeamento e um NO_COVERAGE no caso de lançamento ausente com vínculo ativo, impedido pela chave estrangeira. As duas remoções de `lockSyntheticSource` foram detectadas pelos testes de disputa. Houve seis timeouts na leitura pessoal, cinco na leitura sandbox, quatro nas evidências, três no cliente sandbox e cinco em categorias.

Sobreviveram remoções de verificações individuais de autorização e de expiração no lote pessoal, cujos controles se repetem em momentos diferentes. A limpeza dos vetores temporários e algumas conferências iniciais nos leitores também precisam de provas específicas. O portão não demonstra limpeza de toda a memória nem revogação externa. As revisões independentes da V32 e dos dois fluxos não encontraram bloqueios pendentes nesse escopo.

O [PR #3](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/3) reuniu dez commits. O [portão hospedado](https://github.com/thiagojosetj/acompanhamento-de-gastos/actions/runs/48987001162/job/150672672401) passou em `b934905`. Conferi os 29 arquivos, a base `9564bf2`, a ponta e a ausência de pendências no GitHub. As revisões independentes foram locais. O merge [`2d21bd2`](https://github.com/thiagojosetj/acompanhamento-de-gastos/commit/2d21bd21954cfcc0c49b897f71002c3c931fb7aa) em `docs/fundacao` conservou a árvore revisada. GAST-9 e GAST-11 concluídas no Jira.

## Revisão sintética e continuidade manual em 12/12/2026

A [GAST-8](https://tjprojects.atlassian.net/browse/GAST-8) entregou o [plano](PLANO_REVISAO_SINTETICA.md) em `e3ca093`. Por pedido expresso do dono, retomar a [GAST-9](https://tjprojects.atlassian.net/browse/GAST-9), conferir o portão e o PIT, seguir pela [GAST-10](https://tjprojects.atlassian.net/browse/GAST-10) e continuar em incrementos manuais com Jira, Markdown, revisão e PRs. A autorização desta sessão permite integrar cada PR após revisão e verificações aprovadas. Contas reais, agenda, fila e publicação recorrente continuam desativadas.

Na branch `codex/plano-meu-pluggy`, a V32 registra a revisão comum para vínculo, desvínculo, rejeição e reabertura. A exclusão manual encerra o vínculo com evento próprio. A migração conserva rejeições e vínculos V31 sem criar eventos passados. A revisão independente identificou disputas de concorrência e o caso de saturação, reproduzidos e corrigidos. Nova passagem não encontrou bloqueio nos caminhos atuais. A camada interna de persistência depende do serviço autenticado para conferir proprietário, item e revisão esperada.

Os sete arquivos da implementação, testes e migração conferiram com os hashes anteriores à pausa. A repetição de `pwsh -NoProfile -File scripts/verify.ps1` passou 277 testes Java, 120 JavaScript, 15 verificações de prontidão e três testes de backup sintético, além de PMD e build. O XML do PIT registrou 1.546 KILLED, 14 TIMED_OUT, 208 SURVIVED e 64 NO_COVERAGE. Nenhum teste Java ou JavaScript foi pulado. Os 123 arquivos do portão conferiram por hash. Em `SyntheticReconciliation` foram 52 KILLED, cinco SURVIVED e três NO_COVERAGE. A análise apontou recusas sem cobertura e remoção de travas em `ReconciliationRepository` sem falha nos testes. O primeiro incremento foi enviado em `dd2c5b5`. A leitura pessoal teve seis timeouts e sobreviveu a remoção da limpeza de memória. Os timeouts não contam como mutações detectadas.

As provas adicionais da GAST-9 cobrem a rejeição repetida, a reabertura sem rejeição, a captura ausente, a troca concorrente de lançamento, a espera pela fonte e a gravação de novos eventos depois de restaurar o backup. Os cinco testes dirigidos de disputa passaram. Em cópia separada sem as duas travas de fonte do repositório, as provas de vínculo e desvínculo falharam, uma por impasse e outra por bloqueio antecipado do vínculo. As travas originais foram preservadas. A cópia de backup exigiu uma raiz Git própria, sem remoto. Com ela, as três verificações passaram e o banco restaurado registrou `1:LINK,2:UNLINK`.

A revisão acumulada encontrou novas requisições depois de revogação, tratadas no incremento seguinte. A [GAST-12](https://tjprojects.atlassian.net/browse/GAST-12) registra a suspeita de recusa de exclusão em revisões altas para verificação após a GAST-10. A interface ainda depende do isolamento do ambiente e do histórico de item. Preservar as alterações preexistentes em `AGENTS.md`, `docs/PROMPT_COORDENADOR.md` e `CLAUDE.md`.

## Controle de autorização durante a leitura sintética

Na [GAST-11](https://tjprojects.atlassian.net/browse/GAST-11), cada envio dos dois fluxos em loopback faz uma validação curta do principal, do consentimento local, do vínculo e da versão ativa da credencial. A leitura pessoal exige também as duas evidências fictícias na revisão original e, assim que conhecida, a validade do item. O cliente recusa erros explícitos mesmo em respostas aparentemente bem-sucedidas, campos duplicados e documentos JSON excedentes. Depois da última página, as verificações voltam a ocorrer no lote, inclusive ao terminar de gravar as capturas e a proveniência. Falhas revertem a transação.

O teste que mantém a fonte bloqueada até confirmar uma revogação passou de quatro envios indevidos para zero. Quando a mudança acontece durante a leitura do item, ficam somente os dois envios já iniciados. O fluxo libera o banco antes da rede. Uma mudança entre a última validação e o envio ainda pode coincidir com uma requisição, e não há como retirar um envio feito. O prazo HTTP limita cada requisição, sem limitar a espera pelas travas ou a duração total. Esses ensaios não consultam uma instituição nem detectam revogação real.

A revisão independente dos doze arquivos da correção não encontrou novos bloqueios. A troca de item seguida de retorno ao mesmo identificador permanece no escopo da GAST-10.

## Estorno manual em 360 px

A [GAST-4](https://tjprojects.atlassian.net/browse/GAST-4) foi verificada em 12/12/2026 no navegador integrado do Codex, com viewport de 360 × 800, pacote local da GAST-9 e PostgreSQL descartável. Uma despesa fictícia de R$ 100,00 e um estorno de R$ 25,25 resultaram em R$ 74,75 tanto no resumo quanto na evolução. O valor persistiu após recarregar e havia uma única opção de desfazer. A reversão devolveu o total de R$ 100,00 e permaneceu no histórico após nova recarga. Tab levou ao botão de registro e Enter confirmou. Não houve rolagem horizontal nem controles além da área útil. O seletor fechado cortou os detalhes do original, melhoria registrada na [GAST-13](https://tjprojects.atlassian.net/browse/GAST-13). O teste não incluiu aparelho físico. A sessão foi encerrada, o processo local terminou e o banco foi descartado.

## Importação e conciliação sintética validada

Na branch `codex/plano-meu-pluggy`, sobre `4d8871f`, foi implementada a [GAST-7](https://tjprojects.atlassian.net/browse/GAST-7). O quadro pessoal carregado não exibiu o aviso de migração; a consulta dos projetos GAST e KAN e a busca no site por `Pluggy` não encontraram duplicata da GAST-6 entre os itens retornados. Não houve exclusão de tarefas.

V31 registra proveniência sintética somente para capturas novas e mantém as antigas sem atribuição presumida; operações internas autenticadas permitem vincular, desfazer e rejeitar, com trava para decisões concorrentes. Dados incompletos e divergências exigem revisão. O fluxo não disponibiliza interface ou integração financeira real; data e estado da leitura pessoal continuam desconhecidos. `pwsh -NoProfile -File scripts/verify.ps1` passou 262 testes Java, 120 JavaScript, 15 verificações de prontidão, três backups sintéticos, PMD e build. O XML do PIT registrou 1.513 KILLED, 14 TIMED_OUT, 199 SURVIVED e 59 NO_COVERAGE. Em `SyntheticReconciliation` houve 24 KILLED e dois SURVIVED nos valores de consultas usados apenas para verificar presença; as mutações que removiam autorização de rejeitar e desfazer foram detectadas após ampliação dos testes. Em `SyntheticPersonalBatch`, dez KILLED e dois SURVIVED: o salto da consulta para ID ausente e a autorização inicial redundante, verificada novamente no lote vinculado. Na leitura anterior houve seis TIMED_OUT e sobreviveu a remoção da limpeza de memória; não afirmar que essa limpeza foi demonstrada. A revisão adversarial foi feita pelo coordenador, sem revisor independente. Nenhuma conta real foi conectada; agenda e fila permanecem desativadas.

Há alterações preexistentes independentes em `AGENTS.md`, `docs/PROMPT_COORDENADOR.md` e `CLAUDE.md`; preservá-las. Próxima ação: decidir se vale planejar uma interface de revisão sintética e tratar a reversão de rejeição e o histórico de item; não usar contas reais com base neste incremento.

## Preparação anterior da próxima etapa sintética

Na branch `codex/plano-meu-pluggy`, base `8b0e580`, foi detalhada em [PLANO_MEU_PLUGGY.md](PLANO_MEU_PLUGGY.md#preparação-da-importação-e-conciliação-sintética) uma proposta para captura e decisão explícita de vínculo, com critérios de isolamento, concorrência, repetição, divergência e dupla contagem. Naquele momento havia apenas preparação documental. O estado mais recente consta na seção anterior.

Na preparação, o aviso de migração ainda impedia descartar uma duplicata; a consulta posterior está registrada na seção anterior. Nenhuma conta real foi conectada e agenda e fila continuam desativadas.

## Integração pessoal sintética validada

O objetivo atual é verificar vínculo e consentimentos persistidos, inclusive revogação e rotação durante a leitura, sem contas reais ou agenda. No quadro atualizado, após conferir as tarefas visíveis do espaço de Gastos, foi criada e confirmada [GAST-6](https://tjprojects.atlassian.net/browse/GAST-6), sob GAST-1, com prioridade High e rótulo gastos; resultados e limitações foram registrados e ela está Concluída. O Jira ainda informa que buscas podem omitir itens durante a migração, portanto verificar possível duplicata quando ela terminar.

O fluxo sandbox já exercita revogação local e rotação. Para o fluxo pessoal, o primeiro teste foi escrito antes da implementação e falhou na compilação por ausência de `SyntheticPersonalFlow`; depois passou com PostgreSQL descartável. A migração V30 e as classes sintéticas acrescentam evidências separadas de provedor e banco, associadas ao item, versionadas e serializadas pela trava da fonte. A gravação revalida revisões, expirações, consentimento local, vínculo e credencial; trava também as linhas de vínculo e credencial. A execução dirigida anterior passou 26 testes, incluindo corridas e migração V29→V30; depois foi acrescentada a verificação transacional da expiração do item. Após a revisão de mutações, mais dois testes passaram em execução dirigida. Preservar `AGENTS.md`, `CLAUDE.md` e `docs/PROMPT_COORDENADOR.md` alheios.

O portão anterior passou 250 testes Java, 120 JavaScript, 15 verificações de prontidão, três testes de backup sintético, PMD e build. A revisão identificou e corrigiu evidência que poderia ser reutilizada após troca de item; o teste demonstrou a falha antes da correção. Os testes foram posteriormente ampliados e exigem nova verificação.

O portão da sessão 58474 terminou com sucesso: PIT registrou 1.751 mutações, com 1.480 KILLED, 14 TIMED_OUT, 198 SURVIVED e 59 NO_COVERAGE. Sobreviveram mutações que removem a autorização na leitura e na atualização de evidência; a revisão acrescentou testes específicos com outro usuário e evidências válidas. Como os testes mudaram depois do portão, executar novamente a validação do conjunto final. A remoção da limpeza de segredo também sobreviveu; não afirmar que o teste demonstra a limpeza de memória.

Em cópia temporária, retiradas as verificações de autenticação da leitura e da alteração de evidências, os dois novos testes falharam como esperado; com as guardas originais, os dois passaram. O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: passaram 252 testes Java, 120 JavaScript, 15 verificações de prontidão, três testes de backup sintético, PMD e build. O XML PIT registrou 1.751 mutações: 1.487 KILLED, nove TIMED_OUT, 196 SURVIVED e 59 NO_COVERAGE. A classe de evidências teve 15 KILLED; a leitura teve cinco KILLED, seis TIMED_OUT e um SURVIVED (remoção da limpeza de memória). No lote pessoal sobreviveu a remoção da autorização inicial; a autorização também é verificada pelo lote vinculado antes de gravar. No lote vinculado sobreviveu a alteração do valor não utilizado da consulta. Os sete arquivos de código, migração e testes conferiram com os hashes registrados durante o portão. Revisão adversarial pelo coordenador, sem revisor independente. Não se afirma que timeouts ou a limpeza de memória foram demonstrados por testes.

## Trabalho em andamento: limites e autorização sintética

Na branch `codex/plano-meu-pluggy`, a tarefa Jira [GAST-2](https://tjprojects.atlassian.net/browse/GAST-2) registra como concluídos os testes dos limites do leitor pessoal fictício. A configuração reduzida para testes não pode superar os limites fixos. Os 16 testes direcionados passaram, inclusive fronteiras e segunda página. Os portões terminaram conforme evidências abaixo. O Jira informa atualização após migração que pode omitir itens de buscas: reconferir eventuais duplicatas antes de criar tarefa para a composição. Não há autorização para conectar contas reais ou ativar agenda. Alterações alheias em `AGENTS.md`, `CLAUDE.md` e `docs/PROMPT_COORDENADOR.md` devem ser preservadas e não incluídas neste trabalho.

Em cópia temporária separada, foram removidas individualmente as guardas de itens e requisições; em cada caso, o respectivo teste dirigido falhou por não ter ocorrido a exceção esperada. Isso demonstra a sensibilidade dessas duas verificações, sem substituir o PIT completo.

O portão anterior da sessão 22920 terminou com sucesso: 233 testes Java, 120 JavaScript, 15 verificações de prontidão, três testes de backup sintético, PMD e build. O XML PIT contém 1.708 mutações: 1.447 KILLED, oito TIMED_OUT, 194 SURVIVED e 59 NO_COVERAGE. No leitor, 118 KILLED, 17 SURVIVED e cinco NO_COVERAGE; as seis mutações de fronteira, incremento e condição nos métodos `Budget.item` e `Budget.request` foram KILLED. Esse resultado não cobre a composição sintética adicionada posteriormente.

Histórico: o formulário anterior “Exercitar autorização sintética da leitura Meu Pluggy” permaneceu aberto sem confirmação nem chave; a aba não estava disponível na retomada. A tarefa confirmada para o trabalho atual no espaço correto é GAST-6; a conferência de possível duplicata após a migração continua pendente.

`SyntheticPersonalAuthorization` compõe autenticação existente, vínculo fornecido e três evidências fictícias antes de chamar o leitor loopback; verifica novamente a expiração dessas mesmas evidências antes de retornar. Quatro testes passaram em cópia temporária isolada, cobrindo recusa sem HTTP, titular/fonte divergentes e expiração durante a leitura. Não há persistência nem busca de evidência atualizada; os parâmetros não provam vínculo ou revogação real. O primeiro portão foi iniciado antes desta classe; o portão do conjunto completo consta abaixo.

Em outra cópia temporária, retirar a chamada de autenticação fez o teste de principal divergente falhar pela ausência da exceção esperada; isso demonstra a sensibilidade desse teste à remoção da guarda, sem substituir o PIT. Revisão adversarial pelo coordenador: o vínculo e as três evidências são entradas fornecidas, não verificadas em fonte autoritativa, e reavaliar o mesmo objeto não detecta revogação externa durante a chamada. O código permanece sem rota, bean ou persistência e não deve ser usado com dados reais.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1` para o conjunto final em cópia temporária isolada; os 116 arquivos de código, testes, scripts e pom foram comparados por hash com a worktree antes e depois da execução. Passaram 237 testes Java, 120 JavaScript, 15 verificações de prontidão, três testes sintéticos de backup, PMD e build. O XML PIT registrou 1.719 mutações: 1.458 KILLED, oito TIMED_OUT, 194 SURVIVED e 59 NO_COVERAGE; a composição de autorização teve 11 KILLED. O leitor teve 118 KILLED, 17 SURVIVED e cinco NO_COVERAGE. A revisão adversarial foi realizada pelo coordenador, sem revisor independente.

## Primeiro leitor sintético Meu Pluggy em preparação

A branch `codex/plano-meu-pluggy` prepara um leitor pessoal separado, restrito a loopback literal e credenciais sintéticas fixas, sem rota, bean ou persistência. O cliente sandbox existente permanece inalterado. Os limites e comportamento constam em [PLANO_MEU_PLUGGY.md](PLANO_MEU_PLUGGY.md). Nenhuma conta real ou sandbox remoto foi acessado. O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: 229 testes Java, 120 JavaScript, 15 verificações de prontidão, três testes de backup sintético, PMD e build passaram. O XML PIT registrou 1.699 mutações: 1.424 KILLED, 18 TIMED_OUT, 198 SURVIVED e 59 NO_COVERAGE; o resumo inclui timeouts entre detectadas. No novo leitor foram 103 KILLED, 23 SURVIVED e cinco NO_COVERAGE, incluindo sobreviventes nas barreiras de limites de requisições/itens. O coordenador revisou o diff em passagem separada, sem revisor independente disponível. O teste de expiração do provedor apresentou falha de asserção antes da correção; a primeira execução do teste novo não compilou porque a classe ainda não existia. A restrição de rede e credenciais é sintética, não comprova que todo serviço local tenha dados fictícios.

## Planejamento Meu Pluggy em 2026-12-07

O dono pediu planejamento da integração pessoal gratuita, validação inicial sintética e instruções de configuração; não autorizou conectar conta real nesta etapa. A base remota examinada é `9564bf24fbc5bd8e6e1b6614be9eeeeadbd182d6` (mesma árvore de `3fcd8b4`). O [plano](PLANO_MEU_PLUGGY.md) separa o que existe, incrementos necessários, critérios e ações do titular. Documentação do provedor consultada nesta data corrigiu a indicação de status após expiração em [INTEGRACOES.md](INTEGRACOES.md).

O coordenador executou 39 testes dirigidos do cliente sandbox, fluxo HTTP fictício, consentimento e cifra em PostgreSQL descartável: zero falhas, erros ou pulos. Nenhum sandbox remoto, credencial real ou conta bancária foi usado. A integração real, a interface, guarda operacional de credenciais, conciliação, backup de chave e consentimentos externos permanecem pendentes. Não se repetiu portão completo/PIT nesta etapa documental. Próximo passo: implementar um incremento sintético do contrato pessoal sem remover a restrição sandbox; não conectar conta real nem ativar agenda ou fila.

## Integração manual autorizada em 2026-12-05

O piloto de CI foi integrado em `docs/fundacao` pelo [PR #1](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/1), merge `c364e891fd357717e540226bcfd6d02558700f93`. Em seguida, vários incrementos foram preparados localmente; o dono autorizou concluir a alteração em curso, enviar as branches necessárias, abrir, revisar e integrar os PRs. Essa autorização não ativa a fila nem a publicação recorrente ou a agenda. Antes do envio, conferir o SHA remoto, o diff e a revisão, e executar o portão com dados sintéticos; acompanhar os checks no SHA do PR antes do merge.

A revisão acumulada identificou colisão de identificadores entre reservas de operações; a correção foi integrada à preparação e será validada no portão final. Os resultados históricos abaixo se referem às worktrees e aos estados em que foram registrados, e não implicam publicação individual de cada incremento.

## Navegação e mensagens do painel em preparação

Um atalho no início da visão geral leva diretamente ao campo de descrição de novo lançamento. Os cartões de contas e faturas levam às respectivas seções e explicam os dados manuais disponíveis. Os textos não afirmam que há um saldo consolidado ou uma fatura completa.

Uma leitura estrutural confirmou os três destinos internos únicos e as regras de foco e layout responsivo. A conferência visual em viewport de 360 pixels ficou pendente porque não havia navegador disponível na sessão.

O teste integrado atualiza uma instalação sintética com dois usuários, exclusão lógica, conciliação e credenciais de V9 a V22; uma segunda execução não aplica migrações adicionais. O backup e a restauração foram exercitados em instalação sintética separada. A revisão independente conferiu o teste e a limpeza do schema.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 153 testes Java, 64 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 990 mutações, com 851 eliminadas, três timeouts, 113 sobreviventes e 23 sem cobertura.

## Leitura de atribuições antes da transação em preparação

A worktree `gastos-leitura-antes-transacao` move a aplicação e o recibo das atribuições para um serviço transacional separado. O controller lê e valida o corpo limitado antes de abrir a transação; a trava da operação, a validação e atualização do lançamento e o recibo permanecem atômicos. A leitura lenta ainda ocupa uma thread HTTP e depende dos limites e timeouts do servidor.

Um teste reproduziu transação ativa durante a leitura anterior e passou após a mudança. O conjunto dirigido passou oito testes, incluindo falha injetada no recibo com rollback, idempotência, corridas e HTTP real: envio chunked excedente retornou 413; com envio pausado no handler, o pool mostrou zero conexões ativas e a operação concluiu após o restante do corpo. O schema sintético do teste HTTP foi removido e a ausência dele foi conferida. A revisão independente não encontrou bloqueador na atomicidade.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 152 testes Java, 64 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 990 mutações, com 851 eliminadas, três timeouts, 113 sobreviventes e 23 sem cobertura.

## Atribuições duráveis em preparação

A worktree `gastos-atribuicoes-duraveis` prepara atribuição e desvinculação de categoria e conta por operação com recibo, cancelamento e revisão do lançamento. O identificador é obrigatório no pedido, e `null` explícito desvincula. A interface usa a mesma pendência durável das operações centrais e mantém lista e totais indisponíveis até resolução, inclusive após troca de aba ou sessão. Não há sincronização instantânea entre navegadores ou dispositivos diferentes.

A migração V22 preserva recibos anteriores e inclui as duas ações. Seis testes PostgreSQL sintéticos dirigidos passaram para isolamento, null, repetição, concorrência, migração e limite de corpo inclusive sem Content-Length. O novo endpoint limita a leitura a 4097 bytes, rejeita corpos acima de 4096 bytes e recusa UTF-8 inválido e chaves JSON duplicadas sem alterar o parser global. O teste sem comprimento usou mock, não transporte chunked real. A transação começa antes da leitura do corpo e pode ocupar conexão durante envio lento. Os endpoints legados de atribuição permanecem disponíveis sem a garantia durável para clientes antigos.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 149 testes Java, 64 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 989 mutações, com 842 eliminadas, três timeouts, 121 sobreviventes e 23 sem cobertura. A revisão independente confirmou a leitura limitada e a rejeição de JSON ambíguo.

## Operações manuais de lançamento em preparação

A worktree `gastos-idempotencia-lancamentos` prepara recibos e cancelamentos duráveis por dono para criação, edição e exclusão feitas pela interface atual. O POST existente compartilha a trava com o cancelamento e mantém compatibilidade com chaves e lançamentos legados. Edição e exclusão pela interface usam nova operação com revisão e repetição idempotente. Após resposta inconclusiva, a interface mantém lista e totais indisponíveis até recibo ou cancelamento conclusivo; armazena apenas UUID e compromisso criptográfico, e coordena abas.

Limites históricos dessa etapa: clientes antigos que usam os PUT/DELETE legados não recebem a nova garantia, pois permanecem disponíveis por compatibilidade. As associações de categoria e conta foram tratadas na etapa posterior descrita acima; seus endpoints legados continuam sem a garantia durável.

Cinco testes PostgreSQL sintéticos dirigidos passaram para compatibilidade, concorrência de criação/edição/exclusão com cancelamento e migração V20→V21. A revisão independente encontrou e confirmou a correção de uma pendência presa entre abas após rejeição inicial.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 143 testes Java, 61 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 952 mutações, com 806 eliminadas, três timeouts, 120 sobreviventes e 23 sem cobertura. As alterações finais afetaram somente JavaScript durante o portão; sintaxe e 61 testes JS foram repetidos após as correções.

## Relatório de faturas por vencimento em preparação

A worktree `gastos-relatorio-vencimento` apresenta faturas manuais cuja data informada de vencimento cai no mês selecionado. Cada linha mostra cartão, período e valor individual; zero e desconhecido são distintos. Não soma faturas, compras ou pagamentos e não afirma cobertura nem quitação. A consulta aplica filtro por proprietário e usa uma única leitura sem juntar itens ou pagamentos.

Enquanto uma operação financeira estiver pendente ou inconclusiva, o relatório fica indisponível; respostas antigas, após troca de mês ou logout, são descartadas. Um teste PostgreSQL sintético passou para fronteiras, ano máximo, valor máximo, proprietário e itens/pagamentos. A revisão independente não encontrou bloqueador.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 138 testes Java, 51 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 880 mutações, com 744 eliminadas, três timeouts, 111 sobreviventes e 22 sem cobertura.

## Pagamentos de fatura em preparação

Esta worktree permite associar explicitamente uma fatura a um ou mais lançamentos manuais existentes do tipo pagamento de fatura. Cada lançamento pode estar vinculado a uma única fatura ativa; a operação não cria lançamento nem soma pagamento às despesas. A interface apresenta cada pagamento por data e valor, sem somá-los nem inferir quitação ou saldo. Cobertura, encargos e estornos não são presumidos.

O vínculo é isolado por dono, tem recibo/cancelamento e bloqueia edição ou exclusão do lançamento até desvinculação. A migração V20 preserva os pagamentos legados sem associação. Quatro testes PostgreSQL dirigidos passaram para múltiplos pagamentos, concorrência, cancelamento e migração. A revisão independente não encontrou novo bloqueador.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 137 testes Java, 47 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 873 mutações, com 738 eliminadas, três timeouts, 110 sobreviventes e 22 sem cobertura. Os testes JavaScript foram repetidos após o acréscimo do cenário de logout.

## Cartões e faturas manuais em preparação

A worktree `gastos-faturas` prepara cartões por apelido e faturas com período e vencimento informados. O valor manual em BRL admite zero e desconhecido; a lista não presume cobertura completa, pagamento ou saldo. Períodos inclusivos do mesmo cartão não podem se sobrepor. Uma compra de cartão existente pode ser vinculada sem gerar lançamento ou alterar totais; antes de editar ou excluir a compra, é preciso desvinculá-la.

As operações usam UUID, recibo e cancelamento durável; o navegador guarda identificadores opacos e compromissos criptográficos, sem valores ou descrições em texto, e coordena abas. A seleção oferece compras do mês exibido. Cartões não têm vínculo com conta nesta fatia, e não há edição de cartão/fatura, quitação ou relatório por vencimento. Seis testes PostgreSQL sintéticos dirigidos passaram para isolamento, datas, valor desconhecido/zero, concorrência, vínculo e migração. A revisão independente identificou e confirmou correções para períodos sobrepostos e respostas perdidas.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 133 testes Java, 43 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 843 mutações, com 712 eliminadas, três timeouts, 106 sobreviventes e 22 sem cobertura.

## Vínculo de parcelas em preparação

A worktree `gastos-confirmar-parcelas` prepara o vínculo explícito de uma parcela prevista a uma compra de cartão já registrada, do mesmo usuário e valor. A data da parcela permanece uma referência e não limita a data da compra. O vínculo não cria lançamentos nem altera totais. Índices impedem vincular a mesma parcela ou lançamento duas vezes; o histórico preserva desvinculações. A edição e a exclusão de lançamento vinculado são bloqueadas até sua desvinculação explícita, sob a mesma trava.

O vínculo e sua remoção têm IDs estáveis para repetição. A interface guarda um identificador opaco e, para vinculação, um compromisso criptográfico dos IDs aleatórios e da revisão, sem armazenar descrição ou valor; usa trava entre abas e, durante resultado incerto, informa que o estado não está confirmado. Uma tentativa pendente pode ser cancelada por recibo durável que impede o PUT atrasado. A seleção oferece compras do mês exibido; a API aceita datas diferentes. Sete testes PostgreSQL sintéticos passaram para vínculo, isolamento, repetição, ABA, exclusão concorrente, disputa por lançamento, cancelamento, token e migração. A revisão independente confirmou o cancelamento serializado e as correções de recuperação.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 127 testes Java, 38 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 765 mutações, com 650 eliminadas, três timeouts, 90 sobreviventes e 22 sem cobertura.

## Parcelamento manual em preparação

Esta worktree prepara planos de compra parcelada como projeções BRL separadas dos lançamentos realizados. O valor total é distribuído em centavos: o quociente para todas as parcelas e um centavo adicional nas primeiras parcelas até esgotar o resto. A data é uma referência mensal informada, não vencimento de fatura; meses curtos usam o último dia e preservam a âncora para o mês seguinte. As projeções são recalculadas a partir dos dados atuais, inclusive para meses passados. A etapa seguinte adicionou o vínculo a lançamento descrito acima. Vínculo a fatura ainda não existe.

A migração V17 preserva instalações V16 e a criação é idempotente por usuário. Edição, desativação e confirmação foram adiadas: a revisão identificou que um PUT inconclusivo poderia terminar depois de uma leitura em outra sessão. Um token aleatório por dono e uma chave pendente, ambos opacos, são os únicos dados gravados no navegador para recuperar criação após recarga ou logout. Web Locks serializa envios entre abas da mesma origem; sem esse recurso ou acesso ao armazenamento o envio é bloqueado. Os dados originais devem ser novamente informados quando necessário. Não há garantia entre navegadores ou dispositivos distintos.

Cinco testes Java dirigidos passaram para rateio, calendário, API, criação concorrente e migração. A revisão independente identificou e confirmou correções nas corridas entre abas e no tratamento de rejeição conhecida.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 120 testes Java, 35 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 700 mutações, com 593 eliminadas, três timeouts, 85 sobreviventes e 19 sem cobertura.

## Recorrências mensais em preparação

A worktree `codex/recorrencias-mensais`, baseada em `127079a`, prepara regras manuais de receita e despesa previstas em BRL, separadas dos lançamentos realizados, sem criar movimentos automaticamente. Cada regra produz no máximo uma previsão por mês dentro do período informado. Para dias 29 a 31 em meses curtos, usa-se o último dia do mês sem alterar o dia original. A consulta recalcula todos os meses a partir das regras atuais, inclusive os passados; não constitui histórico de previsões.

As regras pertencem ao usuário, aceitam revisão otimista e usam chave idempotente na criação. A migração V16 cria a tabela sem preencher regras para dados existentes. Dois testes PostgreSQL sintéticos passaram para datas, propriedade, CSRF, idempotência e concorrência; outro passou para a migração V15→V16. A revisão independente identificou e confirmou correções de contexto do formulário e de repetição após resposta perdida.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 115 testes Java, 28 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 657 mutações, com 561 eliminadas, três timeouts, 74 sobreviventes e 19 sem cobertura.

## Orçamento mensal em preparação

A worktree `codex/orcamento-categorias`, baseada em `97986d6`, prepara limites mensais BRL por categoria exata. O limite da categoria principal considera apenas lançamentos diretamente nela. As subcategorias têm limites próprios. Um limite zero é diferente de ausência. Ao remover um limite, a revisão é preservada para evitar que uma escrita antiga sobrescreva um novo limite. Por isso, uma categoria com histórico de orçamento, inclusive removido, não pode ser excluída.

Gastos e limites são lidos no mesmo snapshot e os gastos reutilizam `MonthlyTotals`. A interface identifica se restam valores, se o limite foi atingido ou ultrapassado. Enquanto o resultado de alterações de orçamento, categoria ou lançamento for inconclusivo, o comparativo fica indisponível até leitura mensal posterior.

Três testes PostgreSQL sintéticos dirigidos passaram para V14–V15, propriedade, CSRF, limite zero, ausência, concorrência e histórico. Três testes de backup passaram com limite zero restaurado. A revisão independente identificou a necessidade de invalidar o comparativo durante escritas de lançamentos, corrigida com testes de POST, PUT e DELETE e respostas tardias.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 112 testes Java, 25 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 603 mutações, com 515 eliminadas, três timeouts, 67 sobreviventes e 18 sem cobertura.

## Gastos por categoria em preparação

A worktree `codex/relatorio-categorias`, baseada em `0f07190`, prepara um resumo mensal por categoria ou subcategoria. Despesas e compras no cartão seguem a mesma regra de `MonthlyTotals`, enquanto transferências, pagamentos de fatura e movimentos de investimento permanecem fora dos gastos. A categoria principal atribuída diretamente e suas subcategorias aparecem em linhas distintas, com uma linha para lançamentos não categorizados. O resumo cobre todos os lançamentos manuais do mês e não muda com os filtros da lista.

A consulta dos lançamentos e nomes usa um único SELECT por proprietário e mês. O teste PostgreSQL sintético cobriu soma, isolamento, datas de início e fim, exclusão lógica, renomeação, categorias, ausência de categoria e tipos fora dos gastos. A revisão independente identificou e confirmou a correção de relatório desatualizado após alteração de categoria inconclusiva.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 109 testes Java, 22 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 579 mutações, com 494 eliminadas, três timeouts, 64 sobreviventes e 18 sem cobertura.

## Validação de inteiros e presença em preparação

A worktree `codex/centavos-inteiros`, baseada em `2794cab`, aplica o deserializador estrito existente aos centavos e às revisões de lançamentos, categorias e contas. A configuração global já recusava números fracionários, mas aceitava strings numéricas. Os IDs em PUT de associação de conta, categoria e categoria principal agora precisam estar presentes. `null` explícito continua permitindo desvincular.

Antes da correção, testes sintéticos reproduziram aceitação de centavos como string com 201 e desvinculação por ID omitido com 204. Após a correção, os dois testes PostgreSQL passaram, cobrindo strings, frações, expoentes, booleanos, estouro de inteiro, propriedade, CSRF, `null` explícito e preservação dos dados. A revisão independente conferiu os clientes existentes e não identificou bloqueadores.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 108 testes Java, 20 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 576 mutações, com 492 eliminadas, três timeouts, 63 sobreviventes e 18 sem cobertura.

## Saldo manual por conta em preparação

A worktree `codex/saldo-manual`, baseada em `3a897b5`, prepara saldo declarado por conta ou carteira, em centavos inteiros BRL, com data de referência, origem manual e revisão otimista. O saldo pode ser zero ou negativo. Sem informação, permanece desconhecido. Lançamentos não alteram o saldo e não há soma entre contas. A V14 preserva contas existentes com saldo desconhecido.

Três testes PostgreSQL sintéticos dirigidos passaram para migração V13–V14, ausência, zero, valor negativo, CSRF, proprietário, validação e concorrência. O backup sintético restaurou valor negativo, data e revisão. A revisão independente levou a correções de data e de coerção JSON. O endpoint rejeita frações e texto numérico no valor e na revisão, e exige valor e data presentes, aceitando `null` explícito para remover o saldo.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1` após as correções. Passaram 106 testes Java, 20 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 576 mutações, com 492 eliminadas, três timeouts, 63 sobreviventes e 18 sem cobertura.

## Contas e carteiras manuais em preparação

A worktree `codex/contas-manuais`, baseada em `9eec43f`, prepara cadastro, renomeação e exclusão de contas e carteiras por proprietário. Nenhum saldo é calculado ou presumido. A API informa `UNKNOWN` e a interface mostra saldo desconhecido. A V13 preserva lançamentos antigos sem conta e protege associações com FK composta. A associação é separada da criação, usa revisão otimista e preserva a repetição idempotente. Uma conta com referências, inclusive a lançamentos excluídos logicamente, não pode ser excluída.

Três testes PostgreSQL sintéticos dirigidos passaram para atualização V12–V13, isolamento, CSRF, idempotência e associações concorrentes. O backup sintético restaurou uma conta associada. A revisão independente identificou e confirmou correções de concorrência na interface.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 103 testes Java, 18 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 550 mutações, com 471 eliminadas, três timeouts, 59 sobreviventes e 17 sem cobertura. A correção final afetou apenas JavaScript durante o portão. Sintaxe e 18 testes JS foram repetidos após a alteração.

## Subcategorias em preparação

A worktree `codex/subcategorias`, baseada em `58bbe97`, prepara categorias principais e subcategorias de um nível. A V12 mantém as categorias anteriores como raízes. A FK composta por proprietário impede pai de outro usuário e exclusão de categoria com filhos. A aplicação serializa alterações da hierarquia por proprietário e recusa ciclos e profundidade adicional. Alterações diretas no banco não passam por essa validação da aplicação.

Três testes PostgreSQL sintéticos passaram para atualização V11–V12, propriedade, recusa de ciclos, exclusão de pai, preservação de associação ao renomear e alterações concorrentes A→B e B→A. A revisão independente identificou e confirmou a correção de respostas fora de ordem na interface.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 100 testes Java, 14 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 524 mutações, com 447 eliminadas, três timeouts, 57 sobreviventes e 17 sem cobertura. A correção final alterou somente JavaScript durante o PIT. Os 14 testes JS foram repetidos após a alteração.

## Categorias manuais em preparação

A worktree `codex/categorias-gastos`, baseada em `c5adf5c`, prepara categorias por proprietário com criação, alteração de nome, exclusão e associação opcional a lançamentos. A V11 preserva lançamentos antigos sem categoria e usa chave estrangeira composta por proprietário. A associação altera a revisão do lançamento e é uma operação separada da criação, preservando o conteúdo usado na repetição idempotente. Categorias com referências, inclusive a lançamentos excluídos logicamente, não podem ser excluídas.

Testes sintéticos de API verificaram isolamento, CSRF, repetição da criação, revisão obsoleta, renomeação, recusa de exclusão em uso e duas atribuições concorrentes. Um teste de migração V10–V11 confirmou preservação de lançamento antigo sem categoria e recusa de associação a categoria de outro proprietário no banco. O backup e a restauração sintéticos preservaram a associação de categoria. A revisão independente identificou e motivou correções no carregamento separado e na incerteza de associação. Sua passagem final não identificou novo bloqueador.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1` com dados sintéticos. Passaram 97 testes Java, 12 JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 510 mutações, com 433 eliminadas, três timeouts, 56 sobreviventes e 18 sem cobertura. As correções finais afetaram somente JavaScript após o início do portão. A sintaxe e os 12 testes JavaScript foram repetidos após essas correções.

## Navegação mensal em preparação

Na worktree `codex/navegar-meses`, baseada em `0d60a0f`, botões de mês anterior e seguinte atualizam a seleção e reutilizam o carregamento e os filtros existentes. A navegação respeita janeiro de 0001 a dezembro de 9998, os limites da API. Os testes JavaScript cobrem troca de ano, extremos e mês ausente. Revisão independente conferiu limites, acessibilidade dos rótulos e descarte de respostas antigas.

O portão `pwsh -NoProfile -File scripts/verify.ps1` passou com 94 testes Java, nove JavaScript, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 488 mutações, com 414 eliminadas, três timeouts, 54 sobreviventes e 17 sem cobertura.

## Busca e filtro no mês em preparação

A worktree `codex/filtrar-lancamentos`, baseada em `84e57b1`, acrescenta busca por descrição e filtro por tipo na lista mensal já carregada. O resumo continua mostrando todos os lançamentos do mês. A lista informa quando nenhum item corresponde aos filtros, e a limpeza da sessão descarta os dados carregados e os filtros. A busca diferencia acentos.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1` com dados sintéticos. Passaram 94 testes Java, oito JavaScript, 15 verificações de prontidão e três testes de backup, além do PMD e build. O PIT registrou 488 mutações, com 414 eliminadas, três timeouts, 54 sobreviventes e 17 sem cobertura. Revisão independente conferiu filtros, troca de mês, respostas atrasadas, logout e totais.

## Edição de lançamentos em preparação

A edição manual está em preparação na branch local `codex/editar-movimentos`. O formulário permite alterar data, descrição, valor e tipo, com versão otimista. A API confere proprietário e recusa revisão antiga e lançamento com vínculo ativo de conciliação. A operação bloqueia a mesma linha que o vínculo usa para impedir intercalação indevida. A migração V10 preserva os dados originais das requisições existentes para que a repetição da criação use o conteúdo anterior à edição. Os centavos continuam inteiros.

Em PostgreSQL sintético, os testes direcionados de isolamento, CSRF, repetição da criação e exclusão, atualização concorrente e recusa de vínculo, e migração V9–V10 passaram. Outro teste manteve o vínculo sem commit enquanto a edição aguardava a trava. Depois do commit, a edição recusou a alteração e preservou o valor original. O primeiro teste de edição falhou antes da implementação e passou depois. A revisão independente identificou e acompanhou correções para concorrência na interface. A confirmação de espera no teste de vínculo usa tempo limitado e é evidência parcial.

O primeiro portão identificou que o teste de backup aplicava migrações em ordem lexicográfica, colocando V10 antes de V2. A ordenação foi corrigida para usar a versão numérica. `python scripts/backup/test_backup.py` passou com três testes sintéticos após a correção. A revisão identificou que os campos ficavam editáveis durante o PUT. Agora eles ficam desabilitados durante o envio, com verificação no teste JavaScript de resposta pendente.

O portão final `pwsh -NoProfile -File scripts/verify.ps1` passou com 94 testes Java, sete JS, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 488 mutações, com 410 eliminadas, sete timeouts, 54 sobreviventes e 17 sem cobertura. A mutação que removia a validação da edição foi eliminada após adicionar teste de PUT inválido. Em uma cópia temporária, retirar a restrição do proprietário da leitura bloqueante fez o teste de isolamento falhar, com status 204 em vez de 404. O formulário libera a trava antes de atualizar a lista, com teste de GET pendente.

## Validação do lançamento manual

O formulário apresenta a mensagem específica quando a descrição ou o valor falha na validação local. Quando o envio é iniciado e seu resultado não é confirmado, continua orientando a conferir a lista antes de alterar os dados, inclusive se uma validação local posterior falhar. A repetição do mesmo conteúdo conserva a chave de idempotência. Os testes de regressão do valor zero e do aviso anterior falharam antes das correções e passaram depois.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1` com dados sintéticos. Passaram 90 testes Java sem falhas ou pulos, seis testes JS, 15 verificações de prontidão, três testes de backup, PMD e build. O PIT registrou 474 mutações, com 400 eliminadas, quatro timeouts, 53 sobreviventes e 17 sem cobertura. A alteração JS foi ajustada durante a análise PIT e seus seis testes e a sintaxe foram repetidos após o ajuste. Uma revisão independente identificou a perda do aviso após falha de rede e o caso foi corrigido.

Atualizado em 2026-12-04. A base do piloto é `docs/fundacao`. Consulte `git status -sb` e `git log -1` para o estado atual.

## Piloto de CI e retomada em 2026-12-04

O dono autorizou um único commit, o envio de `codex/rodada-gastos` e o primeiro PR manual em rascunho para `docs/fundacao`. Antes do envio, a consulta ao GitHub confirmou a base em `6f2eb9cdc54a4ef6439fb566fa277fed58712c6d`, nenhum PR aberto e nenhuma branch remota do piloto. A [fila de rodadas](FILA_CODEX.json) está vazia. A agenda e a publicação recorrente continuam desativadas.

Na repetição antes do commit, `pwsh -NoProfile -File scripts/verify.ps1` terminou com código zero em Windows, Java 21.0.10 e Docker local. Os 11 XMLs do Surefire registraram 90 testes Java, sem falha, erro ou pulo. Passaram compilação, PMD, pacote, 3 testes JS, 15 verificações sintéticas de prontidão e 3 testes de backup com PostgreSQL 17 descartável. O XML do PIT contém 474 mutações, com 400 eliminadas, 3 timeouts, 54 sobreviventes e 17 sem cobertura. Os contêineres de teste foram removidos.

Na preparação, o workflow passou em `actionlint .github/workflows/ci.yml`. Antes do commit, o resumo do workflow reproduziu as contagens dos relatórios locais. A revisão independente exercitou o resumo com seis cenários sintéticos. O controle positivo somou duas suítes. Testes ausentes, pulados, com falha ou com erro e PIT vazio encerraram o processo com erro.

A descrição do [PR do piloto](https://github.com/thiagojosetj/acompanhamento-de-gastos/pulls?q=is%3Apr+head%3Acodex%2Frodada-gastos+base%3Adocs%2Ffundacao) é o registro do check hospedado em Ubuntu 24.04, com o SHA, o link do job e a situação da revisão no GitHub. Consulte esse registro ao retomar e aguarde a decisão de merge do dono. O [roteiro manual](PILOTO_CI.md) documenta a operação do piloto.

Dois agentes diferentes do implementador revisaram o diff e os testes. A revisão levantou um filtro de aprovação permissivo. Após a correção, rodamos o bloco de triagem da [coordenação](COORDENACAO.md#rodada-contínua) com a fila real vazia e com arquivos temporários de sugestão, aprovação ausente, falsa ou recusada e risco alto. Todos devolveram zero candidatos. Só o controle positivo fictício devolveu seu próprio ID. O SHA-256 combinado dos conteúdos versionados e novos da worktree, status, HEAD e branches permaneceu idêntico antes e depois. Nenhum item de simulação entrou na fila. Os revisores também conferiram os XMLs de Java e PIT e repetiram os ensaios de JS, prontidão e backup sintético.

## Pronto e verificado
Aplicativo manual local de usuário único em Java 21/Spring Boot 3.5.16 e PostgreSQL 17, com login/sessão, CSRF, isolamento por proprietário e migrações V1–V9. O perfil `remote` mantém o bind localhost e marca cookie de sessão Secure, testado via servidor HTTP real com banco sintético; o perfil não ativa rede remota por si só.

Backup manual autenticado/cifrado para fora do repositório, com restauração somente para banco novo. Três testes sintéticos em PostgreSQL/Docker verificam recuperação, senha incorreta, adulteração, ausência de sobrescrita, diretórios e watchdog; não há backup real agendado, cópia externa criada nem restauração real testada. Leia BACKUP.md, inclusive que timeout do cliente Docker não garante parar processo no contêiner e o destino pode ficar indeterminado.

Scripts opcionais preparam Tailscale Serve privado, com 15 checagens de pré-condições testadas localmente; Tailscale não está instalado nem configurado, HTTPS da tailnet e celular não foram testados. Não se demonstrou ausência de exposição pública nem permissões reais de rede. Leia ACESSO_REMOTO.md antes de qualquer ativação.

Adaptador Pluggy é restrito ao sandbox e interno, sem rota, importação operacional ou leitura de banco real. Um serviço de composição e persistência sintética é habilitado apenas em perfil específico, conforme a seção V9 abaixo. Efetua autenticação e coleta de contas/transações em HTTP simulado, pagina, verifica sandbox e estados e não trata valores ausentes como zero. Token da Pluggy tem privilégios potencialmente amplos, apesar dos métodos deste cliente serem de leitura. Ainda não há consentimento operacional, guarda operacional de credenciais, conciliação completa, sandbox real ou validação por instituição; ver PLUGGY.md e INTEGRACOES.md.

## Portão e revisão de 2026-12-01
`pwsh -NoProfile -File scripts/verify.ps1`: 36 testes Java, 3 JavaScript, 15 verificações de acesso remoto e 3 testes Python/PostgreSQL passaram; compilação com avisos como erro, PMD sobre produção e JAR concluídos. PIT gerou 177 mutações: 151 KILLED, 2 TIMED_OUT, 22 SURVIVED, 2 NO_COVERAGE; PIT apresenta 153 como detectadas somando timeouts. Sobreviventes incluem limites de paginação, cancelamento do subscriber e limites exatos; quatro apenas mudam representações redigidas para texto vazio. Não tratar resultado PIT como garantia de segurança ou cobertura total. O PIT detectou alterações na operação de limite de resposta e na validação de texto obrigatório. Em cópias sintéticas isoladas, o coordenador confirmou que os testes detectam mutações na proteção de sandbox, validação de moeda BRL, proteção da pasta de backup e condição de cookie seguro. Portão não testa ACL Windows de backup, HTTPS real, dispositivo real nem integração com provedor. Ferramentas emitem avisos sobre Mockito e plugin Spring opcional do PIT.

Revisões independentes de domínio, privacidade/dados e experiência/build identificaram e levaram a correções de moeda, limites, timeout e logs do conector, caminhos de backup, timeout de processo e identidade/cookie de sessão remota. Os testes não substituem auditoria externa. O processo e contêineres de teste desta etapa foram encerrados.

## Revalidação em 2026-12-02

Na branch `docs/fundacao`, partindo de `ba7ad39` e árvore limpa, `python scripts/backup/test_backup.py` passou 3 testes sintéticos após iniciar o Docker Desktop; a primeira tentativa executou 0 testes porque o daemon estava parado. `pwsh -NoProfile -File scripts/remote/readiness.Tests.ps1` passou 15 verificações locais. O Tailscale não foi encontrado no PATH. Não houve restauração de cópia real, teste em celular ou conexão bancária. Estas verificações não repetiram o portão completo nem PIT; os números acima são da etapa anterior. Revisão realizada pelo coordenador, sem revisor independente nesta revalidação. Nenhuma alteração de código ou esquema.

## Incremento de proteção do sandbox em 2026-12-02

O cliente rejeita respostas JSON com campos duplicados; um teste sintético demonstrou que indicadores `isSandbox` contraditórios eram aceitos antes da alteração e agora interrompem a coleta antes das contas. Nenhuma integração real ou rota foi habilitada. `pwsh -NoProfile -File scripts/verify.ps1` passou: 37 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes sintéticos de backup; compilação, PMD e pacote de produção concluídos. PIT gerou 177 mutações: 151 KILLED, 2 TIMED_OUT, 22 SURVIVED e 2 NO_COVERAGE; o relatório contabiliza os timeouts entre 153 detectadas. A execução anterior ao ajuste, com a proteção ausente, confirmou que o novo teste falha; isso exercita a remoção dessa proteção, não substitui mutações das demais regras. Revisão adversarial pelo próprio coordenador, em passagens de domínio, privacidade e operação, sem revisor independente: respostas ambíguas falham fechadas e não exibem conteúdo; o teste usa somente dados sintéticos. Continuam as limitações de PIT, ACL, rede e provedor descritas acima.

## Política preliminar de consentimento em 2026-12-02

`ConsentReadPolicy` avalia evidências separadas de autorização local, da aplicação no provedor e bancária, vinculadas ao ator e à fonte e dentro da validade; desconhecido, pendente e revogado negam. É uma função isolada, não autentica suas entradas e não está ligada ao cliente ou a uma rota. Não implementa armazenamento, consentimento operacional, revogação efetiva ou proteção contra corridas. O contrato proposto para credenciais e conciliação e seus limites está em [INTEGRACAO_SEGURA.md](INTEGRACAO_SEGURA.md). Não há nova migração nem uso de dados reais.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: 41 testes Java, 3 JavaScript, 15 verificações de acesso remoto e 3 testes sintéticos de backup passaram; PMD, compilação e pacote de produção concluídos. PIT: 195 mutações, 168 KILLED, 2 TIMED_OUT, 23 SURVIVED e 2 NO_COVERAGE (relatório inclui timeouts nas 170 detectadas). Na política de consentimento, 17 de 18 foram KILLED; a sobrevivente troca `toString` redigido por texto vazio. A suíte inicial não compilou antes de existir a API; não foi demonstrado ciclo de falha de asserção para toda regra nova. Revisão adversarial própria, sem revisor independente: a decisão é insuficiente sem dados confiáveis, tratamento de revogação concorrente e checagem de autorização no ponto de uso; por isso continua isolada. Os testes não comprovam integração real, guarda de segredos nem recuperação real.

## Estrutura inicial de reconciliação em 2026-12-02

A migração V4 acrescenta fontes e capturas mínimas e vínculos com lançamentos manuais, sem importação, armazenamento de dados de provedor ou interface. Restrições compostas impedem referências entre proprietários e um índice impede dois vínculos ativos para uma captura; o registro anterior pode ser desativado. A estrutura não substitui autorização no servidor, não garante histórico imutável nem protege contra vincular lançamento excluído. Idempotência, concorrência de fluxo, decisões auditáveis e dados reais continuam pendentes; ver [DATABASE.md](DATABASE.md) e [INTEGRACAO_SEGURA.md](INTEGRACAO_SEGURA.md).

`pwsh -NoProfile -File scripts/verify.ps1` passou: 42 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes de backup; PMD e build concluídos. O teste de migração verificou atualização de V3 com dados sintéticos, referências cruzadas, unicidade e reversão; o teste de backup aplicou V1–V4 a banco sintético e verificou vínculo e índice após restauração. A primeira execução do teste de migração falhou pela ausência das tabelas. Em cópia temporária, a remoção do índice de vínculo ativo causou a falha esperada do teste; PIT não modifica SQL. PIT Java gerou 195 mutações: 168 KILLED, 2 TIMED_OUT, 23 SURVIVED, 2 NO_COVERAGE. Revisão adversarial pelo coordenador, sem revisão independente; restauração real, concorrência de aplicação e integração real não foram testadas.

## Operações internas de vínculo em 2026-12-02

O repositório interno permite vincular e desvincular uma captura e lançamento do mesmo proprietário. A criação bloqueia o lançamento vivo durante a transação; a exclusão lógica fecha seus vínculos ativos na mesma transação. Não há rota, autenticação do argumento, captura de dados, revisão na interface ou trilha imutável; não utilizar como fluxo operacional. O teste sintético cobre proprietário incorreto, repetição, reversão, lançamento excluído e uma corrida entre vínculo e exclusão, sem comprovar todas as intercalações.

`pwsh -NoProfile -File scripts/verify.ps1` passou: 44 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes sintéticos de backup; PMD e build concluídos. PIT gerou 203 mutações: 175 KILLED, 2 TIMED_OUT, 24 SURVIVED e 2 NO_COVERAGE. No repositório de conciliação, 6 de 7 foram KILLED; a sobrevivente altera para null o valor de uma linha cuja existência, não conteúdo, é usada. As 3 mutações no método de exclusão foram KILLED. O primeiro teste não compilou antes da classe existir; não se demonstrou falha de asserção antes da implementação. Revisão adversarial pelo coordenador sem revisor independente; APIs futuras devem derivar o proprietário do principal e validar revisão, e os testes não cobrem todos os cenários de concorrência ou dados reais.

## Primitiva experimental de credenciais em 2026-12-02

`CredentialCipher` prepara cifragem autenticada AES-256-GCM com nonce aleatório, contexto de proprietário/fonte/versão e chave `SecretKeySpec` fornecida externamente. É isolada: não existe cofre, persistência, autenticação, antirreplay, limite de uso de chave, rotação, revogação ou recuperação operacional; não usar com credenciais reais. A chave e texto claro podem permanecer em memória Java. Riscos e pré-requisitos em [INTEGRACAO_SEGURA.md](INTEGRACAO_SEGURA.md). Nenhuma migração ou conexão real.

`pwsh -NoProfile -File scripts/verify.ps1` passou: 49 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes sintéticos de backup; PMD e build concluídos. PIT: 245 mutações, 216 KILLED, 2 TIMED_OUT, 25 SURVIVED e 2 NO_COVERAGE; o relatório soma timeouts em 218 detectadas. Na cifra, 41 de 42 foram KILLED; a sobrevivente remove a limpeza da cópia temporária da chave, efeito não verificado pelos testes e sem garantia de apagar todas as cópias em Java. O teste adversarial de chave não reconhecida falhou antes da correção; os testes de nomes de mesmo comprimento e chave não reconhecida na leitura eliminaram mutações antes sobreviventes. Revisão adversarial pelo coordenador, sem revisor independente ou auditoria criptográfica. A recuperação testada usa chave sintética disponível em outra instância, não recuperação de cofre ou máquina.

## Revogação local preparada em 2026-12-02

V5 acrescenta à fonte consentimento local negado por padrão, geração e validade; a atualização de V4 preserva fontes e as deixa desativadas. `LocalConsentRepository` aceita concessão com geração esperada e prazo futuro, incrementa a geração ao conceder ou revogar e bloqueia a fonte para inserir captura mínima somente com geração e validade atuais. A verificação é repetida na inserção. O teste sintético manteve a revogação não confirmada enquanto a gravação aguardava e verificou recusa após confirmação; uma concessão renovada não autoriza trabalho de geração antiga. Isso não autentica o usuário nem prova consentimento do provedor ou do banco, não cancela chamadas externas, não guarda evidência auditável e não está ligado ao cliente ou a uma rota. A restauração real continua pendente.

`pwsh -NoProfile -File scripts/verify.ps1` passou: 52 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes sintéticos de backup, inclusive restauração da V5; PMD e build concluídos. PIT: 258 mutações, 227 KILLED, 2 TIMED_OUT, 27 SURVIVED e 2 NO_COVERAGE. No repositório local foram 11 KILLED e 2 SURVIVED: retorno de linha não usado e retorno da inserção alterado para true, não detectado quando o prazo vence entre as duas verificações. Em cópia isolada, remover as comparações de geração do SQL fez o teste de trabalho antigo falhar. A prova de concorrência não cobre todas as intercalações. Revisão adversarial pelo coordenador, sem revisor independente.

A pedido do usuário, AGENTS.md, COORDENACAO.md e PROMPT_COORDENADOR.md agora registram a atualização contínua de preferências de trabalho pertinentes, com evidência e sem dados pessoais; também registram o pedido de prompt para próximo chat após implementações.

## Captura idempotente sintética em 2026-12-02

A migração V6 adiciona campos opcionais de identidade de conta e registro, centavos assinados, BRL, data e estado à captura, preservando valores desconhecidos nas linhas anteriores. A identidade é única por proprietário, fonte, conta e registro; sem as duas chaves não há deduplicação. O repositório interno bloqueia a fonte e verifica geração e prazo de consentimento local, retorna repetição quando os campos armazenados coincidem e conflito sem sobrescrever quando diferem. Não existe importação do provedor, roteamento, autorização de usuário ou lançamento automático. O escopo dos IDs da Pluggy, proteção dos dados em repouso, versões de registro, conflito auditável e reconciliação entre fontes ainda exigem desenho e validação; os campos não armazenados não são comparados.

`pwsh -NoProfile -File scripts/verify.ps1` passou: 56 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes de backup sintético; PMD e build concluídos. Incluiu atualização V5 para V6, restauração da estrutura e índice, repetição, conflito, valor desconhecido versus zero e concorrência sintética. PIT: 294 mutações, 257 KILLED, 2 TIMED_OUT, 31 SURVIVED e 4 NO_COVERAGE. No repositório de captura: 30 KILLED, 4 SURVIVED e 2 NO_COVERAGE; entre estes, a expiração entre as verificações não foi exercitada e uma alteração de limite da geração permaneceu. Em cópia isolada, remover o índice de identidade causou duplicação e falha do teste. A primeira suíte não compilou antes da classe existir; não foi demonstrado ciclo de asserção vermelha para toda regra. Revisão adversarial do coordenador, sem revisor independente; a prova de concorrência não cobre todas as intercalações.

## Revisão interna de divergências em 2026-12-02

V7 registra, para uma identidade externa existente com campos divergentes, os valores recebidos e uma referência à captura original sem sobrescrevê-la. A mesma combinação de divergência não cria outra linha; retorna conflito mesmo depois de marcada como vista. O repositório interno lista divergências abertas e vistas por proprietário, registra eventos de marcar como vista e reabrir em transação com geração esperada e permite consultar o histórico. Marcar como vista não aplica a mudança financeira. Sem rota, autenticação do proprietário pelo repositório, interface, paginação, solução financeira, retenção, proteção em repouso ou trilha imutável contra acesso direto ao banco. Uma colisão de UUID interno sem correspondência externa retorna conflito sem evento; o chamador futuro precisa tratá-la. A trava serializa revogação local, mas o prazo pode vencer entre checagem e retorno ou antes do commit; não há garantia absoluta no instante da expiração.

`pwsh -NoProfile -File scripts/verify.ps1` passou: 60 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes de backup sintético; PMD e build concluídos. Cobriu atualização V6–V7, restauração, repetição da divergência, isolamento, rollback e concorrência sintética de revisão. PIT: 330 mutações, 288 KILLED, 2 TIMED_OUT, 32 SURVIVED e 8 NO_COVERAGE. Na revisão: 24 KILLED, 1 SURVIVED e 1 NO_COVERAGE, ambos envolvendo retorno redigido; no repositório de captura: 37 KILLED, 4 SURVIVED e 5 NO_COVERAGE, incluindo falhas e expiração não exercitadas. Em cópia isolada, remover a comparação da geração da decisão fez o teste de revisão desatualizada falhar. A primeira suíte não compilou antes das classes existirem; nem toda regra teve asserção vermelha demonstrada. Revisão estática independente e coordenador identificaram e documentaram os limites de colisão e expiração; nenhum teste de dados reais ou auditoria externa foi feito.

## Guarda sintética de credenciais em 2026-12-02

V8 prepara envelopes cifrados por proprietário e fonte, sem chave no PostgreSQL, e reservas históricas de nonce vinculadas ao envelope por chave estrangeira. O repositório interno cria, lê, rotaciona, desativa e substitui envelopes com revisão, trava de fonte e verificação local de consentimento; desativação funciona após revogação. Substituição exige geração local posterior e versão numérica maior, mas não prova novo consentimento informado, chave diferente ou revogação da credencial anterior no provedor. O chamador deve autenticar o proprietário. Resultados vazios ou falsos têm causas diferentes; bytes já entregues não são recolhidos. Não há rota, cofre externo, proteção contra rollback, limite de uso por chave, trilha auditável do ciclo, retenção nem integração real. Versão de chave não prova chave exclusiva; restaurar banco antigo pode reintroduzir estado revogado. Veja [INTEGRACAO_SEGURA.md](INTEGRACAO_SEGURA.md) e [BACKUP.md](BACKUP.md).

`pwsh -NoProfile -File scripts/verify.ps1` passou: 66 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes sintéticos de backup; PMD e build concluídos. Incluiu atualização V7–V8, isolamento e transposição de fonte, corrupção, concorrência, revogação, substituição e recuperação de envelope com chave sintética fora do banco. A recuperação de cofre ou chave real não foi testada. PIT: 412 mutações, 347 KILLED, 2 TIMED_OUT, 48 SURVIVED e 15 NO_COVERAGE; no repositório da guarda, 59 KILLED, 16 SURVIVED e 7 NO_COVERAGE, incluindo limpeza de buffers, colisão de nonce no fluxo do repositório e casos de expiração sem teste específico. Em cópias isoladas, remover a trava da fonte e a FK de nonce fez os testes correspondentes falharem. Uma falha sintética antes do commit confirmou que a ordem revisada de fechamento de recursos não deixou o teste preso. A revisão estática independente identificou limites de nonce, rollback, substituição, retornos ambíguos e um risco de travamento dos testes; este último foi corrigido e reavaliado. Não houve auditoria criptográfica externa ou dados reais.

## Ensaio sintético de composição em 2026-12-02

`SyntheticBatchService` processa até 1.000 registros em uma transação, sob trava da fonte, geração de consentimento local e principal autenticado correspondente. Só é registrado com `synthetic-integration` e sem `remote`; o perfil não prova que entradas sejam sintéticas. Lista vazia retorna estado inconclusivo, registros sem identidade são contados e podem duplicar, e o resultado de gravação não comprova cobertura. Falha ou negação reverte capturas e divergências do lote; conflitos identificados ficam para revisão. Não há chamada HTTP dentro da transação. A expiração pode ocorrer antes do commit e a trava pode atrasar revogação.

Um teste monta manualmente guarda sintética, servidor HTTP loopback fictício e lote; verificou repetição, conflito, falha HTTP após contas e recusa de gravação quando a revogação local ocorre durante a leitura. Data e estado do provedor fictício não são inferidos como confirmados. A composição existe apenas no teste: o cliente não está ligado automaticamente ao banco. A autenticação adicionada cobre apenas o lote, não a leitura anterior do cofre ou o vínculo entre proprietário, fonte e item; evidências de banco/provedor, cofre operacional e validação de IDs reais continuam pendentes. Nenhum dado real ou sandbox real foi consultado.

`pwsh -NoProfile -File scripts/verify.ps1` passou: 75 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes sintéticos de backup; PMD e build concluídos. O teste do limite exato de 1.000 usa dublês; rollback de capturas e conflitos usa PostgreSQL sintético. PIT: 443 mutações, 374 KILLED, 2 TIMED_OUT, 50 SURVIVED e 17 NO_COVERAGE; no serviço de lote, 21 KILLED e 1 NO_COVERAGE, relativo a texto redigido. Em cópias isoladas, remover restrição de perfil, comparação do principal ou transação do lote fez os testes correspondentes falharem. A revisão estática independente identificou e levou a correções no limite de cópia, verificação da credencial fictícia e falha HTTP; não executou testes. Sem auditoria externa ou validação real.

## Próximos passos e armadilhas
Antes de dados reais: executar backup e teste de restauração com dados próprios em diretório privado, preservar senha e cópias externas; configurar tailnet e testar HTTPS, autorização e isolamento com celular real; validar políticas e custos; desenhar guarda e revogação de credenciais, vinculação de usuário/consentimento e reconciliação de fontes. Não usar Funnel nem tornar o servidor ou PostgreSQL públicos. Alterar APP_USERNAME muda identidade proprietária. Sem edição, categorias, PWA/offline, MFA, recuperação de conta ou hospedagem gerenciada.


## Vínculo e fluxo sintético V9 em 2026-12-02

A V9 preserva fontes existentes sem vinculá-las automaticamente e prepara um vínculo de proprietário, fonte e item para o ensaio sintético. O serviço interno aceita apenas principal autenticado correspondente, fonte com consentimento local vigente e vínculo previamente registrado. A leitura usa endereço literal 127.0.0.1, sem proxy ou redirecionamento, fora de transação; a gravação volta a bloquear a fonte e verifica consentimento, vínculo, versão e revisão da credencial. Revogação local, desativação ou rotação durante a leitura impedem a gravação posterior nos testes sintéticos. Não se recolhem bytes já enviados e o prazo pode expirar antes do commit. Datas e estado permanecem desconhecidos; um lote vazio não comprova ausência de dados.

A associação é protegida pelo fluxo da aplicação e por restrições de referência/unicidade, mas alterações diretas no banco podem modificá-la. Identificadores são gravados em texto claro, sem validação de titularidade real. O perfil sintético não prova que as entradas sejam fictícias; não há rota, cofre operacional, consentimento externo nem conexão real. Ainda é necessária proteção de dados em repouso, validação da semântica de IDs, auditoria e recuperação real antes de uso com informações financeiras.

A revisão estática independente identificou a necessidade de conferir a revisão da credencial e de autenticar também chamadas diretas ao serviço de gravação; ambas foram corrigidas antes do portão. Em cópias isoladas, remover a autenticação do serviço ou a FK composta da V9 fez falhar os testes correspondentes. Remover isoladamente a condição de credencial ativa ou a comparação de revisão sobreviveu ao teste de desativação porque a operação normal altera ambos; remover as duas em conjunto fez o teste falhar. Isso não demonstra cobertura independente dessas condições. O primeiro teste do fluxo não compilou antes da classe existir; não se demonstrou falha de asserção inicial para todos os cenários. O primeiro portão final parou no PMD por proibir IP fixo; a exceção foi limitada aos dois pontos onde o endereço literal é intencional.

Portão final `pwsh -NoProfile -File scripts/verify.ps1`: 85 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes de backup sintético passaram; compilação, PMD e pacote de produção concluídos. PIT gerou 474 mutações: 400 KILLED, 3 TIMED_OUT, 54 SURVIVED e 17 NO_COVERAGE; o resumo inclui os 3 timeouts entre 403 detectadas. No fluxo V9, 20 foram KILLED, 1 TIMED_OUT e 2 SURVIVED; no lote vinculado, 4 KILLED e 1 SURVIVED. A primeira análise deixou sobreviver a remoção da autenticação em `bind`; após acrescentar teste, a mutação foi KILLED no portão final. Uma sobrevivente remove a limpeza do buffer de credencial, que os testes não verificam; outras substituem valores de linhas cuja existência é usada. Os resultados não são garantia de segurança. A restauração testada é sintética, assim como o HTTP e todas as credenciais de teste; não houve conexão, backup ou recuperação real.


## Continuidade entre chats em 2026-12-02

Naquela data, o usuário pediu um prompt específico ao concluir o objetivo, o registro das pendências e a consulta ao chat anterior. A regra então vigente permitia arquivar um antecessor identificado e inativo. Em 2026-12-04, o usuário restringiu esse arquivamento à troca confirmada no projeto correto, conforme [AGENTS.md](../AGENTS.md). A etapa de 2026-12-02 foi somente documental, com revisão das instruções e `git diff --check`.

## Revalidação de continuidade em 2026-12-03

O chat anterior foi identificado pelo conteúdo e diretório do projeto, consultado e arquivado após confirmação de estado inativo. Suas prioridades de backup, acesso privado e integração sintética permanecem refletidas neste documento. A árvore estava limpa na branch `docs/fundacao`, no commit `93b72aa`.

`python scripts/backup/test_backup.py` passou 3 testes sintéticos; `pwsh -NoProfile -File scripts/remote/readiness.Tests.ps1` passou 15 verificações locais. Não se repetiu o portão completo nem PIT, e não houve alteração de código ou esquema. A recuperação real, cópia externa e validação de acesso HTTPS pelo celular continuam pendentes. Próximo passo autorizado: aprofundar a preparação sintética de segurança, consentimento e reconciliação; executar backup e recuperação reais somente com os recursos e a participação necessários, fora do repositório.

## Testes isolados de credencial V9 em 2026-12-03

Dois testes sintéticos verificam separadamente que a gravação vinculada recusa credencial desativada com revisão igual e credencial ativa com revisão alterada e mesma versão de chave. Alterações diretas no banco criam estados controlados para isolar as condições; isso não demonstra que esses estados sejam produzidos pelo fluxo normal nem valida todas as corridas. Nenhuma mudança de código de produção, esquema, integração real ou acesso remoto foi feita.

O primeiro portão falhou porque o teste de desativação não preenchia `disabled_consent_revision`, exigida pela restrição da V8; após corrigir o arranjo, `pwsh -NoProfile -File scripts/verify.ps1` passou com 87 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes sintéticos de backup, PMD e build. PIT gerou 474 mutações: 400 KILLED, 3 TIMED_OUT, 54 SURVIVED e 17 NO_COVERAGE; o resumo inclui os timeouts entre as 403 detectadas. Em cópias isoladas, remover somente a condição de credencial ativa e remover somente a comparação de revisão produziram, respectivamente, falha de asserção nos novos testes. PIT não altera SQL. A revisão adversarial foi realizada pelo coordenador, sem revisor independente; os testes não provam segurança operacional nem garantem o instante de expiração do consentimento.

Para backup real, continuam necessários destino privado fora do repositório, senha preservada separadamente, cópia externa e restauração em banco novo com conferência privada. Acesso pelo celular depende da instalação e configuração do Tailscale pelo titular, revisão das permissões, HTTPS e teste em dispositivo; nenhuma dessas ações foi realizada. Consulte BACKUP.md e ACESSO_REMOTO.md antes de operar.

## Continuidade e preferência de interface em 2026-12-03

O chat anterior “Avance o próximo passo autorizado” foi lido e seu resultado confere com o commit 276a731 e com este estado. O usuário solicitou uma opção clicável para criar um chat com a mensagem no mesmo projeto quando for recomendada a troca. A preferência foi registrada em AGENTS.md; a disponibilidade do botão depende da interface, não do Markdown. A ferramenta de criação de chat aceita projeto e prompt, mediante pedido explícito, mas não foi demonstrado botão com essa ação.

O chat anterior foi arquivado após confirmação de que estava inativo.

## Estados bancários na política sintética em 2026-12-03

O teste da política preliminar agora verifica separadamente a recusa de evidência bancária revogada, pendente e desconhecida. A política continua isolada, não autentica evidências nem implementa consentimento operacional. Não houve alteração de produção ou esquema.

`pwsh -NoProfile -File scripts/verify.ps1` passou: 87 testes Java, 3 JavaScript, 15 verificações remotas locais e 3 testes de backup sintético; PMD e build de produção concluídos. PIT: 474 mutações, 400 KILLED, 3 TIMED_OUT, 54 SURVIVED e 17 NO_COVERAGE; a política teve 17 KILLED e 1 SURVIVED. Os novos casos testam comportamento existente e não passaram por ciclo de falha anterior; PIT não distingue se cada estado adicional foi necessário para matar uma mutação. Revisão adversarial pelo coordenador, sem revisor independente: as evidências são fornecidas pelo chamador, não comprovam autorização externa, e os testes não verificam revogação operacional ou corridas. Backup e acesso reais continuam pendentes.

## Continuidade do coordenador em 2026-12-03

O chat de origem “Coordenar próximo incremento” foi consultado e estava inativo. Seu resultado confere com o commit a707a5b e mantém autorizada a preparação sintética; backup e acesso reais continuam sujeitos aos recursos e verificações documentados.

O chat de origem foi arquivado após confirmação do estado inativo.

## Item não vinculado no lote sintético em 2026-12-03

Um teste sintético com PostgreSQL verifica que o lote rejeita um item diferente do vinculado à fonte, mesmo com credencial e consentimento locais válidos. Não houve alteração de produção ou esquema. O caso verifica comportamento existente, sem falha anterior demonstrada; usa lote vazio e não comprova todas as intercalações ou titularidade real. PIT não altera a condição SQL e não foi feita mutação manual dessa condição nesta etapa.

`pwsh -NoProfile -File scripts/verify.ps1` passou: 88 testes Java, 3 JavaScript, 15 verificações locais de acesso remoto e 3 testes sintéticos de backup; PMD e build concluídos. PIT gerou 474 mutações: 399 KILLED, 4 TIMED_OUT, 54 SURVIVED e 17 NO_COVERAGE; o resumo inclui os timeouts entre 403 detectadas. Em SyntheticBoundBatch houve 4 KILLED e 1 SURVIVED. Revisão adversarial pelo coordenador, sem revisor independente: a exceção mostra a recusa deste caso, mas o teste não valida consentimento externo, dados reais ou segurança operacional. Backup e acesso reais continuam pendentes.

## Regra de arquivamento em 2026-12-04

A retomada começou com a árvore limpa no commit `128ce30` de `docs/fundacao`. O relato do chat anterior sobre o teste com lote vazio confere com esse commit. Por preferência explícita do usuário, só o sucessor criado pelo Codex mediante pedido de troca pode arquivar a origem inativa, após conferir a criação e o projeto dos dois chats. Nesta retomada, a consulta confirmou o projeto pelo cadastro e o trabalho anterior pelo histórico. Ambos os chats permaneceram abertos.

Validação documental com revisão independente e `git diff --check`. Os 11 links locais nos quatro documentos revisados resolvem para arquivos existentes. Foram conferidos os cenários de retomada manual, origem ativa, projeto incorreto e criação pendente. A validação usou consultas ao cadastro e ao histórico, sem executar uma troca real.

## Lote com registro sintético em 2026-12-04

O teste anterior com lote vazio continua na suíte. O novo teste usa o mesmo registro fictício de −1234 centavos em BRL, com o mesmo proprietário, fonte e consentimento. A primeira chamada usa um item sem vínculo e deixa a fonte com zero capturas no PostgreSQL. A segunda usa o item vinculado e grava exatamente uma captura com o valor esperado. A mudança atingiu somente o teste e a documentação.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`. Passaram 89 testes Java, 3 JavaScript, 15 verificações locais de acesso remoto e 3 testes sintéticos de backup. O PMD e o build de produção passaram. Das 474 mutações do PIT, 400 foram eliminadas, 3 expiraram por tempo, 54 sobreviveram e 17 ficaram sem cobertura. Em `SyntheticBoundBatch`, 4 foram eliminadas e 1 sobreviveu ao alterar um valor de linha que o método usa apenas para conferir a existência do vínculo.

Como o PIT não modifica SQL, o coordenador também executou os dois testes em uma cópia isolada com uma condição que recusava todos os itens. O teste de lote vazio passou. O teste novo detectou a alteração exatamente na tentativa de gravar com o item vinculado. A revisão independente confirmou o alcance do ensaio no banco sintético de uma única fonte.

A preparação sintética de consentimento e reconciliação continua autorizada. Como próximo incremento, sugere-se testar um item já vinculado a outra fonte do mesmo proprietário e conferir as capturas das duas fontes. Backup real, acesso HTTPS no celular e conexão com um provedor continuam pendentes das condições documentadas.

## Novos chats no projeto correto em 2026-12-04

Preferência explícita do usuário: todo novo chat criado a pedido para este repositório deve pertencer ao projeto **Projeto acompanhamento de gastos** no Codex. O guia, o prompt e o handover orientam confirmar pasta, host e vínculo. Se não houver cadastro inequívoco, o prompt deve ser oferecido para abertura dentro do projeto correto.

Validação documental: `git diff --check`, revisão de referências e consulta ao cadastro e à listagem de chats. A pasta do repositório teve uma correspondência no host local, distinta do projeto da pasta pai, e o vínculo de um chat existente foi confirmado. A verificação do destino foi feita por consulta. A próxima retomada pode continuar a preparação sintética já autorizada conforme as limitações acima.

## Item vinculado a outra fonte do mesmo usuário em 2026-12-04

A etapa começou em `2375962`, com `docs/fundacao` sincronizada e a árvore limpa. O teste anterior cobria um item desconhecido. O novo teste usa dois itens vinculados a fontes distintas do mesmo proprietário, ambas ativas e com as mesmas revisões de consentimento local e credencial. A retomada ocorreu neste chat e preservou o anterior.

Na preparação, a fonte A recebeu um registro fictício de −1234 centavos em BRL. A tentativa de enviar o lote do item de B para A foi recusada. Consultas ao PostgreSQL encontraram somente o registro original em A e nenhuma captura em B. Ao reenviar o mesmo lote para B, A conservou seu registro e B passou a ter exatamente uma captura de −5678 centavos em BRL. A revisão independente conferiu os vínculos, os controles positivos e as leituras por proprietário e fonte. O ensaio cobre chamadas sequenciais ao serviço interno com dados sintéticos. A mudança atingiu o teste e a documentação.

O portão `pwsh -NoProfile -File scripts/verify.ps1` passou com 90 testes Java, 3 JavaScript, 15 verificações locais de acesso remoto, 3 testes sintéticos de backup, PMD e build de produção. O XML do PIT registrou 474 mutações, com 400 eliminadas, 3 encerradas por tempo, 54 sobreviventes e 17 sem cobertura. Em `SyntheticBoundBatch`, quatro foram eliminadas e uma sobreviveu ao mudar o valor de uma linha cuja existência é usada na checagem. O PIT atua no bytecode Java.

Em uma cópia temporária, o coordenador acrescentou à consulta de vínculo uma condição SQL que exigia exatamente uma fonte vinculada por proprietário. Com PostgreSQL de teste, executou `mvn -o -B -f backend/pom.xml '-Dtest=SandboxFlowIntegrationTest#onlyTheBoundItemCanStoreTheSamePopulatedBatch+itemBoundToAnotherSourceOfTheSameOwnerCannotWriteHere' test`. O teste com uma fonte passou e o de duas fontes detectou a recusa indevida na primeira gravação legítima.

A preparação sintética de reconciliação segue autorizada. Sugere-se testar a reimportação depois de gravar a mesma chave externa de conta e registro nas duas fontes. Repetir o valor original em A e enviar um valor alterado para B. Conferir a repetição em A, uma única divergência ligada à captura de B e os valores originais preservados nas duas fontes.

### Trabalho local: importação CSV própria

Na worktree isolada sobre `8c13423`, a importação de texto manual usa formato próprio, prévia e confirmação atômica com IDs estáveis por dono; V23 acrescenta os vínculos. Não há suporte afirmado a formatos bancários nem conciliação com outros lançamentos. O protocolo reutiliza recibo/cancelamento de operações do ledger; detalhes e limitações estão em [DATABASE.md](DATABASE.md). A revisão independente encontrou e verificou a correção do reconhecimento de importações pendentes; não encontrou novo bloqueador. A prévia e os testes usam exclusivamente dados sintéticos.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: 159 testes Java, 67 JavaScript, 15 verificações de prontidão e três testes de backup/restauração passaram, assim como PMD e build. O XML do PIT registrou 1.066 mutações: 915 KILLED, três TIMED_OUT, 124 SURVIVED e 24 NO_COVERAGE. A contagem resumida do PIT inclui os timeouts entre as detectadas. A migração V22→V23 e corridas de importação e cancelamento foram exercitadas em PostgreSQL sintético. Os incrementos posteriores à base remota continuam locais; integrar exige observar as autorizações de publicação vigentes.

### Trabalho local: vínculo de transferências próprias

A worktree isolada baseada em `ef3d3b6` prepara V24, vínculo explícito e reversível entre dois lançamentos `OWN_TRANSFER` de mesmo valor e contas distintas. Preserva histórico e bloqueia alteração ou exclusão dos lados vinculados. Não infere sentido nem saldo. Há paginação, recibos/cancelamento e testes sintéticos; os limites de concorrência entre páginas estão em [DATABASE.md](DATABASE.md). A revisão independente identificou a necessidade de paginação, corrigida com testes além de 200 registros; também revisou travas e recuperação. Paginação não é snapshot entre páginas, e a gestão legada de contas não possui recibo durável após troca de aba ou sessão.

O primeiro portão falhou no teste V22→V23 que aplicava também V24; os alvos das duas migrações foram fixados explicitamente e a classe completa de migrações passou. Na repetição, `pwsh -NoProfile -File scripts/verify.ps1` passou com 166 testes Java, 72 JavaScript, 15 verificações de prontidão, três testes de backup/restauração sintéticos, PMD e build. O XML do PIT registrou 1.136 mutações: 982 KILLED, três TIMED_OUT, 127 SURVIVED e 24 NO_COVERAGE. A contagem resumida inclui os timeouts entre as detectadas. O trabalho permanece local; a integração depende das autorizações de publicação vigentes.

### Trabalho local: operações duráveis de contas

A worktree isolada sobre `f90d484` prepara V25 com revisão de metadados, recibos e cancelamento para criação, edição, exclusão e saldo manual na interface. As rotas antigas permanecem disponíveis sem as mesmas garantias; veja [DATABASE.md](DATABASE.md). A revisão independente verificou as travas, recibos e o compromisso HMAC por dono; apontou uma imprecisão documental sobre resolução por recibo conclusivo, corrigida e testada. O HMAC reduz testes offline por quem obtém apenas o armazenamento do navegador, mas não protege contra acesso ao banco/backup ou sessão autorizada; não há rotação multiversão e outros fluxos ainda usam hash simples.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: 175 testes Java, 83 JavaScript, 15 verificações de prontidão e três testes de backup/restauração sintéticos passaram, assim como PMD e build. O XML PIT registrou 1.224 mutações: 1.054 KILLED, três TIMED_OUT, 142 SURVIVED e 25 NO_COVERAGE. A contagem resumida inclui os timeouts entre as detectadas. A V24→V25 e a restauração da chave foram exercitadas em PostgreSQL sintético. O trabalho permanece local e a integração depende das autorizações de publicação vigentes.

### Trabalho local: estornos manuais

A worktree isolada baseada em `2427bf3` prepara V26 para estornos explícitos, parciais e reversíveis de despesas ou compras, com teto sob trava e histórico. Totais, categorias e orçamentos mostram o líquido na data do estorno, inclusive negativo; faturas, pagamentos, parcelas e saldos não são alterados automaticamente. O fluxo usa recibos e HMAC de domínio próprio. Detalhes e limites em [DATABASE.md](DATABASE.md). A revisão independente identificou risco de reenvio involuntário após resposta perdida e retenção de categoria histórica; ambos foram tratados e cobertos por testes. O histórico desfeito é preservado e não entra nos totais. A paginação não é snapshot entre consultas.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: 189 testes Java, 89 JavaScript, 15 verificações de prontidão e três testes sintéticos de backup/restauração passaram, assim como PMD e build. O XML PIT registrou 1.318 mutações: 1.129 KILLED, três TIMED_OUT, 150 SURVIVED e 36 NO_COVERAGE. A contagem resumida inclui os timeouts entre as detectadas. Foram exercitados em PostgreSQL sintético parciais concorrentes, rollback, V25→V26, histórico e preservação de fatura/parcela. O trabalho permanece local; a integração depende das autorizações de publicação vigentes.

### Trabalho local: evolução mensal

A worktree isolada baseada em `a29c0f2` prepara relatório manual de até 12 meses, incluindo estornos na data própria e distinguindo ausência de registros de zero. O endpoint usa snapshot único e centavos em strings para apresentação exata; detalhes e limites em [DATABASE.md](DATABASE.md). A revisão independente identificou carregamento preso após leitura invalidada e falha tardia; a correção foi reconferida e testada. Não há migração de esquema. A leitura é manual, não garante cobertura financeira completa nem sincronização instantânea entre dispositivos.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: 193 testes Java, 97 JavaScript, 15 verificações de prontidão e três testes sintéticos de backup/restauração passaram, assim como PMD e build. O XML PIT registrou 1.339 mutações: 1.147 KILLED, três TIMED_OUT, 151 SURVIVED e 38 NO_COVERAGE. A contagem resumida inclui os timeouts entre as detectadas. Testes sintéticos cobriram snapshot, fronteiras de ano e centavos acima do limite exato de Number. O trabalho permanece local; a integração depende das autorizações de publicação vigentes.

### Ensaio sintético de usabilidade

Na worktree isolada, o acesso e uma despesa sintética de R$ 100,00 foram observados no Edge desktop, com o mesmo valor no resumo e na evolução. O controle de navegador interrompeu o ensaio antes do estorno, da recarga e da avaliação em 360 px; essas etapas continuam pendentes. Os controles de estorno foram reorganizados, a ajuda do valor associada ao campo e o caminho ao cancelamento esclarecido; a consulta da evolução aceita envio pelo formulário. O registro de estorno permanece por botão explícito. A revisão independente conferiu a semântica e o acesso ao cancelamento; não houve verificação visual das correções. O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: 193 testes Java, 99 JavaScript, 15 verificações de prontidão, três testes sintéticos de backup/restauração, PMD e build passaram. O XML PIT registrou 1.339 mutações: 1.147 KILLED, três TIMED_OUT, 151 SURVIVED e 38 NO_COVERAGE; o resumo inclui os timeouts entre as detectadas. A inspeção visual em 360 px, o estorno e a recarga em navegador seguem pendentes. Nenhuma publicação foi feita.

### Metas financeiras manuais (alterações locais ainda em validação)

A proposta armazena alvo positivo em centavos BRL e progresso manual opcional com data; ausência não equivale a zero, e o progresso pode superar o alvo. Prazo é informado, não indica atingimento. Não são calculados depósitos, saldos ou percentuais. A V27 preserva uma fotografia por revisão, inclusive ao arquivar ou reativar; a interface inicial mostra somente a fotografia atual. O envio usa compromisso HMAC por proprietário e recibo cancelável. Continuidade em outra aba vale para a mesma origem e navegador, não sincronização instantânea entre dispositivos. A edição de dados anteriores e a visualização do histórico ainda não estão disponíveis.

A migração V26→V27, reaplicação e fluxo sintético de criação, edição, idempotência, CSRF e proprietário foram testados pontualmente. A restauração sintética por `pg_dump`/`psql` preservou a meta, revisões e valores acima do limite exato de `Number`; o utilitário de backup criptografado foi posteriormente exercitado no portão final descrito abaixo.

Ensaios dirigidos posteriores também cobriram concorrência de duas edições na mesma revisão e disputa entre criação e cancelamento, ambos em PostgreSQL sintético. O conjunto JavaScript passou 104 testes, incluindo valor exato acima de `Number`, resposta perdida e rejeição de reenvio divergente, sessão encerrada e rascunho preservado. A revisão final e o resultado do portão estão descritos abaixo.

Revisão adversarial independente por leitura concluída após proteger rascunhos em todos os campos; nenhum novo bloqueador foi identificado nessa passagem. A avaliação visual em navegador continua pendente.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: 199 testes Java, 104 JavaScript, 15 verificações de prontidão, três testes sintéticos de backup criptografado/restauração, PMD e build passaram. O XML PIT registrou 1.405 mutações: 1.206 KILLED, três TIMED_OUT, 157 SURVIVED e 39 NO_COVERAGE; o resumo inclui os timeouts entre as detectadas. O backup sintético incluiu metas, revisões e recibo. O trabalho permanece local; a integração depende das autorizações de publicação vigentes.

### Histórico de metas (alterações locais em validação)

Cada página mostra fotografias por revisão, ordenadas por cursor decrescente, inclusive estados arquivados, valores exatos em centavos e progresso desconhecido distinto de zero. A data de registro é apresentada em UTC; prazo e data de progresso são datas civis. A leitura usa o proprietário autenticado e não coloca nomes na URL. Respostas tardias são descartadas após mudança de sessão, seleção ou operação conhecida; pendências compartilhadas do ledger, faturas e parcelas bloqueiam a visualização no mesmo navegador. Mutações de categoria, orçamento e recorrências conhecidas na sessão também a bloqueiam; uma resposta perdida nesses fluxos legados mantém o bloqueio até sair da sessão. Rotas legadas de recorrência/categoria não têm recibo durável em todos os casos; após resultado perdido e logout ou recarga, não é possível garantir sua detecção, nem sincronização instantânea entre dispositivos.

Testes dirigidos sintéticos cobriram 25 revisões em duas páginas, inserção entre páginas, dono, valores acima de `Number`, datas UTC, 401/404, cursor inválido e respostas tardias. A suíte JavaScript passou 111 testes, incluindo resposta perdida e rejeição conhecida em categoria e orçamento. A revisão independente identificou e acompanhou correções de respostas perdidas em categoria, orçamento e categoria-pai; não encontrou novo bloqueador. O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: 200 testes Java, 111 JavaScript, 15 verificações de prontidão, três testes sintéticos de backup/restauração, PMD e build passaram. O XML PIT registrou 1.414 mutações: 1.214 KILLED, três TIMED_OUT, 158 SURVIVED e 39 NO_COVERAGE; o resumo inclui os timeouts entre as detectadas. Não houve validação visual; sem publicação.

### Orçamento durável (alterações locais em validação)

A V28 acrescenta reserva inerte e recibo cancelável às alterações de orçamento. Zero continua distinto de remoção, e a revisão do tombstone evita ABA. O conteúdo reservado no servidor é acessível somente ao dono, removido após aplicação/cancelamento e preservado no backup enquanto pendente. No navegador ficam UUID, mês, UUID de categoria, revisão e HMAC, sem valor ou nome. A perda da sessão antes de a reserva chegar ao servidor pode perder o rascunho, mas não executar o orçamento; a rota legada continua sem garantia de recibo. Não há garantia de sincronização instantânea entre dispositivos.

Testes dirigidos cobriram criação/retry, remoção e tombstone, owner/CSRF, cancelamento e disputa com reserva, migração V27→V28/reaplicação, recuperação de resposta perdida e preservação de campo editado. A revisão final e o portão completo são registrados abaixo; sem publicação.

A revisão adversarial por leitura não apontou novo bloqueador. Passaram 114 testes JavaScript, parser estrito, PostgreSQL sintético dirigido (incluindo disputa legado/durável e rollback antes de recibo), migração V27→V28/reaplicação e teste dirigido de backup criptografado/restauração. A avaliação visual ainda falta. A reserva pode não existir se a sessão terminar antes de ela chegar ao servidor; nessa janela o rascunho pode ser perdido, mas não houve aplicação.

O coordenador executou `pwsh -NoProfile -File scripts/verify.ps1`: 207 testes Java, 114 JavaScript, 15 verificações de prontidão, três testes sintéticos de backup criptografado/restauração, PMD e build passaram. O XML PIT registrou 1.472 mutações: 1.264 KILLED, três TIMED_OUT, 163 SURVIVED e 42 NO_COVERAGE; o resumo inclui timeouts entre as detectadas. A integração dos incrementos permanece sujeita às autorizações de publicação vigentes.

### Categorias duráveis (alterações locais em validação)

A V29 acrescenta revisão também para mudanças legadas, reserva/recibo cancelável e tombstones permanentes de identidades para impedir reutilização após exclusão. A interface recupera a reserva do dono sem guardar nome no navegador e preserva alterações digitadas durante o envio; rejeições conclusivas são diferenciadas de resposta perdida. Antes de a reserva chegar ao servidor, uma sessão interrompida pode perder o rascunho, sem aplicar alteração. Clientes legados não têm garantia de recibo ou CAS; o registro e a chave permanecem sujeitos ao acesso ao banco/backup e a sincronização não é instantânea entre dispositivos.

Testes sintéticos dirigidos passaram para migração V28→V29/reaplicação, identidade e rollback ao falhar criação, concorrência hierárquica e com rename legado, referência impeditiva, cancelamento e tentativa tardia, isolamento, parser estrito e backup criptografado. A suíte JavaScript passou 119 testes, incluindo rascunho, perda de resposta, logout e disputa entre abas. Revisão independente por leitura sem novo bloqueador nessa etapa; a avaliação visual continua pendente.

Correção isolada de colisão de UUID: guardas na mesma trava impedem reservas de famílias diferentes ou lançamento legado com o mesmo identificador; os escritores do ledger também recusam uma reserva de outra família. Recibo conclusivo de ação distinta libera a chave local verificada sem apagar rascunho. Testes sintéticos dirigidos cobriram concorrência, retry, cancelamento, colisão legada e migração V9→V22→V29; a correção foi integrada antes do portão final descrito abaixo.

Portão final após integrar a correção: `pwsh -NoProfile -File scripts/verify.ps1` passou com 217 testes Java, 120 JavaScript, 15 verificações de prontidão, três testes sintéticos de backup/restauração, PMD e build. O XML PIT registrou 1.568 mutações: 1.329 KILLED, oito TIMED_OUT, 177 SURVIVED e 54 NO_COVERAGE; o resumo inclui timeouts entre as detectadas. A revisão acumulada foi dirigida, sem afirmar auditoria de segurança exaustiva. A verificação visual de estorno, recarga e viewport de 360 pixels continua pendente.
