# Decisões propostas (ADRs)

Direção geral aprovada em 2026-12-01; escolhas específicas e versões ainda devem ser verificadas antes de cada implementação ou contratação.

## ADR-0001 — Interface multiplataforma
**Contexto:** celular principal e computador; uso parcial offline. **Decisão:** PWA responsiva React/TypeScript. **Por quê:** uma interface e instalação simples. **Consequências:** offline limitado e impossibilidade de ler notificações de outros apps pela web. **Alternativas:** Android nativo mais web (mais integração e custo); desktop local (menos acesso entre aparelhos).

## ADR-0002 — Backend e dados
**Contexto:** preferência por Java e futura expansão. **Decisão:** Java/Spring Boot modular e PostgreSQL. **Por quê:** ecossistema maduro, transações e modelo relacional. **Consequências:** hospedagem pode não ser gratuita; operação e migrações exigem disciplina. **Alternativas:** backend JavaScript e SQLite local, com menores ou diferentes custos de operação.

## ADR-0003 — Captura híbrida
**Contexto:** automação gratuita desejada, múltiplos bancos e disponibilidade incerta. **Decisão:** adaptadores independentes; avaliar Open Finance pessoal em paralelo a importação e manual. **Por quê:** nenhum canal garante cobertura completa. **Consequências:** conciliação e verificação de licença são essenciais. **Alternativas:** somente agregador (custo/dependência); somente notificações (Android e dados incompletos); somente arquivos (mais trabalho manual).

## ADR-0004 — Verdade financeira
**Contexto:** fontes divergem e podem repetir gastos. **Decisão:** centavos inteiros, proveniência, estado de confiança e revisão de ambiguidades. **Por quê:** evitar saldo e relatórios enganosos. **Consequências:** modelos e interface mais detalhados. **Alternativas:** ponto flutuante e deduplicação por heurística automática, descartados por erros e falsos vínculos.

## ADR-0005 — Segurança e identidade
**Contexto:** repositório público e possível expansão. **Decisão:** segredos fora do repositório, acesso por usuário, tokens criptografados e integrações somente leitura. **Por quê:** reduzir exposição. **Consequências:** gestão de chaves e testes de isolamento. **Alternativas:** tokens no cliente ou arquivo versionado, descartados por exposição; aplicação local exclusiva não satisfaz hospedagem.

## ADR-0006 — Evolução de dados
**Contexto:** dados financeiros precisam sobreviver a mudanças. **Decisão:** migrações explícitas versionadas e testadas, tombstones e backups verificáveis. **Por quê:** evolução rastreável e recuperável. **Consequências:** manutenção de histórico e planejamento de exclusão. **Alternativas:** recriar esquema ou migração automática implícita, descartadas por risco de perda.

## ADR-0007 — Primeira versão local e identidade
**Contexto:** necessidade de ter algo utilizável sem decidir hospedagem ou gastar e sem abrir dados na internet. **Decisão:** Spring Boot com interface estática responsiva, conta única provisionada por ambiente e PostgreSQL local. **Por quê:** reduz dependências para uma primeira fatia verificável. **Consequências:** somente no mesmo computador, sem TLS remoto, cadastro, recuperação ou 2FA; nome de usuário é proprietário estável e deve ser migrado com cuidado. **Alternativas:** hospedar imediatamente (custos e configuração de segurança pendentes) ou usar conta puramente local sem servidor (menor alinhamento à arquitetura). React/PWA continuam planejamento futuro, não implementados.
