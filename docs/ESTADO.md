# Estado vivo

Atualizado em 2026-12-01. Branch `docs/fundacao`; commit e referência remota: consultar `git status -sb` e `git log -1`.

## Implementado e comprovado
Protótipo web local de usuário único com Java 21, Spring Boot 3.5.16, PostgreSQL 17 e migrações Flyway V1–V3. Login por sessão, CSRF, cookies HttpOnly/SameSite e credenciais configuradas no ambiente; acesso às operações filtrado pelo proprietário autenticado. Inserção manual e exclusão lógica, totais de despesas e receitas por mês, valores inteiros em BRL e indicação explícita de que saldo, fatura e conexão bancária estão indisponíveis. Chave idempotente por proprietário evita repetir uma mesma requisição com a mesma chave e conteúdo; a chave no navegador não sobrevive à recarga ou logout. Sem edição, categorias ou restauração de exclusões.

Portão `pwsh -NoProfile -File scripts/verify.ps1`: PostgreSQL isolado em contêiner temporário; 20 testes Java e 3 JavaScript aprovados, compilação com avisos como erros, PMD no código principal e pacote executável gerado. Migrações aplicadas em banco vazio e a partir da versão 1 com dados sintéticos preservados. Testes cobrem login, CSRF, propriedade, exclusão, idempotência, dados inválidos e logs de erro. PIT: 42 mutações geradas, 41 eliminadas; a sobrevivente altera texto já anonimizado para vazio. Duas mutações manuais removendo filtros de proprietário na leitura e exclusão foram detectadas. PMD não analisa testes; PIT não é prova exaustiva e emite aviso de falta do plugin opcional para Spring. Java/Mockito avisam sobre carregamento dinâmico de agente. Revisão em três lentes independentes encontrou e ajudou a corrigir idempotência, logs e isolamento dos testes; revisão não equivale a auditoria profissional.

Navegador local testado com login e lançamento fictícios, atualização da página e observação em largura de 390 pixels; não testado em aparelho real. O processo e banco temporários usados na demonstração foram encerrados. Instruções para iniciar um banco persistente e a aplicação estão em HANDOVER.md; esses passos de instalação para uso pessoal ainda requerem validação pelo operador.

## Integrações e pendências
Pesquisa oficial em INTEGRACOES.md: MeuPluggy pessoal é candidato gratuito com limite, mas disponibilidade por instituição/produto/conta não foi testada. Nenhuma conta, token, consentimento ou dado bancário real foi acessado; não há conector implementado. Catálogo não é prova de conexão. Sem hospedagem, TLS remoto, acesso pelo celular, PWA/offline, backup validado, recuperação de conta, 2FA ou implantação segura para terceiros. O servidor limita-se a localhost e não deve ser exposto à internet. Confirmar condições atuais e coberturas antes de implementar e validar um conector.

## Próximos passos
Verificar instalação local e backup/recuperação com dados sintéticos; planejar um conector pessoal somente leitura com consentimento, armazenamento de tokens, tratamento de expiração, paginação e reconciliação antes de iniciar teste de banco real. Preparar hospedagem com TLS, segredos, backups e operação antes de acessar de outros dispositivos. O nome de usuário é proprietário estável dos dados: não trocá-lo sem migração planejada.
