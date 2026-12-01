# Estado vivo

Atualizado em 2026-12-01. O usuário aprovou a direção fundacional e pediu a primeira alteração. Branch `docs/fundacao`; commit e referência remota: consultar `git status -sb` e `git log -1`.

## Implementado e comprovado
Biblioteca Java 21 de domínio: transações sintéticas com valor positivo em unidades inteiras, moeda, data, tipo e estado; cálculo mensal de despesas e receitas confirmadas; transferências próprias, pagamentos de fatura e investimentos excluídos; compra de cartão incluída; validação de moeda e overflow. O resultado carrega mês e moeda, mas somente descreve os lançamentos fornecidos, previamente reconciliados: não representa saldo ou cobertura completa. Representação textual de transação é anonimizada.

Portão local `mvn -B -f backend/pom.xml clean verify`: 9 testes sem falhas, compilação com `-Xlint:all -Werror`, PMD sem violações no código principal e biblioteca JAR produzida. PMD não analisa testes. PIT: 5 mutações geradas, 4 eliminadas e 1 sobrevivente equivalente para privacidade (troca texto já anonimizado por texto vazio). PIT não gerou mutações para validações de construtores de records; mutações manuais em despesa, receita e aceitação de zero foram todas detectadas pelos testes (3/3). Avisos do PMD sobre links para código-fonte não afetam a análise. Relatórios locais ficam em `backend/target` e não são versionados.

Revisão em três lentes independentes executada; achados sobre contexto de mês/moeda, valores negativos, anonimização e pré-requisito de reconciliação foram tratados. Não há rede, persistência, autenticação ou interface neste incremento; não se comprovou isolamento de usuários, nem conciliação automática.

## Em andamento e próximos passos
Fase 0 e fase 1 incompletas. Definir interface e armazenamento seguros com autenticação e isolamento, migrações testadas e dados sintéticos; desenvolver uma fatia utilizável e avaliar integração pessoal em paralelo. Confirmar elegibilidade, termos, preço e cobertura para Nubank, BTG, Rico/XP, 99Pay e carteiras. Falta validação em banco, telefone, contas reais, importações e funcionamento offline. Não há banco conectado, serviço contratado ou aplicação implantada.

## Armadilhas
Não confundir pagamento da fatura com nova despesa; transferência própria não é gasto; saldo ausente não é zero; projeção não é fato. O núcleo não detecta lançamentos duplicados nem oferece estornos: não integrá-lo a fontes reais antes de definir e testar reconciliação e regras correspondentes. Não registrar objetos financeiros em logs nem versionar dados reais.
