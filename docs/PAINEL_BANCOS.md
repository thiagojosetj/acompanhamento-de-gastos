# Bancos conectados

O painel aparece somente quando o servidor local informa uma autorização ativa. Abra o diário pelo iniciador Abrir-Bancos.cmd para o período de autorização indicado. A leitura inicial ocorre após o login e pode ser atualizada manualmente. Enquanto o painel estiver visível, a interface tenta uma nova leitura a cada 60 minutos. Respostas temporariamente ocupadas pedem uma nova tentativa após um minuto.

Escolha Revisar movimentos na conta desejada. Confira o tipo de cada linha e prepare o CSV. A prévia e a confirmação existentes continuam necessárias. Preparar pode substituir o CSV somente após confirmação. Compras de cartão, créditos e pagamentos seguem as regras da revisão OFX. Linhas sem dados representáveis exigem conferência na origem. A leitura não comprova cobertura completa.

Encerrar conexão local limpa a leitura na interface após confirmação do servidor. A autorização externa deve ser revogada no provedor ou banco quando necessário. Ao sair ou expirar, a interface descarta a leitura e a revisão associada. O CSV já preparado continua sujeito ao fluxo manual. Nenhum dado da conexão é salvo no armazenamento do navegador pelo painel.

Se a rede falhar ao encerrar, a aba suspende as leituras imediatamente. Tente encerrar outra vez ou feche o iniciador para interromper o serviço. Até a confirmação, outras abas ou uma página recarregada ainda podem acessar a conexão local.

Os testes de interface usam dados fictícios e podem ser executados com `node --test backend/src/test/js/passport-ui.test.cjs`. O exercício do navegador em `scripts/panel/panel.cjs` simula três fontes, verifica a prévia e confirma a identificação de uma segunda importação.
