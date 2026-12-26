# Clara no Windows

O ZIP entrega a aplicação, as ferramentas do PostgreSQL 17, os iniciadores e um exemplo fictício. Ele precisa de Windows de 64 bits, JDK 21 e navegador. A montagem roda localmente, sem instalar serviços, publicar binários ou procurar credenciais na máquina.

## Usar um pacote montado

Para ensaiar sem chaves, abra `Testar-Bancos.html`. Se já autorizou conexões pessoais no Passport, a [verificação opcional](VERIFICAR_PASSPORT.md) fica em `Verificar-Bancos.cmd`. Ela usa o JDK 21 e o JAR do pacote em um terminal privado. Exige confirmação, não inicia o PostgreSQL e não compartilha a seleção com os iniciadores do diário. O teste local do pacote confere que uma entrada redirecionada encerra a verificação antes de abrir o servidor.

Extraia a pasta **Clara** inteira em local de confiança e abra **00-Comece-aqui.html**. Execute os comandos com duplo clique no Explorador. Não altere a pasta de dados e não envie cópias pelo GitHub. Nenhuma etapa exige informar senhas pelo chat.

| Objetivo | Arquivo |
| --- | --- |
| Começar vazio e apagar os testes ao encerrar | `Abrir-Clara.cmd` |
| Ensaiar contas fictícias e a agenda sem iniciar o diário | [Testar-Bancos.html](ENSAIO_OFFLINE.md) |
| Conferir HTTPS, entrada, consulta fictícia e saída pelo telefone | [Configurar-Celular.html](ACESSO_REMOTO.md#diário-persistente-do-pacote-windows) |
| Criar o diário persistente de testes pela primeira vez | `Criar-Diario.cmd` |
| Voltar ao diário persistente | `Abrir-Diario.cmd` |
| Conferir as permissões do Passport sem abrir o diário | `Verificar-Bancos.cmd` |
| Consultar os bancos no PC | `Abrir-Bancos.cmd` |
| Conferir os requisitos locais para acesso pelo celular | `Verificar-Celular.cmd` |
| Abrir o diário no celular sem consultar os bancos | `Abrir-Celular.cmd` |
| Abrir o diário e consultar os bancos no celular | `Abrir-Bancos-Celular.cmd` |
| Salvar uma cópia protegida por senha | `Salvar-Copia.cmd` |
| Recuperar uma cópia em outro banco | `Restaurar-Copia.cmd` |
| Conferir a recuperação separadamente | `Abrir-Recuperado.cmd` |

Use apenas dados fictícios ao testar. Os iniciadores do diário persistente compartilham os registros do mesmo perfil, inclusive os dados pessoais já gravados. Em cada sessão, o comando exibe uma nova senha de acesso. Ao terminar, aguarde as confirmações no painel, saia e pressione Enter na janela do iniciador. Antes de ativar consultas bancárias pelo celular, confira os requisitos de HTTPS privado e as duas autorizações na janela do PC. A expiração bancária não encerra o diário. Consulte os passos da [prévia descartável](../scripts/preview/LEIA-ME.md), do [diário persistente](../scripts/local/LEIA-ME.md) e do [acesso privado](ACESSO_REMOTO.md). A cópia não é automática e os arquivos do banco local não recebem criptografia própria.

## Montar a partir dos fontes

O montador usa também o Node.js do portão web para gerar o ensaio bancário. O HTML pronto pode ser aberto diretamente no navegador. Quem usa o ZIP não precisa instalar o Node.js.

Comece pela `main` que inclui os PRs #34, #40 e #41. Use Git, Python 3.11 ou mais recente, JDK 21 e um JAR de produção recém-gerado pelo [portão do projeto](HANDOVER.md#portão-reproduzível-no-windows). O montador compara os recursos do JAR com os arquivos versionados e exige fontes de produção limpas. Confira a procedência dos artefatos, pois a validação não inspeciona o conteúdo de todas as classes compiladas nem das bibliotecas de terceiros.

O [PostgreSQL para Windows](https://www.postgresql.org/download/windows/) indica os [binários da EDB](https://www.enterprisedb.com/download-postgresql-binaries). O montador exige o ZIP de 64 bits `postgresql-17.12-4-windows-x64-binaries.zip`. Ele confere o [SHA-256 publicado pela EDB](https://get.enterprisedb.com/postgresql/postgresql-17.12-4-windows-x64-binaries.zip.sha256) antes de ler as entradas. Uma mudança de versão exige revisar o binário e atualizar o valor fixado no montador.

Na raiz do repositório, informe um caminho de saída novo em uma pasta já existente fora de árvores Git. O exemplo usa a pasta acima do repositório.

```powershell
python -B scripts/local/test_package_windows.py
python -B scripts/local/package-windows.py --postgres ..\postgresql-17.12-4-windows-x64-binaries.zip --output ..\Clara-Windows.zip
```

O montador exige a classe `PassportCheckConsole` no pacote Java do Pluggy para que o atalho `Verificar-Bancos.cmd` tenha o console correspondente. Se a classe faltar, gere novamente o JAR de produção a partir dos fontes atuais antes de repetir a montagem.

O montador seleciona arquivos explícitos dos iniciadores, guia, CSV e JAR. Compila a ferramenta de cópias e confere os iniciadores Java. O PostgreSQL vem com as licenças do servidor e das ferramentas. A saída não deve conter banco inicializado, login, senha, backup ou dados pessoais. O script não baixa arquivos nem substitui uma saída existente.

Extraia o ZIP em uma pasta nova e execute os ensaios com todos os diários fechados. Ajuste a pasta de destino ao local usado na extração.

```powershell
python -B scripts/preview/verify-preview.py ..\Clara
python -B scripts/local/verify-local.py ..\Clara
python -B scripts/local/verify-backup.py ..\Clara
```

O último ensaio usa o perfil artificial para conferir a restauração de uma despesa editada. A validação de uma cópia pessoal é uma etapa separada do titular.
