# Reparar a captura offline

Entre no diário no mesmo navegador e endereço usados para criar o cofre. Abra **Mais seções → Captura offline → Preparar neste aparelho**. A preparação verifica a sessão antes de solicitar reparo dos arquivos públicos da tela.

O reparo recupera apenas os quatro recursos fixos da captura. O worker valida a origem, a janela solicitante e o formato da mensagem. Ele baixa os recursos ausentes sem credenciais ou redirecionamentos, confere URL, tipo e conteúdo e preserva os arquivos válidos em caso de falha. O painel verifica o cache novamente antes de anunciar sucesso.

O cofre permanece no armazenamento local, separado do cache. Não limpe os dados do site para tentar reparar. Se o worker estiver desatualizado e não responder, feche as abas da Clara, reabra após a atualização do navegador e tente preparar novamente. Uma falha de conexão ou falta de espaço pode exigir nova tentativa.

Os testes sintéticos do worker usam apenas respostas e caches fictícios. A validação em navegador com um cofre real continua sendo feita pelo titular.

## Coordenação das abas

A preparação e a desativação usam a mesma trava exclusiva do navegador. O reparo mantém a referência original ao cache enquanto aguarda a rede. Se ele for removido nesse intervalo, uma resposta atrasada não cria outro cache.
