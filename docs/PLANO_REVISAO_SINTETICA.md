# Plano: revisão, rejeição e histórico sintéticos

> Em 12/12/2026, a GAST-9 e a GAST-11 foram integradas pelo [PR #3](https://github.com/thiagojosetj/acompanhamento-de-gastos/pull/3). A GAST-10 trata o histórico de item. Contas reais, agenda, fila e publicação recorrente permanecem desativadas. O plano não autoriza credenciais reais nem prova consentimento bancário.

## Objetivo e avaliação

Permitir que uma pessoa autenticada examine capturas fictícias separadas do livro manual, entenda dúvidas e divergências, escolha vincular ou rejeitar e possa desfazer suas decisões. Registrar prospectivamente a troca de item para que A → B → A não apague a troca. Capturas anteriores à V31 continuam sem item comprovado. Nenhuma decisão transforma valores desconhecidos em confirmados ou cria lançamentos automaticamente.

Na base `0fdcbd2`, `SyntheticReconciliation` é um serviço interno com perfil `synthetic-integration & !remote`; não há rota nem tela. V31 grava a rejeição ativa sem reversão e associa item apenas a capturas novas. `synthetic_source_bindings` guarda somente o item corrente. A comparação atual não detecta troca seguida de retorno sem leitura; a troca pode impedir inclusive desvincular. O leitor pessoal descarta data e estado e as evidências são fictícias. O perfil, sozinho, não prova que os dados são fictícios nem que a aplicação é acessível apenas em loopback.

## Alternativas e decisões

- **Histórico:** sobrescrever o estado perde trocas e decisões; usar eventos versionados e estado corrente com revisão otimista na mesma transação. Não inventar eventos anteriores: indicar histórico desconhecido. O histórico não protege contra administrador ou restauração de backup antigo.
- **Reversão:** excluir a rejeição isoladamente apagaria a decisão; usar transição explícita com histórico e revisão esperada. Preservar rejeições existentes como anteriores ao histórico, sem inventar motivo ou autor adicional.
- **Interface:** controles no painel comum poderiam sugerir disponibilidade real. Usar área experimental separada, com rota e dados em ambiente sintético dedicado e loopback, negando acesso quando não comprovado. Uma simulação estática seria segura, mas não exercitaria a jornada persistente. A tela não integra bancos nem permite escolher endpoints ou credenciais.

## Incrementos e critérios

### 1. Reabrir rejeição sintética

A [GAST-9](https://tjprojects.atlassian.net/browse/GAST-9) cobre a reabertura e o histórico. A [GAST-11](https://tjprojects.atlassian.net/browse/GAST-11) trata os envios após mudança de autorização identificados na revisão da série. As evidências estão no [estado](ESTADO.md).

Contrato de implementação da GAST-9: `SyntheticReconciliation.reject(owner, source, item, capture, expectedRevision)` e `reopen(owner, source, item, capture, expectedRevision)` retornam `boolean`; vínculo e desvínculo também exigem revisão esperada. Cada decisão bem-sucedida incrementa a mesma revisão e registra evento; exclusão manual registra `UNLINK_DELETED`, diferente de desfazimento explícito. `rejectionState(owner, source, item, capture)` devolve revisão e estado após autenticação e validação da origem. `synthetic_capture_provenance` recebe revisão inicial zero; `synthetic_decision_events` guarda `(owner_id, capture_id, revision, action, decided_at)`. Proveniências V31 têm histórico anterior desconhecido, sem eventos inventados. Os caminhos de vínculo travam manual antes da fonte; exclusão trava as fontes na mesma ordem antes de alterar vínculos. Revisão negativa ou no limite de `BIGINT` impede decisões sintéticas; a saturação não impede exclusão manual, mas marca histórico incompleto. A escrita do evento participa da transação. Remover assinaturas antigas sem revisão para impedir retry obsoleto.

- Criar migração versionada não destrutiva para histórico e revisão, preservando instalação V31 e rejeições existentes sem fabricar eventos passados. Registrar rejeitar e reabrir atomicamente sob travas da fonte e captura.
- Exigir principal autenticado, dono, fonte, item, captura e revisão esperada. Reabrir remove somente rejeição ativa, mantendo histórico. Repetição ou revisão obsoleta não pode apagar rejeição posterior; falha entre estado e evento reverte ambos. Não editar lançamentos manuais.
- Testar outro principal e dono, captura ausente, duplicata, revisão antiga, disputa rejeitar/reabrir/vincular, rollback induzido, histórico, atualização de instalação V31 e backup/restauração sintéticos. Manter bloqueio de item inconsistente até existir revisão específica.

### 2. Histórico de item e revisão da mudança

A [GAST-10](https://tjprojects.atlassian.net/browse/GAST-10) introduz a [V33](DATABASE.md#v33--gerações-de-item-sintético). O dono consulta o vínculo atual e o evento da geração pretendida. A troca exige o item e a geração que ele observou, além da revisão do consentimento local. Outra confirmação específica da geração libera uma origem alterada ou migrada. As duas camadas de evidências pessoais precisam de renovação. O histórico anterior à migração permanece desconhecido.

Para A → B → A, a geração final de A é diferente da inicial. Mesmo após confirmar a nova geração, a leitura antiga para antes da próxima requisição e não grava o lote. Uma captura nova conserva item, geração e leitor. A chave externa antiga ou de origem duvidosa é recusada antes de comparar os valores. A confirmação não transfere registros. O usuário pode desfazer um vínculo ou reabrir uma rejeição da origem anterior com a geração atual e revisão de decisão correta. As duas decisões novas, vincular e rejeitar, exigem uma captura da geração pessoal revisada. O desfazimento verifica o identificador do vínculo observado mesmo se outro vínculo tiver sido criado para o mesmo lançamento.

As decisões passaram a receber `SyntheticBindings.Binding` no lugar do item isolado do contrato V32. As restrições de leitura, expiração, ordem de travas e persistência estão no [documento de integração](INTEGRACAO_SEGURA.md#gerações-e-revisão-de-origem-na-gast-10). Ver também as evidências e os limites no [estado](ESTADO.md).

### 3. Interface de revisão separada

Os serviços internos desta etapa estão descritos no [contrato dos recibos](INTEGRACAO_SEGURA.md#recibos-de-decisão) das GAST-15 e 17 e nas [consultas paginadas](INTEGRACAO_SEGURA.md#consultas-para-revisão) da GAST-16. O [ensaio descartável](REVISAO_SINTETICA.md) da GAST-20 expõe a leitura da GAST-21 e as decisões da GAST-22 exclusivamente no servidor local de teste. A [tela da GAST-23](REVISAO_SINTETICA.md#praticar-uma-revisão) usa o mesmo ensaio. A demonstração não habilita a revisão no painel comum. Os testes e os limites estão no [estado do projeto](ESTADO.md).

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
