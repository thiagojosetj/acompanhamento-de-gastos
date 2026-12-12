# Plano: revisão, rejeição e histórico sintéticos

> Em 12/12/2026, a GAST-9 e a GAST-11 passaram pelo portão local. O merge depende da revisão e da verificação hospedada. Contas reais, agenda, fila e publicação recorrente permanecem desativadas. O plano não autoriza credenciais reais nem prova consentimento bancário.

## Objetivo e avaliação

Permitir que uma pessoa autenticada examine capturas fictícias separadas do livro manual, entenda dúvidas e divergências, escolha vincular ou rejeitar e possa desfazer suas decisões. Registrar prospectivamente a troca de item para que A → B → A não apague a troca. Capturas anteriores à V31 continuam sem item comprovado. Nenhuma decisão transforma valores desconhecidos em confirmados ou cria lançamentos automaticamente.

Na base `0fdcbd2`, `SyntheticReconciliation` é um serviço interno com perfil `synthetic-integration & !remote`; não há rota nem tela. V31 grava a rejeição ativa sem reversão e associa item apenas a capturas novas. `synthetic_source_bindings` guarda somente o item corrente. A comparação atual não detecta troca seguida de retorno sem leitura; a troca pode impedir inclusive desvincular. O leitor pessoal descarta data e estado e as evidências são fictícias. O perfil, sozinho, não prova que os dados são fictícios nem que a aplicação é acessível apenas em loopback.

## Alternativas e decisões

- **Histórico:** sobrescrever o estado perde trocas e decisões; usar eventos versionados e estado corrente com revisão otimista na mesma transação. Não inventar eventos anteriores: indicar histórico desconhecido. O histórico não protege contra administrador ou restauração de backup antigo.
- **Reversão:** excluir a rejeição isoladamente apagaria a decisão; usar transição explícita com histórico e revisão esperada. Preservar rejeições existentes como anteriores ao histórico, sem inventar motivo ou autor adicional.
- **Interface:** controles no painel comum poderiam sugerir disponibilidade real. Usar área experimental separada, com rota e dados em ambiente sintético dedicado e loopback, negando acesso quando não comprovado. Uma simulação estática seria segura, mas não exercitaria a jornada persistente. A tela não integra bancos nem permite escolher endpoints ou credenciais.

## Incrementos e critérios

### 1. Reabrir rejeição sintética

