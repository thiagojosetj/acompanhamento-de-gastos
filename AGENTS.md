# Contrato do projeto

Para uma rodada contínua, comece pela [coordenação](docs/COORDENACAO.md#rodada-contínua) e pela [fila do dono](docs/FILA_CODEX.json). Só a aprovação expressa de um item específico e de baixo risco permite implementá-lo nessa modalidade. A publicação está desativada. A preferência histórica de push ao final de etapas manuais não se aplica à rodada nem ao piloto de CI.

Leia `docs/ESTADO.md`, `PRODUCT_SPEC.md`, `ARCHITECTURE.md`, `DATABASE.md`, `DECISIONS.md`, `ROADMAP.md` e `COORDENACAO.md` antes de trabalhar. O plano fundacional foi aprovado pelo usuário em 2026-12-01. Consulte o estado para o escopo de cada incremento e não declare etapas futuras concluídas.

## Regras inegociáveis
- Dinheiro em centavos inteiros com moeda; nunca ponto flutuante. Distinguir valores confirmados, estimados, pendentes e desconhecidos. Não inventar dados ou ocultar falhas.
- Repositório público: nunca versionar segredos, tokens, credenciais, extratos, notificações, emails, backups, dados financeiros reais ou fixtures reais. Usar apenas dados sintéticos. Não imprimir informações sensíveis em logs ou testes. Não fazer push se um segredo aparecer; tratar exposição imediatamente.
- Autorização por usuário em toda operação; integração financeira somente leitura, com consentimento e possibilidade de revogação. Dados de um usuário nunca acessíveis a outro.
- Toda alteração de esquema exige migração versionada, explícita e testada, inclusive atualização de instalação existente. Nunca destruir dados automaticamente para resolver incompatibilidade.
- Cada mudança de código exige testes relevantes, análise estática/lint, build de produção e revisão adversarial. O coordenador executa o portão e verifica testes de mutação nas regras centrais; registrar comandos, números e limitações. Não declarar cobertura, mutações ou validações sem evidência.
- Registrar nos arquivos Markdown pertinentes as preferências de trabalho expressas ou claramente recorrentes, distinguindo inferência de instrução explícita; manter o registro conciso e sem informações pessoais ou sensíveis.
- Atualizar documentação no mesmo commit. Commits pequenos em inglês com corpo descrevendo por que, resultados do portão e mutações. Push automático após etapa validada para branch de trabalho; nunca push direto para `main`, nunca abrir PR sem pedido.
- Para documentação sem código, registrar verificações aplicáveis; não inventar portão de build inexistente. Nenhuma regra de commit autoriza publicar dados pessoais.
- Stack aprovada como direção: Java/Spring Boot, PostgreSQL e interface web responsiva instalável. Versões e provedores serão fixados na fase 0 após verificação de suporte e custo.

## Conclusão e continuidade entre chats

- Ao concluir o objetivo para o qual este chat foi iniciado, apresente na resposta final um prompt curto e específico, pronto para copiar no próximo chat. Inclua a leitura das instruções e do estado do projeto, a conferência do Git, o próximo passo e a distinção entre o que já foi autorizado e o que é apenas sugestão.
- Se o objetivo ainda não estiver concluído, diga isso claramente e informe o que falta, os bloqueios e o próximo passo. Quando for necessário trocar de chat com trabalho incompleto, forneça um prompt de continuação que preserve essas pendências; não apresente a entrega como concluída.
- Ao retomar, consulte o chat anterior relacionado pelo conteúdo, confira os arquivos e o Git e registre o contexto necessário em `docs/ESTADO.md`, sem dados sensíveis. Iniciar um chat manualmente, colar um prompt ou consultar o histórico mantém o anterior aberto.
- Ao recomendar a troca, ofereça a opção clicável se a interface a disponibilizar. Caso contrário, explique a limitação e entregue o prompt. Só crie o sucessor a pedido explícito do usuário. Identifique este repositório pela raiz e pelo host em `list_projects` e use o `projectId` retornado com destino `project`. Após a criação, confira o vínculo do chat em `list_threads`. Se não puder confirmar o destino, entregue o prompt para uso no projeto correto. Nunca use um chat avulso ou o projeto da pasta pai como alternativa.
- **Preferência explícita de arquivamento.** Só o sucessor pode arquivar o chat de origem. Antes, confirme no histórico da origem que o Codex criou este sucessor para a troca pedida. Confira na ferramenta o ID definitivo do novo chat e que origem e sucessor pertencem ao projeto deste repositório, no host correto. Após preservar o contexto, reconfira que a origem está inativa, arquive pelo ID explícito dela e confirme o resultado. Se a criação falhar, estiver pendente ou qualquer identificação, vínculo ou estado ficar incerto, mantenha os chats abertos e informe a limitação.
