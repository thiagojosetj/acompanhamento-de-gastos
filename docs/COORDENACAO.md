# Coordenação e revisão

O coordenador é o único interlocutor. Quando disponíveis e autorizados, pode delegar papéis independentes: Implementador (mudança delimitada), Dados (modelo, integridade, migrações e conciliação), Testes (cenários e mutação) e Revisor (inspeção adversarial). Na ausência de agentes independentes, registrar essa limitação e revisar em passagens separadas, sem alegar independência.

## Briefing de tarefa
Objetivo e resultado observável; arquivos e limites; requisitos e casos de erro; dados sintéticos; testes e comandos; riscos; critérios de aceite; documentação a atualizar; dependências e validações externas. Pedir evidência e lista de alterações.

Relatório de agente é alegação, não prova: coordenador inspeciona diff, reproduz testes, lint e build, e executa mutações relevantes. Revisar em três lentes: domínio versus especificação; dados, segurança e privacidade; interface, experiência, build e documentação versus código. Para cada achado, reproduzir ou justificar sua rejeição; corrigir e repetir verificações afetadas. Registrar pendências reais.

## Preferências de trabalho

O usuário pediu que o coordenador mantenha os arquivos Markdown pertinentes atualizados quando identificar uma preferência de trabalho. Registrar apenas preferências úteis para o projeto, com base clara na conversa ou em padrão recorrente; identificar o que for inferência, evitar dados pessoais e revisar o registro quando o usuário corrigir a preferência. Não tratar uma inferência como nova autorização de publicação ou acesso a dados.

Ao concluir o objetivo do chat e o portão aplicável, relatar o resultado e fornecer um prompt específico para o próximo chat, com leitura de AGENTS.md e ESTADO.md e conferência do Git; diferenciar trabalho autorizado de proposta. Se o objetivo estiver incompleto, informar explicitamente o que falta, bloqueios e próximo passo; se precisar trocar de chat, oferecer prompt de continuação sem declarar conclusão.

## Troca de chat
Atualizar ESTADO com branch, commit, portão e evidências, trabalho em andamento, próximo passo, bloqueios e armadilhas; conferir ausência de dados sensíveis; commit e push na branch de trabalho se o portão aplicável estiver verde. Avisar o usuário para abrir novo chat com PROMPT_COORDENADOR. Não atribuir aprovação a um chat anterior sem evidência documentada.

Ao iniciar outro chat, consultar o antecessor quando possível, reconciliar com Git e documentação e preservar o contexto necessário. Arquivar apenas o chat anterior identificado com segurança e sem trabalho ativo; confirmar o resultado. Não arquivar o chat atual ou outro não relacionado; se não for possível identificar ou usar a ferramenta, informar a limitação.
