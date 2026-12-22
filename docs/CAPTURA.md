# Do celular para o diário

Use o endereço fixo do diário persistente em HTTPS privado ou localhost. Use um aparelho seu, com bloqueio de tela. O modo de bolso precisa de Web Crypto, Web Locks, armazenamento local, Cache Storage e service worker. Prefira o mesmo navegador e perfil. Ao instalar como aplicativo, faça a preparação dentro dele. A prévia descartável troca de usuário e pode trocar de endereço.

1. Entre no diário. Abra **Mais seções → Captura offline → Preparar neste aparelho**. A Clara confere a sessão, instala a [tela de captura](OFFLINE.md) e verifica seus quatro arquivos antes de anunciar disponibilidade. Crie uma senha exclusiva para o [cofre](COFRE_LOCAL.md).
2. Abra a [captura](BOLSO.md) e faça um teste desconectado. Mesmo com o PC desligado, o endereço inicial sem parâmetros pode abrir a captura quando a rede falhar. Em caso de erro HTTP do servidor, tente o caminho `/bolso.html`. O navegador pode remover o cache por falta de espaço. Não limpe os dados do site. Reconecte para reparar a instalação se necessário.
3. De volta à rede, entre no mesmo diário e abra novamente a seção. Escolha **Preparar neste aparelho**, informe a senha do cofre e toque em **Preparar lote do aparelho**. Os itens aparecem como texto no campo de CSV. Confira o que vai enviar. A prévia consulta o diário. Apenas confirmar a importação grava no servidor. Nenhum item sai do cofre nessa etapa.
4. Quando estiver tudo certo, use **Conferir e limpar já importados**. Essa ação envia os itens à prévia do diário, verifica os identificadores e cada campo na mesma ordem e pede confirmação para remover do aparelho somente os marcados como já importados. Um conflito ou um lançamento novo permanece. Se editar o CSV, guarde o original até conferir manualmente as diferenças.
5. Remova o cofre somente quando estiver vazio. Desativar o acesso offline remove o registro e os arquivos da tela, preservando os rascunhos cifrados. Feche as abas para concluir a desativação.

A recuperação depende da senha, do navegador e do endereço originais. Sem a senha não há redefinição. A cópia de segurança do PC contém somente dados que já chegaram ao diário. O servidor e a rede privada precisam estar disponíveis para login, consulta do histórico e confirmação.

O ensaio do painel usa um contexto separado do navegador com largura de 320 pixels, interrupção de rede, senha incorreta, captura, bloqueio, recarga, reconexão, importação e remoção. Os dados e as senhas são fictícios.
