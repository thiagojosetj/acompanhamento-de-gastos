# Handover

## Começar
1. Instalar Git e clonar a branch de trabalho do repositório remoto; ler AGENTS.md e docs/ESTADO.md.
2. Confirmar aprovação do plano antes de gerar código. Não configurar nem solicitar senhas bancárias no repositório.
3. Fase 0 definirá versões fixas de Java, Node, PostgreSQL e comandos reproduzíveis de instalação, teste, lint, build e mutação; atualmente não há aplicação nem portão de produto para executar.
4. Usar variáveis de ambiente locais ignoradas pelo Git e dados exclusivamente sintéticos em exemplos. Antes de publicar, revisar diff e arquivos adicionados por dados financeiros ou segredos.

## Mapa atual
AGENTS.md contém contrato; PRODUCT_SPEC, ARCHITECTURE e DATABASE descrevem proposta; DECISIONS registra alternativas; ROADMAP separa automação de validação real; COORDENACAO e PROMPT_COORDENADOR definem processo; ESTADO é bastão. Nenhum mapa de código existe ainda.

## Armadilhas
Confundir compra e pagamento da fatura, tratar transferência própria como despesa, duplicar notificações e extrato, exibir saldo antigo sem data ou classificar projeção como fato. Dados financeiros reais nunca entram no Git nem em logs; verificar restauração e migrações antes de modificar esquema de produção. O plano de hospedagem e conexão ainda não está comprovado.
