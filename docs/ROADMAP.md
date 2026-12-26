# Roadmap proposto

Cada fase exige critérios de aceite, testes e revisão; fases podem ser divididas em commits pequenos. Nenhuma estimativa de prazo ou custo é garantia. Plano fundacional aprovado em 2026-12-01. O primeiro incremento é um núcleo parcial, não uma fase completa.

## Fase 0 — Viabilidade e fundação (parcial)
Verificar Java, Node, PostgreSQL, versões LTS, hospedagem gratuita e limites, termos e conectores de instituições; definir comandos do portão, CI, dependências, autenticação e ameaças. Provar migração em banco vazio e existente, dados fictícios e isolamento. **Externo:** preços e elegibilidade; nenhuma conta real conectada até consentimento e configuração segura.
## Fase 1 — Diário financeiro (parcial)
Identidade, contas, lançamentos manuais, categorias, receitas, despesas, transferências, saldo com fonte/data e painel responsivo. Testar valores, autorização, saldos desconhecidos e transferências. **Externo:** validação de usabilidade em celular e acessibilidade.
## Fase 2 — Cartões e importação (parcial)
Fatura por compra/vencimento, parcelas, estornos, pagamentos, importação OFX/CSV escolhida após verificar formatos reais e conciliação revisável. Testar reimportação, duplicatas e arredondamento; PDF somente se viável e validado. **Externo:** arquivos reais mantidos fora do repositório e conferência pelo usuário.
## Fase 3 — Integração bancária (parcial)
Avaliar rapidamente em paralelo à fase 1 o conector pessoal e cobertura; integrar somente após comprovar termos, consentimento, preço e privacidade. Testar em sandbox falhas, atualização, revogação e idempotência. **Externo:** Nubank, BTG, Rico/XP, 99Pay e Samsung Wallet precisam ser verificados individualmente; wallet pode refletir cartão subjacente, sem conexão própria garantida. Testes reais documentados sem segredos.
## Fase 4 — Planejamento e relatórios (parcial)
Orçamentos, metas, categorias, recorrências, previsão explícita, alertas e relatórios; testes de fronteira mensal e alertas. **Externo:** entrega de notificações em aparelhos/navegadores reais e permissões.
## Fase 5 — Offline e fontes adicionais
Projetar cache/fila seguros, conflitos e recuperação; avaliar app Android para notificações e email com permissões mínimas, consentimento e deduplicação. **Externo:** aparelhos reais, políticas de plataforma e provedores, formatos e falhas reais.
## Fase 6 — Ampliação
Investimentos mais completos, autenticação reforçada e 2FA opcional, múltiplos usuários, privacidade, custos, termos e operação. **Externo:** revisão de segurança, conformidade aplicável e testes independentes antes de abertura pública.

## Custos e incertezas (pesquisa em 2026-12-01)
[Pluggy](https://www.pluggy.ai/precos): conector MeuPluggy gratuito com até cinco conexões ativas por titular, sem SLA; a página aponta limites e apresenta plano Dados a partir de R$ 2.500/mês para produto. Elegibilidade de uso pessoal e evolução para produto precisam de confirmação, inclusive portabilidade e cobertura. [Belvo](https://belvo.com/pt-br/planos-precos/) apresenta Launch por R$ 1.500/mês e sandbox; [sandbox usa dados fictícios](https://developers.belvo.com/pt-br/developer_resources/resources-sandbox). Preços e termos mudam; confirmar antes de contratação. Custos de hospedagem, domínio, email e autenticação ainda não cotados. Gratuito em produção não é garantido.

## Situação do diário local

O [guia de entrada](../README.md) apresenta um exemplo com dados fictícios. O [estado do projeto](ESTADO.md) registra as verificações de cada incremento.

| Área | Disponível no protótipo | Limite atual |
| --- | --- | --- |
| Diário | Sessão de um usuário, criação, edição, exclusão lógica, categorias, contas e carteiras | Saldos dependem de valor e data informados pelo usuário |
| Gastos | Filtros combinados, composição do total, categorias, contas e evolução de até 12 meses | Só os registros disponíveis entram no cálculo |
| Cartões | Compras, estornos, parcelas previstas, faturas, vencimentos e vínculos de pagamento | Previsão e vencimento não confirmam o pagamento |
| Planejamento | Limites por categoria, filtros por situação, metas e recorrências mensais | Sem entrega de notificações externas |
| Importação | CSV próprio, OFX em reais, planilha com colunas mapeadas, alertas de duplicidade, conta opcional e [leitura pessoal opcional pelo Passport](SERVICO_PASSPORT.md) | Layouts e dados disponibilizados por BTG, Rico e XP Banking a confirmar pelo titular |
| Instalação web | Manifesto, atalhos, ajuda de instalação, captura offline opcional, cópia cifrada e retorno manual ao diário | Instalação e abertura a conferir no aparelho físico. A consulta ao diário exige o servidor |
| Validação | Portão local, CI de PRs e revisão de capturas fictícias em ensaio isolado | Restauração pessoal e HTTPS privado no celular dependem do titular |

Continuam em aberto a validação da instalação como PWA no telefone, a sincronização automática, o suporte a múltiplos usuários e a hospedagem. O service worker guarda somente os quatro recursos públicos da captura. A pesquisa de cobertura e condições está em [INTEGRACOES.md](INTEGRACOES.md). Antes de usar dados reais, reveja recuperação, retenção, proteção do dispositivo e segurança.

## Preparação de proteção e integração

O [pacote local para Windows](PACOTE_WINDOWS.md) permite conferir o diário em sessões sucessivas e recuperar uma cópia protegida em um segundo banco. O ensaio usa somente dados fictícios. A conferência da recuperação pessoal ainda depende do titular.

A [restauração de backup](BACKUP.md) tem teste sintético. O [acesso privado](ACESSO_REMOTO.md) exige configuração local e prova no telefone. O ensaio do [sandbox](PLUGGY.md) é separado do [modo pessoal do Passport](SERVICO_PASSPORT.md), opcional e somente para leitura com autorização do titular. A consulta real depende da instituição e da permissão concedida. Rico e XP Banking são conexões distintas. A agenda de backup, a hospedagem e a instalação física continuam sem confirmação.
