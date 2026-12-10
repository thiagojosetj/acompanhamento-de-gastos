# Plano: revisão, rejeição e histórico sintéticos

> Situação em 2026-12-10: planejamento autorizado para continuidade manual. Contas reais, agenda, fila e publicação recorrente permanecem desativadas. O plano não autoriza credenciais reais nem prova consentimento bancário.

## Objetivo e avaliação

Permitir que uma pessoa autenticada examine capturas fictícias separadas do livro manual, entenda dúvidas e divergências, escolha vincular ou rejeitar e possa desfazer suas decisões. Registrar prospectivamente a troca de item para que A → B → A não apague a troca. Capturas anteriores à V31 continuam sem item comprovado. Nenhuma decisão transforma valores desconhecidos em confirmados ou cria lançamentos automaticamente.

Na base `0fdcbd2`, `SyntheticReconciliation` é um serviço interno com perfil `synthetic-integration & !remote`; não há rota nem tela. V31 grava a rejeição ativa sem reversão e associa item apenas a capturas novas. `synthetic_source_bindings` guarda somente o item corrente. A comparação atual não detecta troca seguida de retorno sem leitura; a troca pode impedir inclusive desvincular. O leitor pessoal descarta data e estado e as evidências são fictícias. O perfil, sozinho, não prova que os dados são fictícios nem que a aplicação é acessível apenas em loopback.

## Alternativas e decisões

- **Histórico:** sobrescrever o estado perde trocas e decisões; usar eventos versionados e estado corrente com revisão otimista na mesma transação. Não inventar eventos anteriores: indicar histórico desconhecido. O histórico não protege contra administrador ou restauração de backup antigo.
- **Reversão:** excluir a rejeição isoladamente apagaria a decisão; usar transição explícita com histórico e revisão esperada. Preservar rejeições existentes como anteriores ao histórico, sem inventar motivo ou autor adicional.
- **Interface:** controles no painel comum poderiam sugerir disponibilidade real. Usar área experimental separada, com rota e dados em ambiente sintético dedicado e loopback, negando acesso quando não comprovado. Uma simulação estática seria segura, mas não exercitaria a jornada persistente. A tela não integra bancos nem permite escolher endpoints ou credenciais.

## Incrementos e critérios

### 1. Reabrir rejeição sintética

- Criar migração versionada não destrutiva para histórico e revisão, preservando instalação V31 e rejeições existentes sem fabricar eventos passados. Registrar rejeitar e reabrir atomicamente sob travas da fonte e captura.
- Exigir principal autenticado, dono, fonte, item, captura e revisão esperada. Reabrir remove somente rejeição ativa, mantendo histórico. Repetição ou revisão obsoleta não pode apagar rejeição posterior; falha entre estado e evento reverte ambos. Não editar lançamentos manuais.
- Testar outro principal e dono, captura ausente, duplicata, revisão antiga, disputa rejeitar/reabrir/vincular, rollback induzido, histórico, atualização de instalação V31 e backup/restauração sintéticos. Manter bloqueio de item inconsistente até existir revisão específica.

### 2. Histórico de item e revisão da mudança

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
