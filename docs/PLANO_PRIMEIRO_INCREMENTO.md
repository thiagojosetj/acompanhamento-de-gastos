# Primeiro incremento: totais confirmados por mês

**Objetivo:** criar núcleo Java testável que calcula despesas e receitas confirmadas em centavos para um mês e moeda explicitamente informados. É uma biblioteca interna inicial, não uma aplicação utilizável ou integração.

**Arquitetura:** registros imutáveis sem persistência ou comunicação externa; serviço puro seleciona mês e moeda e devolve dois totais. Transferência própria, pagamento de fatura e movimento de investimento não entram em despesas ou receitas. Compra de cartão entra como despesa na data da compra. Não implementar estorno até existir vínculo e política explícitos.

**Arquivos:** `backend/pom.xml` configura Java 21, JUnit, análise estática e mutação; `backend/src/main/java/.../domain/` contém contratos e cálculo; testes ficam em `backend/src/test/java/.../domain/`. Documentação e instruções acompanham o código.

**Contratos:** `Transaction(LocalDate date, long amountMinor, Currency currency, Kind kind, Status status)` exige componentes não nulos e valor positivo. `MonthlyTotals.calculate(YearMonth month, Currency currency, List<Transaction> transactions)` devolve `MonthlyTotals(YearMonth month, Currency currency, long expensesMinor, long incomeMinor)` e rejeita dados ausentes, moedas divergentes no mês e overflow; não converte moeda. Somente `CONFIRMED` é contado; `PENDING` e `PROJECTED` ficam fora. As entradas devem ser canônicas e previamente reconciliadas: o cálculo não deduplica. O resultado não representa saldo nem garante cobertura completa das fontes.

**Cenários de revisão:** fronteira do mês/ano; moeda diferente; valores inválidos; transações não confirmadas; transferência/fatura/investimento não entram no gasto; compra cartão entra uma vez; transbordamento aritmético não pode virar valor negativo; lista vazia significa ausência de lançamentos fornecidos e não saldo conhecido.

## Ciclo
1. Criar configuração de build e testes de comportamento com dados sintéticos; rodar e observar falha pela ausência da implementação.
2. Implementar contratos, validações e cálculo mínimo; rodar suíte, corrigir e verificar análise estática e empacotamento.
3. Rodar PIT nas regras, investigar mutações sobreviventes significativas e reforçar testes; revisar domínio, segurança e build/documentação com lentes independentes quando possível.
4. Atualizar documentação e registrar comandos, resultados e limites; revisar diff sem dados reais, realizar commit e push na branch de trabalho. Banco, interface, autenticação, migrações e integração são etapas futuras, sem alegar entrega.
