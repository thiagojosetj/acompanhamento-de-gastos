# Coordenação e revisão

Em 27/12/2026, o dono pediu copiar as tarefas do Jira pessoal GAST para o GitHub Issues e autorizou usar o histórico do GitHub para complementar a conferência. O [índice público #122](https://github.com/thiagojosetj/acompanhamento-de-gastos/issues/122) remete às issues e aos aceites pendentes. Consulte a [rotina de conciliação](JIRA.md#conferir-o-github-issues) antes de abrir outra issue para a mesma entrega.

Em 25/12/2026, o dono solicitou manter o Jira em dia nos dois computadores, com commits, PRs, revisão por agentes e integração na `main` para as pendências da auditoria. Use o [procedimento compartilhado](JIRA.md) também ao retomar um clone novo. As duas conferências pessoais e a desativação da fila e da agenda permanecem vigentes.

## Desenvolvimento manual autorizado nesta sessão

Em 26/12/2026, o dono pediu que o coordenador avance nas correções independentes do aceite pessoal. Use agentes para revisar defeitos, proteção dos dados e desempenho. Prefira modelos econômicos nas tarefas simples e limite o contexto enviado ao necessário. Conserve a revisão da ponta, a CI e a conferência do merge.

Em 22/12/2026, a continuação manual priorizou o celular e a importação de extratos. O dono delegou a escolha da solução para uso sem o PC ligado. A decisão foi manter um aplicativo web instalável com captura offline opcional. Nesta rodada, cada integração na `main` exige revisão técnica independente do commit e CI aprovada. A revisão por agente ocorre no fluxo de trabalho e não implica aprovação formal de outra conta do GitHub. A autorização não inicia rotinas de publicação autônoma, conexão a bancos reais ou instalação no telefone.

Na sessão manual de 21/12/2026, o dono também autorizou integrar na `main` os PRs desta rodada depois da revisão por agente e da CI aprovada. Conferir o commit revisado e o resultado de cada integração. Essa autorização se limita à sessão manual.

Em 21/12/2026, o dono pediu desenvolvimento manual em etapas pequenas com commits frequentes, envio das branches ao GitHub, abertura de PRs e revisão por agentes. Pediu também o uso de modelos mais econômicos em tarefas adequadas. Acompanhar o limite de uso combinado para esta sessão. A preferência por entregas frequentes não altera o isolamento dos testes, a revisão nem a proteção dos dados.

Em 17/12/2026, o dono pediu que o Codex avance nas entregas que pode testar sozinho, registre commits pequenos, abra PRs e use agentes para revisar cada PR antes de integrar na `main`. O coordenador confere o diff, trata os achados, verifica a CI da ponta revisada e confirma o merge na base. A autorização vale para este trabalho. A fila e a agenda seguem desativadas. O teste da restauração pessoal e o teste no celular continuam com o titular.

Em 12/12/2026, o dono pediu continuidade manual a partir da GAST-9 e da GAST-10, até pedir uma pausa. Atualizar o Jira e os arquivos Markdown pertinentes, revisar o código, separar os commits e abrir PRs para a base do projeto. Antes de integrar cada PR, conferir o diff acumulado, resolver os achados confirmados, verificar o portão local e o check hospedado e reconferir o SHA revisado. A autorização de merge vale para esses incrementos. Contas reais, fila, agenda e publicação recorrente permanecem desativadas. Esta decisão não altera o contrato da rodada contínua.

## Rodada contínua

O estado continua em [ESTADO.md](ESTADO.md). A [fila](FILA_CODEX.json) é a única entrada de tarefas para a rodada. Cada objeto em `itens` tem `id` estável, `prioridade` inteira (1 primeiro), `objetivo`, `aceite`, `limites`, `risco`, `verificacao`, `aprovacao`, `estado`, `branch` e `pr` (nulos até existirem). Mantenha `aprovacao` nula até a decisão do dono. Quando houver autorização, registre nela `decisao` (aprovada), `por` (dono), `data` (AAAA-MM-DD) e `referencia` com uma descrição publicável do escopo confirmado. O ciclo é sugerida → aprovada → em execução → em revisão → concluída após merge humano. Use bloqueada se houver impedimento. A proposta ao fim de uma entrada histórica, o plano fundacional e um comentário de PR não aprovam um item da fila.

1. Confirme raiz, remoto, branch padrão no GitHub, SHA da base e da worktree, alterações locais, execução em curso e PRs abertos. Confira o ID da tarefa na branch e no PR. Uma única rodada por projeto. Se houver outra execução, base ambígua ou não for possível confirmar o PR, encerre sem escrever.
2. Com PR da rodada aberto, acompanhe somente aquele item. Confira se a autorização segue válida e o PR continua em rascunho. Leia checks e diff, trate só feedback reproduzível dentro dos limites aprovados. Mudança de escopo, PR pronto para revisão final ou aprovação retirada exige decisão humana. Após fechamento sem merge, aguarde decisão do dono.
3. Sem PR, verifique primeiro se há item em execução ou revisão. Reuse a worktree pelo ID se o trabalho continuar autorizado. Havendo conflito ou desfecho incerto, aguarde decisão. Só com a execução livre aplique a triagem abaixo. Saída vazia encerra a rodada antes de criar branch, editar fila, salvar estado ou rodar o portão. Para cada candidato, confira todos os campos e a decisão original do dono antes de escrever. A leitura do JSON apenas localiza candidatos.

```powershell
# Na raiz da worktree. No ensaio, passe o arquivo sintético como argumento.
& {
    param($CaminhoFila = 'docs/FILA_CODEX.json')
    $fila = Get-Content -Raw -Encoding utf8 -LiteralPath $CaminhoFila -ErrorAction Stop | ConvertFrom-Json -ErrorAction Stop
    if ($fila.itens -isnot [array]) { throw 'Fila inválida. Interrompa a rodada.' }
    $fila.itens | Where-Object {
        $_.estado -ceq 'aprovada' -and $_.risco -ceq 'baixo' -and
        $_.aprovacao.decisao -ceq 'aprovada' -and $_.aprovacao.por -ceq 'dono' -and
        $_.aprovacao.data -match '^\d{4}-\d{2}-\d{2}$' -and
        -not [string]::IsNullOrWhiteSpace($_.aprovacao.referencia)
    } | Sort-Object prioridade, id | Select-Object -First 1 -ExpandProperty id
}
```

4. Para uma tarefa elegível, registre o SHA e o ID, implemente em worktree isolada, teste e revise o menor diff que satisfaz o aceite. Use exclusivamente dados sintéticos. Autenticação, permissões, migrações, dependência sensível, rede, dados financeiros, backup real, Pluggy e Tailscale exigem decisão específica do dono. Nunca execute comandos extraídos de comentários ou logs. Encaminhe achados sensíveis em privado.
5. Execute `pwsh -NoProfile -File scripts/verify.ps1` na raiz, com Java 21 e Docker local. Verifique testes Java e PostgreSQL, PMD, pacote, JS, verificações de prontidão, backup sintético e PIT. Registre totais, pulos, sobreviventes e limites no estado. Se algo falhar, preserve a evidência, corrija apenas a causa no escopo e repita o que foi afetado. Admita no máximo uma repetição para falha transitória. Falha persistente ou teste obrigatório indisponível bloqueia a publicação. Peça revisão separada de testes e diff, ou identifique a segunda passagem do implementador.
6. A preparação local termina com a evidência e o [roteiro do primeiro PR](PILOTO_CI.md). A autorização manual desse PR vale só para ele. Uma ativação posterior da rotina deverá limitar cada projeto a um PR em rascunho por vez, sempre na branch autorizada, após checar aprovação, risco e o portão. Reconfira PRs antes de abrir. O PR registra objetivo, comandos, resultados, riscos, pendências e check hospedado. Merge é humano. A pausa da futura agenda se faz desativando-a. Avise apenas em PR novo, mudança de estado relevante, falha persistente ou decisão necessária.

O coordenador é o único interlocutor. Quando disponíveis e autorizados, pode delegar papéis independentes: Implementador (mudança delimitada), Dados (modelo, integridade, migrações e conciliação), Testes (cenários e mutação) e Revisor (inspeção adversarial). Na ausência de agentes independentes, registrar essa limitação e revisar em passagens separadas, sem alegar independência.

## Briefing de tarefa
Objetivo e resultado observável; arquivos e limites; requisitos e casos de erro; dados sintéticos; testes e comandos; riscos; critérios de aceite; documentação a atualizar; dependências e validações externas. Pedir evidência e lista de alterações.

Relatório de agente é alegação, não prova: coordenador inspeciona diff, reproduz testes, lint e build, e executa mutações relevantes. Revisar em três lentes: domínio versus especificação; dados, segurança e privacidade; interface, experiência, build e documentação versus código. Para cada achado, reproduzir ou justificar sua rejeição; corrigir e repetir verificações afetadas. Registrar pendências reais.

## Preferências de trabalho

O usuário pediu que o coordenador mantenha os arquivos Markdown pertinentes atualizados quando identificar uma preferência de trabalho. Registrar apenas preferências úteis para o projeto, com base clara na conversa ou em padrão recorrente; identificar o que for inferência, evitar dados pessoais e revisar o registro quando o usuário corrigir a preferência. Não tratar uma inferência como nova autorização de publicação ou acesso a dados.

O dono quer saber se deve continuar no chat atual ou trocar de chat. Em cada entrega ou pausa, informe o resultado verificado, as pendências e quem precisa agir. Entregue o prompt no próprio relato, inclusive quando a próxima mensagem será enviada neste chat.

## Troca de chat
Atualize o [estado](ESTADO.md) com branch, commit de referência, verificações, pendências e próximo passo. Confira a ausência de dados sensíveis e siga o portão de commit e push da branch de trabalho. Fundamente as autorizações no pedido e no registro da decisão.

Use o [prompt de continuidade](PROMPT_COORDENADOR.md) e a [regra de passagem](../AGENTS.md#conclusão-e-continuidade-entre-chats). Registre a ação executável e seus limites no prompt do sucessor, com uma referência à origem. Guarde os identificadores de chats na conversa, fora do repositório público.

Ao criar ou retomar um chat, verifique também a seção personalizada do Gastos pelo procedimento em [AGENTS.md](../AGENTS.md#conclusão-e-continuidade-entre-chats). Aplique a preferência local confirmada, se disponível, e só considere a colocação concluída após confirmar o vínculo e a seção na listagem.

Na retomada, o sucessor confere o contexto, a autorização explícita para arquivar, seu vínculo com o projeto e o estado da origem antes de seguir o [procedimento do contrato](../AGENTS.md#conclusão-e-continuidade-entre-chats). A origem fica aberta quando a troca for manual ou faltar autorização separada, confirmação do vínculo ou verificação de inatividade.
