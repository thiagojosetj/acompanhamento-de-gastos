# Manter as tarefas do Gastos em dia em mais de um computador

O [épico GAST-1](https://tjprojects.atlassian.net/browse/GAST-1) reúne o histórico comum. Use o quadro **Projetos pessoais** no site pessoal vinculado ao épico. Consulte o [estado do projeto](ESTADO.md) para recuperar as pendências técnicas. As instruções deste repositório valem em todo clone da `main`.

## Ao trocar de máquina

1. Confira `git worktree list`, `git status --short --branch`, a origem e os PRs abertos. Atualize as referências com `git fetch origin`. Compare `git rev-list --left-right --count main...origin/main`. Se a cópia de `main` estiver limpa e só faltar receber commits, execute nela `git merge --ff-only origin/main`. Preserve alterações locais e branches divergentes. A branch padrão do GitHub pode ser diferente de `main`.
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

Este procedimento pertence ao trabalho manual autorizado. A fila e a agenda do Codex continuam desativadas.
