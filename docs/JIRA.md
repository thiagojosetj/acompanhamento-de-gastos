# Manter as tarefas do Gastos em dia em mais de um computador

O [épico GAST-1](https://tjprojects.atlassian.net/browse/GAST-1) reúne o histórico comum. Use o quadro **Projetos pessoais** no site pessoal vinculado ao épico. Consulte o [estado do projeto](ESTADO.md) para recuperar as pendências técnicas. As instruções deste repositório valem em todo clone da `main`.

## Conferir o GitHub Issues

O [índice #122](https://github.com/thiagojosetj/acompanhamento-de-gastos/issues/122) acompanha o épico GAST-1. Para conferir a cópia integral, consulte também as tarefas concluídas e as que possam estar sem pai no projeto pessoal.

```jql
project = GAST ORDER BY key ASC
```

1. Percorra todas as páginas do Jira e compare com as [issues abertas e fechadas](https://github.com/thiagojosetj/acompanhamento-de-gastos/issues?q=is%3Aissue). Confira a chave completa, o escopo e o PR. A busca por GAST-5 também pode encontrar referências a outras tarefas.
2. Comece o título pela chave completa, como em `GAST-5 · Conferir o acesso privado à Clara em um telefone físico`. Se a referência principal da chave já existir, atualize o registro e verifique a alteração. Um novo defeito da mesma área pode ser acompanhado em issue própria, com referência à original no texto.
3. Resuma somente o escopo técnico, os critérios observáveis e as evidências públicas. Inclua links para os PRs e commits correspondentes. Mantenha comentários privados, anexos, identificadores financeiros, nomes de pessoas e credenciais fora do GitHub.
4. Quando só houver histórico do GitHub, identifique a reconstrução e a evidência de entrega. Confira o estado original no Jira quando recuperar o acesso. Uma entrega de código e o aceite pessoal podem ter estados diferentes.
5. Após a gravação, releia o número, o título, o estado e os links, atualize o índice e confira as pendências. Antes de repetir uma operação interrompida, pesquise de novo. O encerramento da issue no GitHub não altera a tarefa no Jira.

## Ao trocar de máquina

1. Confira `git worktree list`, `git status --short --branch`, a origem e os PRs abertos. Atualize as referências com `git fetch origin`. Compare `git rev-list --left-right --count main...origin/main`. Se a cópia de `main` estiver limpa e só faltar receber commits, execute nela `git merge --ff-only origin/main`. Preserve alterações locais e branches divergentes. A branch padrão do GitHub pode ser diferente de `main`. Em clone novo sem `main` local, crie uma cópia separada com `git worktree add --track -b main ../gastos-main origin/main`, escolhendo um destino livre. Se a branch já estiver em outra pasta, use a cópia identificada em `git worktree list`.
2. Consulte o Jira pelo conector pessoal ou pela CLI Atlassian com o site e o perfil pessoal explicitamente conferidos. Evite gravar em outra organização. Nunca copie credenciais de uma máquina para outra pelo Git. As consultas abaixo localizam o histórico e as tarefas pendentes, respectivamente.

   ```jql
   project = GAST AND parent = GAST-1 ORDER BY updated DESC
   project = GAST AND parent = GAST-1 AND statusCategory != Done ORDER BY priority DESC, updated DESC
   ```

3. Compare os últimos merges de `git log --first-parent origin/main` com os PRs e os comentários recentes. Procure pelo identificador da tarefa, título, escopo e número do PR, inclusive nos concluídos. Se o merge chegou antes da atualização do Jira, complete o registro da tarefa original. Confira também o próximo critério de quem aguarda teste.

## Durante a entrega

| Momento | O que conferir no Jira |
| --- | --- |
| Definição | Crie uma tarefa sem duplicar outra. Use espaço GAST, pai GAST-1 e rótulo `gastos`. Descreva problema, escopo, dependências, critérios observáveis e testes. Atribua High para riscos relevantes, Medium ao fluxo normal e Low às melhorias posteriores. |
| Início | Passe de **A fazer** para **Em andamento** e registre a primeira ação. |
| Implementação | Registre o que mudou, o que foi testado e o que falta. Inclua a chave nos commits e no título do PR para a `main`. Em entregas conjuntas, identifique todas as tarefas atendidas. |
| Revisão | Mova para **Testes**. Registre PR, SHA, testes, limitações e revisão técnica. Se uma validação falhar, devolva para **Em andamento** e registre a causa. |
| Integração | Confira o commit efetivamente incorporado à base e a execução de CI da ponta revisada. Registre os dois no Jira com o link do PR. Verifique a árvore integrada se a base avançou. |
| Aceite | Só use **Concluído** quando todos os critérios estiverem comprovados. A recuperação pessoal da GAST-3 e o acesso físico da GAST-5 exigem confirmação do titular. |

Depois de cada escrita, reabra a tarefa e confira chave, pai, rótulo, prioridade, estado e a nova evidência. Em caso de interrupção, procure o mesmo PR e SHA antes de repetir o comentário. Atualize o épico ao concluir uma frente e mantenha as pendências em [ESTADO.md](ESTADO.md).

Uma chave no GitHub facilita a busca. A confirmação de gravação vem da releitura do Jira. Se o acesso pessoal não funcionar, deixe no estado a chave, o resultado confirmado, a transição pendente e o próximo passo. Retome a atualização no computador com acesso. Não inclua extratos, endereços privados, dados da conta, cópias ou segredos em arquivos públicos, comentários e logs.

## Conferência reproduzível

Antes de abrir um PR, valide o título com o Python 3.11 ou mais recente. O portão em `scripts/verify.ps1` confere o título do evento de PR para `main` e testa o conferidor com dados simulados. Essa etapa funciona sem credenciais do Jira. O fluxo atual roda ao abrir, reabrir ou enviar commits ao PR. Uma edição avulsa no GitHub não atualiza um evento antigo. Confira novamente o título antes do merge. Mantenha o assunto padrão de merge e as chaves das tarefas no corpo.

```powershell
python -B scripts/ci/jira_delivery.py --title "GAST-55 · Conferir a entrega"
```

Depois de integrar, faça `git fetch origin main` e execute na raiz da cópia com Git, GitHub CLI (`gh`) e Atlassian CLI (`twg`) já autorizadas. Substitua `PERFIL` pelo nome local do perfil pessoal. O site e o repositório ficam fixos no conferidor. Estes exemplos usam duas integrações históricas. Substitua os números e as tarefas pelas entregas em conferência.

```powershell
python -B scripts/ci/jira_delivery.py --recent 2 --profile PERFIL
python -B scripts/ci/jira_delivery.py --pr 106 --profile PERFIL
python -B scripts/ci/jira_delivery.py --pr 106 --profile PERFIL --record GAST-57
```

As duas primeiras consultas só leem. A última cria o vínculo do PR apenas se ele faltar e relê a tarefa. Informe todas as chaves do título após `--record` para autorizar uma entrega conjunta. O comando exige o merge na história da `main`, a ponta como segundo pai, as chaves registradas no merge e a CI aprovada para esse PR. Se o GitHub já não listar o PR na execução, a branch de origem precisa identificar um único PR. Cada vínculo tem identidade estável por PR dentro da tarefa, com o SHA integrado e o endereço da execução. Se o vínculo existente divergir, confira-o manualmente. Não o substitua às cegas.

A saída 0 confirma a conferência solicitada, 1 indica vínculo ausente e 2 exige rever a entrada, o acesso ou a evidência. O comando não muda o estado da tarefa, comenta resultados ou confirma aceites. Faça essas atualizações pelo procedimento acima. Para conferir mais de 20 integrações, compare o primeiro pai da `main` desde a última retomada e use `--pr` para cada PR anterior à janela de `--recent`. Os PRs até #104, sem a convenção atual, exigem conferência pelo histórico. Consulte GAST-64 a GAST-70 para os PRs #26 a #104.

Este procedimento pertence ao trabalho manual autorizado. A fila e a agenda do Codex continuam desativadas.
