# Coordenação e revisão

O coordenador é o único interlocutor. Quando disponíveis e autorizados, pode delegar papéis independentes: Implementador (mudança delimitada), Dados (modelo, integridade, migrações e conciliação), Testes (cenários e mutação) e Revisor (inspeção adversarial). Na ausência de agentes independentes, registrar essa limitação e revisar em passagens separadas, sem alegar independência.

## Briefing de tarefa
Objetivo e resultado observável; arquivos e limites; requisitos e casos de erro; dados sintéticos; testes e comandos; riscos; critérios de aceite; documentação a atualizar; dependências e validações externas. Pedir evidência e lista de alterações.

Relatório de agente é alegação, não prova: coordenador inspeciona diff, reproduz testes, lint e build, e executa mutações relevantes. Revisar em três lentes: domínio versus especificação; dados, segurança e privacidade; interface, experiência, build e documentação versus código. Para cada achado, reproduzir ou justificar sua rejeição; corrigir e repetir verificações afetadas. Registrar pendências reais.

## Preferências de trabalho

O usuário pediu que o coordenador mantenha os arquivos Markdown pertinentes atualizados quando identificar uma preferência de trabalho. Registrar apenas preferências úteis para o projeto, com base clara na conversa ou em padrão recorrente; identificar o que for inferência, evitar dados pessoais e revisar o registro quando o usuário corrigir a preferência. Não tratar uma inferência como nova autorização de publicação ou acesso a dados.

Ao concluir o objetivo do chat e o portão aplicável, relatar o resultado e fornecer um prompt específico para o próximo chat, com leitura de AGENTS.md e ESTADO.md e conferência do Git; diferenciar trabalho autorizado de proposta. Se o objetivo estiver incompleto, informar explicitamente o que falta, bloqueios e próximo passo; se precisar trocar de chat, oferecer prompt de continuação sem declarar conclusão.

## Troca de chat
Atualize o [estado](ESTADO.md) com branch, commit de referência, verificações, pendências e próximo passo. Confira a ausência de dados sensíveis e siga o portão de commit e push da branch de trabalho. Fundamente as autorizações no pedido e no registro da decisão.

Ao recomendar a troca, entregue o [prompt de continuidade](PROMPT_COORDENADOR.md). Se o usuário pedir a criação, siga a seção “Criar um chat dentro do projeto” do guia de coordenação. Confirme a raiz e o host em `list_projects`, envie o prompt ao projeto identificado e confirme o vínculo em `list_threads`. Inclua no prompt uma referência ao chat de origem que o sucessor possa conferir na ferramenta. Se o destino não estiver confirmado, entregue o prompt para uso dentro do projeto correto. Guarde os identificadores de chats na conversa, fora do repositório público.

Na retomada, consulte o histórico para recuperar contexto. Só arquive a origem inativa quando o histórico de criação e a ferramenta confirmarem que este chat é o sucessor criado pelo Codex a pedido do usuário no mesmo projeto. Siga as verificações de [AGENTS.md](../AGENTS.md), inclusive a confirmação do arquivamento pelo ID da origem. Uma retomada manual ou uma criação ainda sem confirmação mantém a origem aberta.
