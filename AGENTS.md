# Contrato do projeto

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
- Ao iniciar um chat novo, quando as ferramentas permitirem, procure e leia o chat anterior efetivamente relacionado a este projeto, sem depender somente do título ou da data; reconcilie informações úteis com o estado real dos arquivos e do Git. Registre primeiro no local apropriado o contexto necessário, sem segredos ou dados sensíveis. Se identificar com segurança o antecessor e ele estiver sem trabalho ativo, arquive-o e confirme o resultado. Não arquive o chat atual, outros chats sem relação ou qualquer chat ainda em execução; se houver dúvida ou a ferramenta não estiver disponível, não adivinhe e informe a limitação. Arquivar preserva o histórico e não substitui o registro do projeto.

- Preferência explícita: quando recomendar outro chat, oferecer uma opção clicável de continuidade se a interface realmente a disponibilizar. Caso contrário, explicar a limitação e fornecer o prompt; mediante pedido explícito, usar a ferramenta disponível para criar o chat no projeto e enviar o prompt. Um arquivo Markdown não cria botões nem substitui as permissões da interface.
