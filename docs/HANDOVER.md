# Handover e execução local

## Retomar no Codex

Abra o chat no projeto **Projeto acompanhamento de gastos**, vinculado à pasta deste repositório. Se pedir ao Codex que crie o chat, ele deve confirmar o projeto pela pasta e pelo host antes de enviar o [prompt de continuidade](PROMPT_COORDENADOR.md). Para execução e validação da aplicação, siga os passos abaixo.

## Antes de começar

As entregas atuais seguem para [`main`](https://github.com/thiagojosetj/acompanhamento-de-gastos/tree/main). Antes de retomar uma cópia antiga, confira `git status --short --branch` e `git worktree list`. Preserve as alterações locais ao escolher a cópia de desenvolvimento. Em cada computador, confira o [Jira do Gastos](JIRA.md) antes de trabalhar e registre as evidências após a entrega.

Para o portão completo, instale JDK 21, Maven 3.9, Node.js, Python 3.11 ou mais recente, PowerShell 7 e Docker Desktop com contêineres Linux. Para executar o diário, use o [roteiro de banco persistente](#experimentar-no-próprio-computador). O [ensaio da revisão](REVISAO_SINTETICA.md) tem banco descartável e processo próprios. Nenhum dado do ensaio deve entrar no diário.

O diário roda localmente. Hospedagem, backup agendado, criptografia de disco própria, recuperação de senha e autenticação multifator continuam fora desta entrega. A leitura pessoal opcional pelo [Passport](SERVICO_PASSPORT.md) exige autorização do titular. Os testes em ambiente isolado não comprovam a disponibilidade de produtos e movimentos reais da instituição. Não exponha o servidor nem o banco à internet. Use dados fictícios até preparar o backup, proteger o dispositivo e rever a segurança.

## Portão reproduzível no Windows
Na raiz do repositório, execute `pwsh -NoProfile -File scripts/verify.ps1`. O script cria e remove o próprio PostgreSQL temporário. Com dados fictícios, executa Maven `clean verify`, confere se a demonstração está fora do JAR, testa o JavaScript e verifica a prontidão do acesso remoto, o backup e as mutações do PIT. O PMD analisa o Java de produção. Confira os testes e as mutações sobreviventes em `backend/target/surefire-reports` e `backend/target/pit-reports`. O sucesso do comando não significa eliminação de todas as mutações.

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
$credentialInput = Read-Host 'Senha nova do aplicativo (mínimo de 12 caracteres e máximo de 72 bytes UTF-8)' -AsSecureString
$env:APP_PASSWORD = [System.Net.NetworkCredential]::new('', $credentialInput).Password
mvn -B -f backend/pom.xml -DskipTests package
java -jar backend/target/gastos-0.2.0-SNAPSHOT.jar
```

Abra `http://127.0.0.1:8080/` no mesmo computador. As variáveis devem estar definidas na janela que executa Java. O comando `docker run` cria o contêiner apenas uma vez; nos próximos usos, inicie-o com `docker start gastos-local-db` e informe novamente as variáveis. As senhas de banco e aplicativo são independentes; não use senhas de bancos reais. A senha fica disponível no ambiente do processo e o Docker mantém configurações do contêiner acessíveis a administradores locais. O volume persiste após desligar o contêiner; preserve-o para manter os dados. Prepare e teste backups protegidos antes de confiar no armazenamento. Alterar `APP_USERNAME` muda a identidade proprietária e seus lançamentos não aparecerão na nova identidade; volte ao nome original. Mudança de senha do PostgreSQL requer procedimento próprio, não basta mudar a variável.

Para interromper a aplicação, use Ctrl+C no terminal do Java; `docker stop gastos-local-db` para o contêiner sem apagar o volume. O aplicativo recusa iniciar sem configurações de acesso. Se a porta 5433 estiver ocupada, escolha outra porta local e ajuste `DB_URL`. Os comandos foram preparados para Windows; a instalação de um banco persistente e os passos acima ainda precisam de validação pelo operador no ambiente de uso.

Para conferir o painel em uma instância de testes vazia, consulte o [exemplo de um mês](../README.md#exemplo-de-um-mês). A importação grava dados no banco escolhido para a aplicação.

Para experimentar com dados fictícios em uma instância descartável sem Docker, veja a [prévia para Windows](../scripts/preview/LEIA-ME.md), com montagem manual e ensaio sintético do pacote.

## Mapa e cuidados
`backend/src/main/java/.../domain`: regras financeiras; `ledger`: API e acesso ao banco com filtro de proprietário; `security`: sessão e CSRF; `resources/db/migration`: migrações Flyway imutáveis; `resources/static`: interface; `backend/src/test`: testes sintéticos. [INTEGRACOES.md](INTEGRACOES.md) registra pesquisa de provedores. Não confunda compra e pagamento de fatura; transferências próprias não são gastos; totais manuais não são saldo e não comprovam cobertura de contas. Nunca coloque credenciais bancárias, extratos ou informações reais em logs, fixtures ou Git.

## Recursos preparados nesta etapa
[BACKUP.md](BACKUP.md) explica cópia criptografada e restauração não destrutiva, verificada com dados sintéticos. [ACESSO_REMOTO.md](ACESSO_REMOTO.md) explica a preparação de acesso privado via Tailscale Serve; ainda não instalado, ativado ou testado em telefone. [PLUGGY.md](PLUGGY.md) documenta o adaptador experimental limitado ao sandbox, sem rota, persistência ou conexão real.
