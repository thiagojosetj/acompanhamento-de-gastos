# Do celular para o diário

Use o endereço fixo do diário persistente em HTTPS privado ou localhost. Use um aparelho seu, com bloqueio de tela. O modo de bolso precisa de Web Crypto, Web Locks, armazenamento local, Cache Storage e service worker. Prefira o mesmo navegador e perfil. Ao instalar como aplicativo, faça a preparação dentro dele. A prévia descartável troca de usuário e pode trocar de endereço.

1. Entre no diário. Abra **Mais seções → Captura offline → Preparar neste aparelho**. A Clara confere a sessão, instala a [tela de captura](OFFLINE.md) e verifica seus quatro arquivos antes de anunciar disponibilidade. Crie uma senha exclusiva para o [cofre](COFRE_LOCAL.md).
2. Abra a [captura](BOLSO.md) e faça um teste desconectado. Mesmo com o PC desligado, o endereço inicial sem parâmetros pode abrir a captura quando a rede falhar. Em caso de erro HTTP do servidor, tente o caminho `/bolso.html`. O navegador pode remover o cache por falta de espaço. Não limpe os dados do site. Reconecte para reparar a instalação se necessário.
3. De volta à rede, entre no mesmo diário e abra novamente a seção. Escolha **Preparar neste aparelho**, informe a senha do cofre e toque em **Preparar lote do aparelho**. Os itens aparecem como texto no campo de CSV. Confira o que vai enviar. A prévia consulta o diário. Apenas confirmar a importação grava no servidor. Nenhum item sai do cofre nessa etapa.
4. Quando estiver tudo certo, use **Conferir e limpar já importados**. A Clara envia as anotações à prévia do diário e oferece remover do aparelho somente as cópias cujo identificador, data, descrição, valor e tipo ainda correspondem ao lançamento ativo. Conta e categoria ficam fora da comparação. Se você editar o valor no diário depois da importação, a cópia original permanece no cofre. Anotações novas, excluídas do diário ou em conflito também ficam no aparelho.
5. Remova o cofre somente quando estiver vazio. Desativar o acesso offline remove o registro e os arquivos da tela, preservando os rascunhos cifrados. Feche as abas para concluir a desativação.

Se o programa foi atualizado, recarregue as abas abertas antes de conferir o cofre. O servidor recusa consultas de anotações enviadas pela versão anterior do painel.

Depois que você confirma, a Clara aguarda o acesso exclusivo ao cofre, prepara a cópia cifrada e só então consulta o mesmo lote novamente. Essa última consulta tem prazo de 15 segundos. Se as cópias que podem ser removidas mudarem entre as consultas, a limpeza é cancelada. Cancelar a confirmação ou perder a conexão antes da segunda resposta também preserva o cofre.

Ao obter o acesso e logo antes de salvar, a Clara confere se a sessão continua ativa e se há alguma operação do diário pendente. Se a sessão tiver mudado, houver uma operação pendente ou outra aba tiver alterado o cofre, a limpeza é cancelada. Entre novamente e confira as pendências. A comparação com os lançamentos vale para o instante da última consulta. O diário pode mudar depois. Se editar o CSV, guarde o original até conferir manualmente as diferenças.

A recuperação depende da senha, do navegador e do endereço originais. Sem a senha não há redefinição. A cópia de segurança do PC contém somente dados que já chegaram ao diário. O servidor e a rede privada precisam estar disponíveis para login, consulta do histórico e confirmação.

O ensaio do painel usa um contexto separado do navegador com largura de 320 pixels, interrupção de rede, senha incorreta, captura, bloqueio, recarga, reconexão, importação e remoção. Os dados e as senhas são fictícios.
