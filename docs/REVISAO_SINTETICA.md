# Ensaio local de revisão de capturas

A [GAST-20](https://tjprojects.atlassian.net/browse/GAST-20) usa um servidor de teste e um banco descartável para conferir a inicialização e a autenticação com dados fictícios. O ensaio roda separado do painel de uso. Não conecte uma conta, não use credenciais reais e não publique a porta. A fila e a agenda permanecem desligadas.

## Preparar e encerrar

Use PowerShell 7.2 ou posterior, JDK 21, Maven e o Docker local com contêineres Linux. Use um terminal sem configurações da aplicação, de banco, de Docker ou de opções da JVM e do Maven herdadas. O lançador só aceita o socket local do Linux ou o pipe do Docker Desktop Linux no Windows. Ele não troca o contexto do Docker.

Prepare a imagem e o cache local das dependências na raiz da cópia de desenvolvimento. Esta preparação pode baixar pacotes. O lançador usa o Maven em modo offline e só usa a imagem já presente.

```powershell
docker pull postgres:17-alpine
mvn -B -f backend/pom.xml test-compile org.apache.maven.plugins:maven-dependency-plugin:3.10.0:build-classpath '-Dmdep.outputFile=target/review-classpath.txt' '-DincludeScope=runtime'
```

Para conferir a inicialização, a autenticação e o descarte sem digitar uma senha, execute o ensaio curto.

```powershell
pwsh -NoProfile -File scripts/review/Start-SyntheticReview.ps1 -SmokeTest
```

Para abrir um ensaio interativo, use o mesmo comando sem `-SmokeTest`.

```powershell
pwsh -NoProfile -File scripts/review/Start-SyntheticReview.ps1
```

1. Crie no terminal uma senha fictícia de pelo menos 12 caracteres e no máximo 72 bytes UTF-8. Use o usuário `demo`. Não copie a senha para arquivos, URLs ou histórico de comandos.
2. Use o endereço completo que o processo imprime, inclusive o caminho aleatório e a barra final. Cada início escolhe portas e caminho novos. Esta etapa permite entrar, consultar o estado do ensaio e sair. As consultas de dados, as decisões e a tela chegam em etapas posteriores.
3. Ao terminar, pressione **Enter** no terminal original. Isso encerra o servidor e remove o contêiner criado nessa execução. Sair da sessão HTTP mantém o ensaio em execução. Uma nova execução começa com dados fictícios novos.
4. Se o terminal ou o Docker cair antes da limpeza, a remoção não é garantida. Confira os contêineres locais. Se o lançador informar falha de limpeza, use o identificador informado para conferir somente o contêiner desse ensaio. Não faça limpeza global.

## Limites do ambiente

O [lançador](../scripts/review/Start-SyntheticReview.ps1) recusa opções herdadas de aplicação e conexão antes de compilar. Ele cria um PostgreSQL 17 novo com diretório de dados em `tmpfs`, porta publicada em `127.0.0.1` e senha aleatória entregue pela entrada padrão. A JVM do ensaio recebe um conjunto fechado de variáveis. A aplicação não lê o destino de uma instalação nem aceita uma URL ou perfil como argumento.

Antes de criar o esquema, [ReviewDatabase](../backend/src/test/java/br/com/gastosdemo/ReviewDatabase.java) verifica o banco, o usuário, o esquema corrente e a presença de um esquema de controle aleatório pertencente ao usuário de teste. A verificação se repete em cada nova conexão, inclusive nas migrações. O Flyway usa um esquema isolado por execução.

[ReviewWeb](../backend/src/test/java/br/com/gastosdemo/ReviewWeb.java) exige os perfis `synthetic-review` e `synthetic-integration` sem `remote`. O servidor local usa HTTP em IPv4, sem proxy e sem acesso pelo celular. Exige endereço e origem locais, respostas sem armazenamento em cache, sessão própria e CSRF nas alterações. A sessão expira após 15 minutos de inatividade. O portão confere a ausência de `br/com/gastosdemo` e `review-demo` no JAR comum.

Este ensaio pressupõe computador, ferramentas, imagem e cache locais confiáveis. Não atesta consentimento bancário, suporte ao acesso remoto ou recuperação de uma instalação real.

A API de estado permite conferir a entrada com o usuário fictício e CSRF. As consultas, as decisões e a tela ganham incrementos próprios.