A [GAST-9](https://tjprojects.atlassian.net/browse/GAST-9) cobre a reabertura e o histórico. A [GAST-11](https://tjprojects.atlassian.net/browse/GAST-11) trata os envios após mudança de autorização identificados na revisão da série. Consultar as evidências no [estado](ESTADO.md) antes do merge.

Contrato de implementação da GAST-9: `SyntheticReconciliation.reject(owner, source, item, capture, expectedRevision)` e `reopen(owner, source, item, capture, expectedRevision)` retornam `boolean`; vínculo e desvínculo também exigem revisão esperada. Cada decisão bem-sucedida incrementa a mesma revisão e registra evento; exclusão manual registra `UNLINK_DELETED`, diferente de desfazimento explícito. `rejectionState(owner, source, item, capture)` devolve revisão e estado após autenticação e validação da origem. `synthetic_capture_provenance` recebe revisão inicial zero; `synthetic_decision_events` guarda `(owner_id, capture_id, revision, action, decided_at)`. Proveniências V31 têm histórico anterior desconhecido, sem eventos inventados. Os caminhos de vínculo travam manual antes da fonte; exclusão trava as fontes na mesma ordem antes de alterar vínculos. Revisão negativa ou no limite de `BIGINT` impede decisões sintéticas; a saturação não impede exclusão manual, mas marca histórico incompleto. A escrita do evento participa da transação. Remover assinaturas antigas sem revisão para impedir retry obsoleto.

- Criar migração versionada não destrutiva para histórico e revisão, preservando instalação V31 e rejeições existentes sem fabricar eventos passados. Registrar rejeitar e reabrir atomicamente sob travas da fonte e captura.
- Exigir principal autenticado, dono, fonte, item, captura e revisão esperada. Reabrir remove somente rejeição ativa, mantendo histórico. Repetição ou revisão obsoleta não pode apagar rejeição posterior; falha entre estado e evento reverte ambos. Não editar lançamentos manuais.
- Testar outro principal e dono, captura ausente, duplicata, revisão antiga, disputa rejeitar/reabrir/vincular, rollback induzido, histórico, atualização de instalação V31 e backup/restauração sintéticos. Manter bloqueio de item inconsistente até existir revisão específica.

### 2. Histórico de item e revisão da mudança

Investigação inicial: `SyntheticBoundBatch` compara apenas o item corrente; `SyntheticPersonalEvidence.current` também compara o ID, sem geração. Se A mudar para B e retornar a A durante o HTTP, ambas as comparações podem aceitar a fotografia antiga. Uma geração monotônica deve ser capturada antes da requisição e revalidada sob a trava da fonte e do vínculo antes de gravar; a mesma geração precisa fazer parte das evidências para que a evidência de A anterior à troca não volte a valer automaticamente. O histórico será prospectivo e a migração deverá marcar a origem anterior como desconhecida. Testes que alteram o item diretamente no banco precisam ser revistos para verificar que o mecanismo aprovado registra cada transição ou recusa a escrita; nem um gatilho protege contra administrador que o desative.

Próxima tarefa: [GAST-10](https://tjprojects.atlassian.net/browse/GAST-10), dependente da conclusão da GAST-9. O contrato proposto é: (1) adicionar geração monotônica ao vínculo da fonte e histórico de alterações sem inventar passado; (2) ler item e geração juntos antes do HTTP; (3) validar ambos sob trava no lote; (4) associar evidências novas à geração e recusar evidências anteriores sem geração até serem renovadas; (5) associar novas capturas à geração, preservando as anteriores como desconhecidas. Uma mudança de item deve incrementar a geração de forma atômica inclusive nos caminhos de teste que atualizam o vínculo, ou ser recusada fora de uma operação controlada; não permitir sobrescrever a geração ou transbordá-la. A revisão de origem e a decisão do usuário permanecem separadas da alteração do item. Avaliar trava e falha transacional antes de escolher o mecanismo; um gatilho pode garantir cobertura das escritas comuns, mas não protege contra um administrador.

Revisão independente do plano: o índice V6 identifica captura por dono, fonte, conta e registro, sem geração. Antes de chamar uma colisão de repetição ou divergência, conferir a geração: uma colisão de geração diferente ou desconhecida deve ser recusada ou colocada em revisão sem sobrescrever nem afirmar repetição. Testar payload igual e divergente, inclusive legado. A geração deve resistir à remoção seguida de recriação do vínculo, por exemplo proibindo essa remoção ou mantendo a versão durável na fonte; testar também escrita direta da geração, saturação e falha do evento. Aplicar a comparação de geração ao leitor sandbox, ao pessoal, às evidências e às decisões; a revisão da captura isolada não invalida uma decisão enfileirada antes de A → B → A. Exigir também a geração esperada ou demonstrar invalidação equivalente, inclusive após revisão da origem. Desvincular com segurança pode ter contrato próprio sem presumir equivalência de itens. Observar a ordem de travas porque um gatilho que adquire fonte após vínculo pode provocar impasse. A revisão foi estática e ainda não demonstra a implementação.

- Criar gerações de vínculo por dono e fonte, com troca autenticada serializada; registrar item anterior e novo, revisão e instante sem valores ou credenciais em logs. Capturas futuras apontam para a geração efetiva; capturas antigas mantêm proveniência limitada. A → B → A permanece detectável e leitura iniciada antes da troca não grava depois, mesmo com retorno ao ID anterior.
- Mudança exige revisão explícita versionada; a decisão não prova equivalência nem transfere capturas de geração. Permitir desfazer vínculo manual anterior sem afirmar equivalência, sob autorização e serialização. Não apagar dados automaticamente.
- Testar A → B → A durante leitura, concorrência, dois donos/fontes, revisões antigas, retomada, duplicatas, rollback, migração com vínculos existentes e restauração. Alteração direta do banco não é prova confiável de origem.

### 3. Interface de revisão separada

- Criar consultas paginadas e decisões com identidade da sessão, autorização em cada operação, CSRF nas alterações e `no-store`; nunca aceitar dono do navegador. Habilitar somente em ambiente sintético dedicado comprovadamente local: perfil sintético, remoto ausente, bind loopback e banco de teste isolado. Negar inicialização ou acesso quando isso não puder ser comprovado. Rota, dados de demonstração e tela ausentes no perfil normal/remoto.
- Mostrar origem sintética, valores em centavos com moeda sem ponto flutuante, data/estado desconhecidos, divergência e estado de rejeição/vínculo. Permitir escolher manualmente lançamento do dono, rejeitar, reabrir e desfazer; não inferir correspondência nem alterar totais ao capturar. Indicar histórico/proveniência desconhecidos e bloquear ações sem evidência. Não guardar credenciais, tokens ou IDs externos no navegador ou logs.
- Testar 360 px, teclado, nomes acessíveis, estados vazio/carregando/erro, respostas perdidas, repetição com revisão, conflito entre abas, expiração de sessão e recarga sem duplicar decisão; testar paginação limitada, dois usuários e ausência de endpoints no perfil remoto/normal. Demonstrar que transferência própria, compra e pagamento de fatura não são somados por inferência.

## Portão e riscos

Cada incremento tem tarefa Jira própria, testes relevantes, migração e restauração sintética quando houver esquema, PMD, build e revisão adversarial. Executar `pwsh -NoProfile -File scripts/verify.ps1` e registrar números, sobreviventes e timeouts do PIT sem contá-los como detectados. Atualizar documentação no mesmo commit, preservar alterações alheias e seguir regras de branch. Não ativar contas reais, agenda, fila ou publicação recorrente.

1. Histórico novo não atesta eventos anteriores nem protege contra alteração direta ou backup antigo.
2. Identidade e consentimento são fictícios; uso real exige análise e autorização separadas.
3. Resultado perdido precisa de recibo durável; retry não pode desfazer decisão mais recente.
4. Expiração da sessão, troca de usuário e duas abas não podem reutilizar decisão pendente alheia.
5. O bloqueio de item alterado precisa permitir desfazer vínculo existente sem inferir equivalência.
