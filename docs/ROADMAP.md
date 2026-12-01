# Roadmap proposto

Cada fase exige critérios de aceite, testes e revisão; fases podem ser divididas em commits pequenos. Nenhuma estimativa de prazo ou custo é garantia. Plano fundacional aprovado em 2026-12-01. O primeiro incremento é um núcleo parcial, não uma fase completa.

## Fase 0 — Viabilidade e fundação (parcial)
Verificar Java, Node, PostgreSQL, versions LTS, hospedagem gratuita e limites, termos e conectores de instituições; definir comandos do portão, CI, dependências, autenticação e ameaças. Provar migração em banco vazio e existente, dados fictícios e isolamento. **Externo:** preços e elegibilidade; nenhuma conta real conectada até consentimento e configuração segura.
## Fase 1 — Diário financeiro (parcial)
Identidade, contas, lançamentos manuais, categorias, receitas, despesas, transferências, saldo com fonte/data e painel responsivo. Testar valores, autorização, saldos desconhecidos e transferências. **Externo:** validação de usabilidade em celular e acessibilidade.
## Fase 2 — Cartões e importação
Fatura por compra/vencimento, parcelas, estornos, pagamentos, importação OFX/CSV escolhida após verificar formatos reais e conciliação revisável. Testar reimportação, duplicatas e arredondamento; PDF somente se viável e validado. **Externo:** arquivos reais mantidos fora do repositório e conferência pelo usuário.
## Fase 3 — Integração bancária
Avaliar rapidamente em paralelo à fase 1 o conector pessoal e cobertura; integrar somente após comprovar termos, consentimento, preço e privacidade. Testar em sandbox falhas, atualização, revogação e idempotência. **Externo:** Nubank, BTG, Rico/XP, 99Pay e Samsung Wallet precisam ser verificados individualmente; wallet pode refletir cartão subjacente, sem conexão própria garantida. Testes reais documentados sem segredos.
## Fase 4 — Planejamento e relatórios
Orçamentos, metas, categorias, recorrências, previsão explícita, alertas e relatórios; testes de fronteira mensal e alertas. **Externo:** entrega de notificações em aparelhos/navegadores reais e permissões.
## Fase 5 — Offline e fontes adicionais
Projetar cache/fila seguros, conflitos e recuperação; avaliar app Android para notificações e email com permissões mínimas, consentimento e deduplicação. **Externo:** aparelhos reais, políticas de plataforma e provedores, formatos e falhas reais.
## Fase 6 — Ampliação
Investimentos mais completos, autenticação reforçada e 2FA opcional, múltiplos usuários, privacidade, custos, termos e operação. **Externo:** revisão de segurança, conformidade aplicável e testes independentes antes de abertura pública.

## Custos e incertezas (pesquisa em 2026-12-01)
[Pluggy](https://www.pluggy.ai/precos): conector MeuPluggy gratuito com até cinco conexões ativas por titular, sem SLA; a página aponta limites e apresenta plano Dados a partir de R$ 2.500/mês para produto. Elegibilidade de uso pessoal e evolução para produto precisam de confirmação, inclusive portabilidade e cobertura. [Belvo](https://belvo.com/pt-br/planos-precos/) apresenta Launch por R$ 1.500/mês e sandbox; [sandbox usa dados fictícios](https://developers.belvo.com/pt-br/developer_resources/resources-sandbox). Preços e termos mudam; confirmar antes de contratação. Custos de hospedagem, domínio, email e autenticação ainda não cotados. Gratuito em produção não é garantido.

## Incremento local implementado
Login de usuário único, sessões e CSRF, registros manuais com exclusão lógica e totais por mês, persistência PostgreSQL e migrações. Ainda faltam edição, categorias, saldo, faturas, hospedagem segura, PWA, sincronização e autenticação de múltiplos usuários. Revisar política de recuperação, backups, retenção e segurança antes de dados reais ou exposição externa. Pesquisa de cobertura e condições em [INTEGRACOES.md](INTEGRACOES.md); nenhuma conexão foi testada em conta real.

## Preparação de proteção e integração
Backup criptografado com teste de restauração sintético; acesso privado Tailscale Serve preparado, não instalado nem validado em dispositivo real; cliente Pluggy experimental em sandbox, ainda sem integração na aplicação. Não interpretar esses preparativos como backup real agendado, hospedagem na nuvem, acesso remoto já operacional ou integração bancária de produção. Ver docs/BACKUP.md, ACESSO_REMOTO.md e PLUGGY.md.
