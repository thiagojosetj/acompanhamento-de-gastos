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
