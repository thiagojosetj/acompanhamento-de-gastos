# Handover e execução local

## Retomar no Codex

Abra o chat no projeto **Projeto acompanhamento de gastos**, vinculado à pasta deste repositório. Se pedir ao Codex que crie o chat, ele deve confirmar o projeto pela pasta e pelo host antes de enviar o [prompt de continuidade](PROMPT_COORDENADOR.md). Para execução e validação da aplicação, siga os passos abaixo.

## Antes de começar
Instale JDK 21, Maven 3.9, Node.js e Docker Desktop com engine Linux iniciado. A versão atual é um protótipo local: não está hospedada, não possui hospedagem, backup automatizado, criptografia de disco própria, integração bancária real, recuperação de senha ou autenticação multifator. Há preparação para acesso privado por HTTPS, backup criptografado e conector experimental sandbox, ainda não ativados no ambiente real. Não exponha o servidor nem o banco à internet. Faça testes com dados fictícios até preparar backup, proteção do dispositivo e revisão de segurança.

## Portão reproduzível no Windows
Na raiz do repositório, execute `pwsh -NoProfile -File scripts/verify.ps1`. O script cria e remove seu próprio contêiner PostgreSQL temporário, usa dados sintéticos e executa Maven clean verify, testes JavaScript, verificações de acesso remoto, testes de backup sintético e PIT. Docker deve estar disponível; uma falha de teste não é ignorada. O PMD analisa código Java principal; testes não são analisados por PMD. PIT grava relatórios em `backend/target/pit-reports`; examine sobreviventes, pois sucesso do comando não significa 100% de mutações eliminadas.

## Experimentar no próprio computador
Os comandos a seguir iniciam um banco persistente local separado do banco temporário dos testes. Escolha senhas fortes e não as envie pelo chat ou coloque no Git. Abra PowerShell na raiz do projeto:

```powershell
$env:POSTGRES_USER = 'gastos_local'
$env:POSTGRES_DB = 'gastos_local'
$credentialInput = Read-Host 'Senha nova do banco' -AsSecureString
$env:POSTGRES_PASSWORD = [System.Net.NetworkCredential]::new('', $credentialInput).Password
$env:DB_PASSWORD = $env:POSTGRES_PASSWORD
docker volume create gastos_local_data
docker run -d --name gastos-local-db -e POSTGRES_USER -e POSTGRES_PASSWORD -e POSTGRES_DB -p 127.0.0.1:5433:5432 -v gastos_local_data:/var/lib/postgresql/data postgres:17-alpine
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:5433/gastos_local'
$env:DB_USERNAME = $env:POSTGRES_USER
$env:APP_USERNAME = Read-Host 'Nome de usuário do aplicativo'
$credentialInput = Read-Host 'Senha nova do aplicativo (12 a 72 bytes UTF-8)' -AsSecureString
$env:APP_PASSWORD = [System.Net.NetworkCredential]::new('', $credentialInput).Password
mvn -B -f backend/pom.xml -DskipTests package
java -jar backend/target/gastos-0.2.0-SNAPSHOT.jar
```

Abra `http://127.0.0.1:8080/` no mesmo computador. As variáveis devem estar definidas na janela que executa Java. O comando `docker run` cria o contêiner apenas uma vez; nos próximos usos, inicie-o com `docker start gastos-local-db` e informe novamente as variáveis. As senhas de banco e aplicativo são independentes; não use senhas de bancos reais. A senha fica disponível no ambiente do processo e o Docker mantém configurações do contêiner acessíveis a administradores locais. O volume persiste após desligar o contêiner; preserve-o para manter os dados. Prepare e teste backups protegidos antes de confiar no armazenamento. Alterar `APP_USERNAME` muda a identidade proprietária e seus lançamentos não aparecerão na nova identidade; volte ao nome original. Mudança de senha do PostgreSQL requer procedimento próprio, não basta mudar a variável.

Para interromper a aplicação, use Ctrl+C no terminal do Java; `docker stop gastos-local-db` para o contêiner sem apagar o volume. O aplicativo recusa iniciar sem configurações de acesso. Se a porta 5433 estiver ocupada, escolha outra porta local e ajuste `DB_URL`. Os comandos foram preparados para Windows; a instalação de um banco persistente e os passos acima ainda precisam de validação pelo operador no ambiente de uso.

## Mapa e cuidados
`backend/src/main/java/.../domain`: regras financeiras; `ledger`: API e acesso ao banco com filtro de proprietário; `security`: sessão e CSRF; `resources/db/migration`: migrações Flyway imutáveis; `resources/static`: interface; `backend/src/test`: testes sintéticos. [INTEGRACOES.md](INTEGRACOES.md) registra pesquisa de provedores. Não confunda compra e pagamento de fatura; transferências próprias não são gastos; totais manuais não são saldo e não comprovam cobertura de contas. Nunca coloque credenciais bancárias, extratos ou informações reais em logs, fixtures ou Git.

## Recursos preparados nesta etapa
[BACKUP.md](BACKUP.md) explica cópia criptografada e restauração não destrutiva, verificada com dados sintéticos. [ACESSO_REMOTO.md](ACESSO_REMOTO.md) explica a preparação de acesso privado via Tailscale Serve; ainda não instalado, ativado ou testado em telefone. [PLUGGY.md](PLUGGY.md) documenta o adaptador experimental limitado ao sandbox, sem rota, persistência ou conexão real.
