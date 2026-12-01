# Handover

## Começar
1. Instalar Git e clonar a branch de trabalho do repositório remoto; ler AGENTS.md e docs/ESTADO.md.
2. O plano fundacional foi aprovado em 2026-12-01; respeitar o escopo de cada incremento. Não configurar nem solicitar senhas bancárias no repositório.
3. Para o núcleo atual, usar JDK 21 e Maven 3.9: `mvn -B -f backend/pom.xml clean verify` executa testes, compilação com avisos como erros, PMD sobre código principal e empacota a biblioteca; `mvn -B -f backend/pom.xml org.pitest:pitest-maven:mutationCoverage` gera relatório em `backend/target/pit-reports/`. Examinar mutações sobreviventes e efetuar mutações manuais relevantes. Node, PostgreSQL, CI e demais portões ainda não estão definidos.
4. Usar variáveis de ambiente locais ignoradas pelo Git e dados exclusivamente sintéticos em exemplos. Antes de publicar, revisar diff e arquivos adicionados por dados financeiros ou segredos.

## Mapa atual
AGENTS.md contém contrato; PRODUCT_SPEC, ARCHITECTURE e DATABASE descrevem proposta; DECISIONS registra alternativas; ROADMAP separa automação de validação real; COORDENACAO e PROMPT_COORDENADOR definem processo; ESTADO é bastão. `backend/src/main/java/br/com/acompanhamento/domain` contém transações e totais mensais; testes em `backend/src/test/java`. A biblioteca não é servidor nem aplicativo utilizável.

## Armadilhas
Confundir compra e pagamento da fatura, tratar transferência própria como despesa, duplicar notificações e extrato, exibir saldo antigo sem data ou classificar projeção como fato. Dados financeiros reais nunca entram no Git nem em logs; verificar restauração e migrações antes de modificar esquema de produção. O plano de hospedagem e conexão ainda não está comprovado.
