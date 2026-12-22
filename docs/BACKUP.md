# Backup e recuperação do PostgreSQL

A ferramenta gera um arquivo criptografado com autenticação, fora do repositório, e restaura somente para um banco **novo** indicado pelo operador. Ela não altera nem exclui um banco existente. O dump usa `pg_dump` em formato customizado e é criado de forma consistente; a recuperação usa `pg_restore --single-transaction`. Roles e permissões do servidor não são copiados (`--no-owner --no-acl`). A ferramenta atualmente opera com PostgreSQL em contêiner Docker já existente, Java 21 e Git, executada a partir deste repositório. O usuário PostgreSQL precisa de permissão para ler todos os dados no backup e `CREATEDB` na restauração.

Para o diário persistente de testes com PostgreSQL nativo no Windows, use [Salvar e recuperar uma cópia](../scripts/local/LEIA-ME.md#salvar-e-recuperar-uma-cópia). Os comandos Docker abaixo continuam destinados ao ambiente em contêiner. Faça a recuperação com o mesmo tipo de instalação que gerou o arquivo.

## Criar uma cópia

1. Escolha um diretório fora do repositório, acessível apenas à sua conta e não gravável por terceiros. O nome de saída não pode existir. Não coloque a cópia em diretório sincronizado publicamente nem no Git.
2. Na janela PowerShell em que o banco está configurado, defina `PGPASSWORD` sem imprimi-la: `$env:PGPASSWORD = $env:DB_PASSWORD`. Essa variável fica disponível ao processo e a administradores locais; use uma máquina confiável e encerre a janela ao terminar. Não forneça senhas como argumentos nem no chat.
3. Exemplo para o contêiner e banco locais descritos no handover (substitua o caminho por um caminho absoluto privado que ainda não exista):

```powershell
java scripts/backup/FinanceBackup.java backup --container gastos-local-db --db-user gastos_local --source-db gastos_local --output 'C:\Users\SEU_USUARIO\Backups\gastos-2026-12-01.gastosbackup'
```

O programa pede uma frase secreta com pelo menos 12 caracteres duas vezes, sem exibi-la. Prefira uma frase longa e única; armazene-a em gerenciador de senhas ou local seguro separado do backup. **Sem ela o arquivo não pode ser recuperado.** Para automação não interativa, `GASTOS_BACKUP_PASSWORD` pode fornecer a frase; variáveis de ambiente podem ser expostas a processos e administradores locais e não são recomendadas para uso interativo. Nunca a versione. O diretório de destino deve existir previamente. Arquivos existentes não são substituídos.

## Testar restauração

Escolha um nome de banco que ainda não exista no mesmo contêiner. O comando autentica e descriptografa a cópia antes de tentar criar esse banco; se a senha estiver errada ou o arquivo alterado, nada é criado. Depois cria um banco a partir de `template0` e restaura em uma transação:

```powershell
java scripts/backup/FinanceBackup.java restore --container gastos-local-db --db-user gastos_local --target-db gastos_restauracao_teste --input 'C:\Users\SEU_USUARIO\Backups\gastos-2026-12-01.gastosbackup'
```

Restaure apenas arquivos de origem confiável: a autenticação criptográfica detecta alteração sem a senha, mas um arquivo criado por quem conhece a senha pode conter comandos SQL perigosos. Compare privadamente tabelas e informações esperadas; não envie os resultados nem dados financeiros para logs públicos. Um destino existente causa falha sem substituição. Se a criação funcionar e a restauração falhar, o banco recém-criado permanece para inspeção; não há exclusão automática. Para retestar, escolha outro nome. A recuperação de produção exige um procedimento separado e revisão humana: este comando não troca o banco utilizado pela aplicação.

## Proteção e limites

O formato `GASTOS01` usa AES-256-GCM com salt aleatório de 16 bytes, nonce aleatório de 12 bytes, tag de 128 bits e PBKDF2-HMAC-SHA-256 com 600.000 iterações. Dados não criptografados passam pela memória do processo, sem arquivo temporário em texto claro; o dump compactado está limitado a 64 MiB. A ferramenta tenta restringir permissões do arquivo ao proprietário e falha se não conseguir. Execute o arquivo-fonte Java a partir do próprio repositório; a ferramenta recusa outra pasta Git para evitar salvar acidentalmente no projeto. Comandos externos têm limite de 60 segundos, ajustável pela variável `GASTOS_BACKUP_TIMEOUT_SECONDS` entre 1 e 300. O timeout termina o cliente Docker, mas não garante a interrupção do processo dentro do contêiner. Após timeout ou falha de restauração, o estado do banco novo é indeterminado: não repita nem utilize o banco antes de inspecionar a execução e o destino. O usuário ainda deve proteger o computador, controlar acesso ao diretório e armazenar a cópia em local seguro separado do computador, com cópia adicional de recuperação. O formato não foi auditado externamente.

O backup não inclui variáveis de ambiente, senhas, chaves externas, configurações de serviços, volumes não pertencentes ao banco, roles ou privilégios PostgreSQL. Desde V8, um backup de banco pode conter envelopes cifrados de credenciais e reservas de nonce, mas não a chave externa. Restaurar backup antigo também pode restaurar credenciais ou consentimentos anteriormente desativados; não reative integração até reconciliar revogações, versões e estado com uma âncora externa confiável. A recuperação de envelope e chave foi testada apenas com dados sintéticos, não com um cofre real. Documente a recuperação desses elementos separadamente sem colocar segredos no repositório. O nome do usuário de aplicação precisa permanecer igual ao restaurar, pois é a identidade proprietária dos dados. A ferramenta não agenda backups, não envia cópias para a nuvem e não verifica automaticamente uma restauração após criação. Combine frequência e retenção com o volume de alterações, mantenha mais de uma cópia e execute testes de restauração periódicos com suas cópias reais antes de confiar nelas. A existência do arquivo não prova que é recuperável.

## Teste automatizado sintético

`python scripts/backup/test_backup.py` cria um contêiner PostgreSQL temporário e testa arquivo cifrado, senha errada, violação de integridade, restauração, recusa de sobrescrever arquivo ou banco existente, proteção do repositório e timeout. Não usa dados reais. A prova de tempo limite inicia um processo que emite um aviso de diagnóstico antes de sinalizar que está pronto pela saída padrão. O controlador precisa interrompê-lo dentro do prazo depois que o teste confirmar que o processo está vivo. Para executar, use Docker, Python, Git e Java 21. O coordenador deve incluir esse comando no portão geral e relatar seu resultado real.

Referências: [PostgreSQL: pg_dump](https://www.postgresql.org/docs/17/app-pgdump.html), [PostgreSQL: pg_restore](https://www.postgresql.org/docs/17/app-pgrestore.html), [OWASP: armazenamento criptográfico](https://cheatsheetseries.owasp.org/cheatsheets/Cryptographic_Storage_Cheat_Sheet.html).


O ensaio restaura um vínculo V9 e os [recibos sintéticos da V34](DATABASE.md#v34--recibos-de-decisão-sintética). Confere a decisão aplicada na geração 1 com revisão manual `9007199254740993`, a recusa sem referências e o histórico após voltar ao mesmo item na geração 3. Depois da restauração, desfaz o vínculo com outra chave e confere os recibos antigo e novo. Essa prova usa dados fictícios. A recuperação da instalação do titular com a chave guardada fora da máquina continua pendente na [GAST-3](https://tjprojects.atlassian.net/browse/GAST-3).
