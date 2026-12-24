# Clara no Windows com diário persistente

## Como usar

Escolha um computador pessoal confiável com Windows de 64 bits e JDK 21. Use apenas dados fictícios enquanto a recuperação do ambiente pessoal estiver pendente. A sessão local atende um único perfil do Windows.

1. Extraia o pacote em uma pasta própria. Use **Criar-Diario.cmd** só na primeira vez. A criação falha quando a pasta do diário já existe.
2. Entre em [Clara](http://127.0.0.1:18181/) com o usuário e a senha exibidos na janela. Uma nova senha é gerada a cada abertura. Não compartilhe a tela nem salve a senha no navegador.
3. Aguarde a confirmação dos lançamentos antes de sair. Pressione Enter na janela e aguarde a mensagem de encerramento.
4. Nas próximas sessões, use **Abrir-Diario.cmd**. O endereço e a identidade permanecem iguais. O navegador pode oferecer a instalação da janela web. O iniciador ainda precisa estar em execução.

Os registros ficam em `%LOCALAPPDATA%\ClaraDiario-v1`. Mover ou substituir a pasta de binários não cria outro diário. O perfil contém um PostgreSQL 17 próprio e credenciais protegidas pela DPAPI do usuário. Os arquivos do banco permanecem em disco sem criptografia própria. Proteja a sessão e o disco do Windows. Quem controla essa conta pode abrir o diário.

O iniciador restringe a pasta ao usuário, recusa uma segunda instância e abre banco e aplicação em 127.0.0.1. O aplicativo usa um papel PostgreSQL sem privilégios administrativos. Uma nova instalação do Windows ou a perda do perfil pode impedir a recuperação das credenciais. A persistência não substitui o backup.

Para abrir o mesmo diário pelo celular, comece por **Verificar-Celular.cmd**, que confere as pré-condições locais sem iniciar o diário nem o acesso privado. Encerre a sessão do PC e siga o [roteiro de acesso privado](../../docs/ACESSO_REMOTO.md#diário-persistente-do-pacote-windows) antes de usar **Abrir-Celular.cmd**. O Tailscale oficial deve estar instalado e conectado nos dois aparelhos. O titular precisa revisar as permissões da tailnet e habilitar HTTPS. O iniciador exige confirmação e mantém o Serve temporário enquanto a sessão estiver aberta.

Para incluir a leitura pessoal dos bancos pelo celular, use **Abrir-Bancos-Celular.cmd**. Confirme separadamente o acesso privado e as consultas bancárias na janela do Windows. O iniciador verifica Tailscale antes de solicitar os itens e as credenciais do Passport. Entre apenas pela URL HTTPS verificada. A leitura se limita às conexões selecionadas, por até duas horas; a sessão expira após 30 minutos de inatividade. A expiração da autorização bancária mantém o diário aberto. Pressione Enter na janela para parar o acesso e encerrar o diário.

**Abrir-Bancos.cmd** permite consultas bancárias somente no PC, enquanto **Abrir-Celular.cmd** abre o diário sem consultar o Passport. Todos esses iniciadores usam o mesmo diário persistente, inclusive os registros reais já gravados. A prévia descartável **Abrir-Clara.cmd** é independente. Valide a recuperação e o acesso privado com dados fictícios antes de usar o diário pessoal.

## Se a abertura falhar

- Se a porta 18181 estiver ocupada, confira se o diário já está aberto. Evite encerrar processos desconhecidos.
- Se a primeira inicialização tiver parado antes de concluir, preserve a pasta inteira. Depois da criação confirmada do banco, tente **Abrir-Diario.cmd**. Se não houver marcador `ready`, peça uma inspeção da criação parcial. Uma interrupção abrupta pode deixar um arquivo temporário de inicialização na pasta privada.
- Após o `initdb` concluir com sucesso, o iniciador aguarda brevemente a finalização de seus processos descendentes observados e confere os arquivos do banco antes de iniciar o PostgreSQL. Se a criação falhar, o perfil parcial permanece preservado, sem reinicialização automática.
- Em caso de falha de encerramento, preserve o perfil e confirme a parada antes de tentar novamente. Não apague o arquivo de controle do PostgreSQL. A validação de travas e a recuperação após interrupção cabem ao banco.
- Não envie essa pasta, logs, senhas ou cópias ao GitHub. Não copie o banco enquanto estiver em uso.

## Salvar e recuperar uma cópia

1. Encerre o diário com Enter. Abra **Salvar-Copia.cmd** e digite uma frase secreta longa e exclusiva duas vezes. Ela precisa ter pelo menos 12 caracteres. A senha da cópia é escolhida por você e não muda quando o diário é reaberto.
2. O arquivo `.gastosbackup` fica em `%LOCALAPPDATA%\ClaraDiario-v1\copias`. Guarde a senha separadamente. Sem ela não há recuperação. Uma cópia no mesmo computador também pode ser perdida com o disco. O iniciador não envia nada para a nuvem.
3. Com o diário fechado, abra **Restaurar-Copia.cmd**, escolha apenas uma cópia que você mesmo criou por esse iniciador e digite a senha. A restauração verifica a integridade do arquivo antes de criar uma nova pasta. O banco recuperado fica em `%LOCALAPPDATA%\ClaraRecuperado-v1`.
4. Use **Abrir-Recuperado.cmd** para conferir os lançamentos, as datas e os centavos. Feche a sessão com Enter. **Abrir-Diario.cmd** sempre aponta para o original. Alterações feitas na cópia ficam separadas e não são incorporadas ao diário principal.

O utilitário reutiliza o formato criptografado do projeto e as ferramentas `pg_dump` e `pg_restore` do PostgreSQL 17. O limite do dump lógico é 64 MiB. As credenciais do banco de origem não são transferidas. A recuperação cria novas credenciais e confere os registros com proprietário no esquema público contra a identidade local. Não abra arquivos de terceiros nem arquivos de outra aplicação ou de outro tipo de instalação.

Uma restauração sempre exige um destino novo. Se já existir uma recuperação ou se uma incompatibilidade interromper o processo após criar a pasta, o iniciador a preserva para inspeção. Para outro ensaio, confirme o encerramento de todos os processos da cópia e preserve a pasta recuperada inteira com outro nome, em local privado. Mantenha o original intacto. O utilitário não agenda backups nem promove o banco recuperado ao principal.

## Montagem e verificação

Monte uma pasta de distribuição fora do Git. Copie os arquivos CMD de `scripts/local`, `ClaraLocal.java`, `ClaraTailnet.ps1` e `ClaraMobileReadiness.ps1`. Inclua o JAR gerado pelo build como `app.jar`, uma distribuição nativa confiável de PostgreSQL 17 em `pg` com `bin`, `lib` e `share`, incluindo `pg_dump.exe` e `pg_restore.exe`, e o driver JDBC do próprio JAR (`BOOT-INF/lib/postgresql-<versão>.jar`) como `postgresql.jar`. A [página do PostgreSQL para Windows](https://www.postgresql.org/download/windows/) indica o [arquivo de binários da EDB](https://www.enterprisedb.com/download-postgresql-binaries). Confira a soma publicada e preserve as licenças. Use o JDK 21 em `%ProgramFiles%\Java\jdk-21*` ou configure `JAVA_HOME` para sua instalação confiável.

Gere também `finance-tools.jar` com o JDK 21. Na raiz do repositório, aponte `$pacote` para a pasta externa de distribuição e execute no PowerShell.

```powershell
$classes = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString('N'))
javac -Xlint:all -Werror -d $classes scripts/backup/FinanceBackup.java
if ($LASTEXITCODE) { throw 'Falha ao compilar a ferramenta de backup' }
jar --create --file (Join-Path $pacote 'finance-tools.jar') -C $classes .
if ($LASTEXITCODE) { throw 'Falha ao empacotar a ferramenta de backup' }
```

Execute `python -B scripts/local/verify-local.py "<pasta do pacote>"` no Windows. O ensaio redireciona o perfil para uma pasta temporária, testa a API privada, cria e edita uma despesa, recusa uma segunda instância e uma segunda criação, reabre o diário, confere a mesma despesa e encerra a sessão. O ensaio bem-sucedido remove apenas o perfil sintético. A CI Linux não exercita o iniciador para Windows.

Em caso de falha na inicialização sintética, o verificador informa a última etapa fixa recebida do iniciador, como `initdb`, `cluster`, `postgres` ou `aplicacao`, sem imprimir senhas ou texto bruto de processos externos. A saída antecipada e o fechamento do canal também recebem mensagens fixas. A etapa permite localizar a falha e não estabelece sua causa.

Execute também `python -B scripts/local/verify-backup.py "<pasta do pacote>"` no Windows. O segundo ensaio confere a rejeição de senha incorreta e de arquivo alterado, a recuperação em uma pasta própria, a recusa de sobrescrita e a reabertura dos dois diários com o lançamento editado.
