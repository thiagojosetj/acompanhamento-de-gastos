# Coordenação e revisão

O coordenador é o único interlocutor. Quando disponíveis e autorizados, pode delegar papéis independentes: Implementador (mudança delimitada), Dados (modelo, integridade, migrações e conciliação), Testes (cenários e mutação) e Revisor (inspeção adversarial). Na ausência de agentes independentes, registrar essa limitação e revisar em passagens separadas, sem alegar independência.

## Briefing de tarefa
Objetivo e resultado observável; arquivos e limites; requisitos e casos de erro; dados sintéticos; testes e comandos; riscos; critérios de aceite; documentação a atualizar; dependências e validações externas. Pedir evidência e lista de alterações.

Relatório de agente é alegação, não prova: coordenador inspeciona diff, reproduz testes, lint e build, e executa mutações relevantes. Revisar em três lentes: domínio versus especificação; dados, segurança e privacidade; interface, experiência, build e documentação versus código. Para cada achado, reproduzir ou justificar sua rejeição; corrigir e repetir verificações afetadas. Registrar pendências reais.

## Preferências de trabalho

O usuário pediu que o coordenador mantenha os arquivos Markdown pertinentes atualizados quando identificar uma preferência de trabalho. Registrar apenas preferências úteis para o projeto, com base clara na conversa ou em padrão recorrente; identificar o que for inferência, evitar dados pessoais e revisar o registro quando o usuário corrigir a preferência. Não tratar uma inferência como nova autorização de publicação ou acesso a dados.

Após cada implementação e portão aplicável, além de relatar resultado e pendências, oferecer um bloco de prompt para o próximo chat que peça leitura de AGENTS.md e ESTADO.md e conferência do Git. Distinguir trabalho já autorizado de proposta ainda não aprovada; quando houver trabalho incompleto, informar o estado e os impedimentos sem chamá-lo de concluído.

## Troca de chat
Atualizar ESTADO com branch, commit, portão e evidências, trabalho em andamento, próximo passo, bloqueios e armadilhas; conferir ausência de dados sensíveis; commit e push na branch de trabalho se o portão aplicável estiver verde. Avisar o usuário para abrir novo chat com PROMPT_COORDENADOR. Não atribuir aprovação a um chat anterior sem evidência documentada.
