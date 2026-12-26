# Conferir as permissões antes de consultar o extrato

A verificação é opcional. Ela ajuda a separar um problema de conexão ou de consentimento de uma falha ao ler contas. Para experimentar a tela sem usar o Passport, abra o ensaio fictício `Testar-Bancos.html`.

## Verificação pessoal no PC

1. Autorize a instituição desejada no seu próprio Pluggy Passport. Identifique o item de cada conexão. BTG PF, Rico Investimentos e XP Banking são opções separadas. Escolha apenas as que você usa.
2. Em um terminal privado com JDK 21, na pasta da Clara que contém o arquivo `app.jar`, execute `java -jar app.jar --verificar-passport`. A aplicação não inicia o servidor, o banco de dados nem o acesso pelo celular.
3. Leia o aviso e confirme com `SIM` para permitir a consulta dos metadados no Pluggy. Pressione Enter sem digitar para cancelar. As respostas ficam ocultas.
4. Informe o `itemId` de cada instituição escolhida. Pule as demais com Enter. Ao final, informe o Client ID e o Client Secret do Passport. Nunca use a senha do banco ou do diário. Mantenha esses valores fora de arquivos, comandos, mensagens e capturas de tela.
5. Confira cada resultado. O programa termina após a verificação. Ele não grava a configuração nem libera o painel para leitura.

## Como interpretar

- **Conta, cartão ou ambos** indicam as permissões reconhecidas naquele momento. Ainda será preciso autorizar a leitura na Clara para descobrir quais produtos e lançamentos o provedor entrega.
- **Consentimento** pede que você confira validade e permissões no Passport antes de tentar novamente.
- **Conexão** pede que você confira a instituição e o item correspondente. Um item da XP não deve ser informado no campo da Rico.
- **Tente novamente** indica limite de consultas ou falha temporária do provedor. **Indisponível** pede que você confira a rede e as credenciais. Uma falha em uma instituição não impede a conferência das outras.

Cada instituição selecionada passa por autenticação no Pluggy e consulta de item e consentimento com os [limites do cliente](PASSPORT_CLIENT.md). Não há consulta de contas, saldos, transações ou investimentos. A verificação não solicita atualização do item e não grava configurações. A credencial é usada em memória durante a execução. Os buffers de entrada são limpos após a leitura, sem garantia de apagar imediatamente todas as cópias internas da JVM.

O código de saída é `0` quando há permissão compatível para todas as instituições escolhidas, `1` quando a verificação fica incompleta e `2` ao cancelar, usar entrada inválida, acrescentar argumentos ou executar sem console interativo. A verificação não aceita credenciais por argumentos, variáveis de ambiente ou redirecionamento.

Use uma instalação confiável do JDK 21, sem agentes de diagnóstico nem gravação do terminal. O modo interativo recusa opções de depuração HTTP e TLS e de desativação da verificação do nome do servidor antes de solicitar dados. Ele também desativa o log do cliente HTTP configurado pelo arquivo de rede do JDK nesse processo. A recusa encerra o programa com código `2`.

A validação automatizada usa chaves, itens e respostas fictícios. O resultado real depende da sua autorização e da cobertura do provedor.
