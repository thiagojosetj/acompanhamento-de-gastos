# Clara no Windows com diário persistente

## Como usar

Escolha um computador pessoal confiável com Windows de 64 bits e JDK 21. Use apenas dados fictícios enquanto a recuperação do ambiente pessoal estiver pendente. A sessão local atende um único perfil do Windows.

1. Extraia o pacote em uma pasta própria. Use **Criar-Diario.cmd** só na primeira vez. A criação falha quando a pasta do diário já existe.
2. Entre em [Clara](http://127.0.0.1:18181/) com o usuário e a senha exibidos na janela. Uma nova senha é gerada a cada abertura. Não compartilhe a tela nem salve a senha no navegador.
3. Aguarde a confirmação dos lançamentos antes de sair. Pressione Enter na janela e aguarde a mensagem de encerramento.
4. Nas próximas sessões, use **Abrir-Diario.cmd**. O endereço e a identidade permanecem iguais. O navegador pode oferecer a instalação da janela web. O iniciador ainda precisa estar em execução.

Os registros ficam em `%LOCALAPPDATA%\ClaraDiario-v1`. Mover ou substituir a pasta de binários não cria outro diário. O perfil contém um PostgreSQL 17 próprio e credenciais protegidas pela DPAPI do usuário. Os arquivos do banco permanecem em disco sem criptografia própria. Proteja a sessão e o disco do Windows. Quem controla essa conta pode abrir o diário.

O iniciador restringe a pasta ao usuário, recusa uma segunda instância e abre banco e aplicação em 127.0.0.1. O aplicativo usa um papel PostgreSQL sem privilégios administrativos. Uma nova instalação do Windows ou a perda do perfil pode impedir a recuperação das credenciais. A persistência não substitui o backup.

## Se a abertura falhar

- Se a porta 18181 estiver ocupada, confira se o diário já está aberto. Evite encerrar processos desconhecidos.
- Se a primeira inicialização tiver parado antes de concluir, preserve a pasta inteira. Depois da criação confirmada do banco, tente **Abrir-Diario.cmd**. Se não houver marcador `ready`, peça uma inspeção da criação parcial. Uma interrupção abrupta pode deixar um arquivo temporário de inicialização na pasta privada.
- Em caso de falha de encerramento, preserve o perfil e confirme a parada antes de tentar novamente. Não apague o arquivo de controle do PostgreSQL. A validação de travas e a recuperação após interrupção cabem ao banco.
- Não envie essa pasta, logs, senhas ou cópias ao GitHub. Não copie o banco enquanto estiver em uso.

## Montagem e verificação

Monte uma pasta de distribuição fora do Git. Copie os dois arquivos CMD e `ClaraLocal.java`. Inclua o JAR gerado pelo build como `app.jar`, uma distribuição nativa confiável de PostgreSQL 17 em `pg` com `bin`, `lib` e `share`, e o driver JDBC do próprio JAR (`BOOT-INF/lib/postgresql-<versão>.jar`) como `postgresql.jar`. Use o JDK 21 em `%ProgramFiles%\Java\jdk-21*` ou configure `JAVA_HOME` para sua instalação confiável.

Execute `python -B scripts/local/verify-local.py "<pasta do pacote>"` no Windows. O ensaio redireciona o perfil para uma pasta temporária, testa a API privada, cria e edita uma despesa, recusa uma segunda instância e uma segunda criação, reabre o diário, confere a mesma despesa e encerra a sessão. O ensaio bem-sucedido remove apenas o perfil sintético. A CI Linux não exercita o iniciador para Windows.
