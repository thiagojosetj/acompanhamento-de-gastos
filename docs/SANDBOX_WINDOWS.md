# Testar a consulta da Pluggy no Windows

A prévia comum (`Abrir-Clara.cmd`) usa um cenário local inventado. Funciona sem conta Pluggy e sem acesso ao provedor. **Consultar-Sandbox.cmd** é uma opção separada para quem já configurou uma aplicação de teste isolada na Pluggy com um único item fictício. O diário permanente e o acesso remoto continuam sem a consulta habilitada.

## Antes de abrir

- Use um computador confiável e um pacote cuja origem você verificou. Não compartilhe telas nem grave o terminal. Nunca envie chaves, extratos ou senhas ao suporte, ao chat ou ao GitHub.
- Verifique no painel do provedor que a aplicação contém **somente itens de sandbox**. As credenciais podem ter acesso a todos os itens dessa aplicação. Uma consulta ao item ocorre antes de ser possível confirmar pela API se ele é de sandbox. A Clara interrompe o fluxo quando a verificação falha.
- A aplicação já deve ter um item fictício atualizado. Consulte as orientações de [sandbox](https://docs.pluggy.ai/en/docs/guides/sandbox) e [credenciais](https://docs.pluggy.ai/en/docs/security/credentials) do provedor. A Clara não cadastra contas na Pluggy, cria itens ou solicita credenciais pessoais de banco.

## Sessão descartável

1. Abra `Consultar-Sandbox.cmd` localmente no computador e confirme com `TESTE`. O terminal precisa ser interativo. A opção não se combina com a prévia Android nem configura o compartilhamento da sessão.
2. Informe o UUID do item fictício, Client ID e Client Secret nos campos ocultos do terminal. A validação do atalho aceita os caracteres ASCII alfanuméricos e `._~+/=-`, com até 512 caracteres para cada credencial. Não adapte credenciais para contornar essa validação.
3. Entre no painel com o usuário e a senha descartáveis mostrados na janela. Em **Banco de teste**, verifique a disponibilidade e o modo **Sandbox Pluggy**. A verificação inicial consulta apenas o servidor local.
4. Autorize a leitura por cinco minutos e escolha **Consultar saldos e movimentos**. Somente então o servidor inicia as requisições ao provedor. O resultado não é gravado no diário. Confira o horário e a disponibilidade de cada valor antes de interpretar o retorno.
5. Selecione **Revogar e limpar**, saia e pressione Enter na janela para encerrar os processos. A revogação local não cancela uma requisição já enviada nem invalida chaves no provedor. Para invalidar uma chave, use o painel da Pluggy.

As credenciais de teste ficam na memória do iniciador e no ambiente do processo servidor. Não são argumentos de linha de comando nem são gravadas pela Clara em arquivos de configuração. Processos privilegiados ou com acesso à sessão do Windows podem inspecionar o ambiente e a memória. Feche a prévia ao terminar. A chave e os registros de uso do provedor têm ciclo de vida próprio.

Para conferir as regras locais sem chaves, execute `python -B scripts/preview/test-sandbox.py`. O teste usa valores inventados, sem rede. Veja [limites do adaptador](PLUGGY.md).
