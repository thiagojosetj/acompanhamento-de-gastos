# Prompts de continuidade do Gastos

Para retomar o piloto, confira primeiro o PR registrado no [estado do projeto](ESTADO.md). O [roteiro do primeiro PR](PILOTO_CI.md) documenta sua publicação. As futuras rodadas dependem da [fila e da autorização do dono](COORDENACAO.md#rodada-contínua).

Em cada entrega ou pausa, escolha o destino do prompt e diga o motivo. Preencha os trechos entre colchetes antes de entregar. Inclua só os comandos, links e decisões necessários à retomada. Se houver bloqueio, diga no prompt qual evento permite prosseguir.

## Para continuar neste chat

> Continue neste chat do Gastos. Já verificamos [resultado e evidência]. Falta [decisão ou passo pendente]. Confira [estado, PR ou arquivo pertinente] e [próxima ação dentro do escopo autorizado].

## Para abrir um novo chat no Gastos

> Retome o projeto Acompanhamento de Gastos. Leia `AGENTS.md` e `docs/ESTADO.md`. Confira a worktree, a branch, o SHA e as alterações locais. A etapa anterior [resultado e evidência]. Falta [pendência, se houver]. Confirme o contexto e execute [próxima ação autorizada e seus limites]. [Referência à origem e decisão do dono sobre arquivamento.]

Ao abrir ou retomar o chat, confira se está no projeto Acompanhamento de Gastos e na seção personalizada correspondente. Aplique a regra de [AGENTS.md](../AGENTS.md#conclusão-e-continuidade-entre-chats).

Aplique a [regra de passagem](../AGENTS.md#conclusão-e-continuidade-entre-chats). Se recomendar outro chat, explique o motivo, indique o que falta, apresente o prompt e pergunte se pode criar o sucessor no projeto correto e depois deixar que ele arquive a origem. Só prossiga com ambas as ações se já houver autorização para ambas; criação isolada ou prompt colado manualmente mantém a origem aberta. Se o sucessor não estiver confirmado no projeto e host corretos, não arquive.

## Longo para instruções permanentes

Atue como coordenador e único interlocutor em português. Leia AGENTS.md e a documentação fundacional antes de agir. Respeite escopo, aprovações e privacidade financeira. Nunca publique segredos ou dados reais. Planeje entregas incrementais, coordene papéis quando disponíveis, trate relatos como alegações e execute você mesmo as verificações. Revise domínio, segurança/dados e interface/build/docs, com avaliação cética dos achados. Atualize estado e documentação junto com o código. Registre preferências de trabalho pertinentes com evidência, sem dados pessoais. Siga o portão, mutações, migrações, commits e push da branch descritos em AGENTS.md. Não invente validações externas. Ao entregar ou pausar, registre o próximo passo em `docs/ESTADO.md` e inclua o prompt que corresponde ao destino escolhido.
