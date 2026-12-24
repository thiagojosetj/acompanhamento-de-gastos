# Consulta pessoal no diário da Clara

A habilitação é exclusiva de **Abrir-Bancos.cmd** ou **Abrir-Bancos-Celular.cmd**, com confirmação local e credenciais temporárias no ambiente do processo. Use somente as conexões autorizadas pelo próprio titular. A permissão de leitura da Clara dura no máximo duas horas a partir da inicialização do serviço, mesmo se o titular entrar de novo. O login expira após 30 minutos de inatividade. Para continuar depois disso, entre novamente.

O painel solicita uma leitura ao entrar e tenta atualizá-la a cada hora enquanto visível, com sessão e permissão válidas. O horário da consulta indica quando a Clara terminou a leitura. Para cada instituição disponível, a resposta também informa a última atualização registrada pelo provedor e o intervalo consultado de 30 dias civis inclusivos. Essas informações não garantem que todos os movimentos tenham chegado ao provedor. Para uma instituição indisponível, a última atualização e o intervalo são nulos. A instituição e o provedor definem a atualização dos dados. Não há atualização forçada do banco, escrita no provedor ou tarefa em segundo plano com o diário fechado.

- O servidor exige autenticação, contexto do dono, acesso pela interface local e proteção CSRF nas ações. As conexões são fixadas na abertura e não podem ser escolhidas por uma requisição do navegador. O modo bancário no computador recusa cabeçalhos de proxy e origem externa.
- Há uma leitura por vez e um intervalo mínimo de 60 segundos entre inícios. Uma falha é indicada separadamente por instituição e não significa saldo ou movimentação zero. Não há cópia de leituras anteriores no servidor.
- A fonte indisponível pode incluir uma orientação `nextStep` quando a resposta permite identificá-la com segurança. `CONSENT` indica conferir as autorizações e permissões no Passport ou no banco. `CONNECTION` indica conferir a conexão da instituição no Passport. `TRY_LATER` indica tentar novamente mais tarde, por exemplo após uma resposta de limite de requisições ou de falha temporária do provedor. Nas fontes disponíveis, nos erros sem uma classificação segura e nos dados inválidos, o campo é nulo. A resposta mantém o estado `UNAVAILABLE` e os dados vazios para a instituição que falhou, sem incluir mensagens ou informações de erro do provedor. As demais instituições podem continuar disponíveis.
- Revogar no painel interrompe as próximas consultas em todas as abas desta execução. Requisições já enviadas não podem ser recolhidas. Ao encerrar a sessão de login, sair do prazo ou revogar a permissão durante uma leitura, o servidor descarta o resultado em andamento. Feche também as outras abas para remover informações já exibidas.
- Uma revisão convertida em CSV ou já lançada é independente da leitura. Confira eventuais duplicidades com importações anteriores de arquivos e entre conexões distintas. A permissão não inclui gravar no diário sem confirmação.
- Feche o processo da Clara após o uso. As credenciais permanecem no ambiente do processo até a saída, mesmo após a revogação local. Para cancelar a autorização externa, encerre também o compartilhamento no [Pluggy Passport](https://meu.pluggy.ai/) ou na instituição. Não compartilhe chaves, identificadores, logs ou extratos.

Os testes de `PassportControllerTest` exercitam a cadeia de autenticação, o limite de tempo, falhas parciais, a exclusão de leituras simultâneas, o encerramento da sessão e a revogação durante uma consulta. São usados relógio controlado, sessão de teste e leitor sintético. O banco real depende da confirmação do titular no provedor.

## Consulta pelo celular

O iniciador combinado **Abrir-Bancos-Celular.cmd** exige aprovação local específica para consultar dados financeiros reais no diário por HTTPS privado. Leia [as condições do acesso remoto](ACESSO_REMOTO.md). Restrinja a política de acesso da tailnet ao celular autorizado e ao computador que hospeda a Clara. A verificação do Serve pelo iniciador não comprova a política de acesso dos demais aparelhos. O endereço usa o certificado da tailnet e a senha aleatória desta abertura do diário continua obrigatória.

O serviço combinado exige a configuração exata com os perfis `remote` e `passport-mobile`, a opção bancária e a opção móvel habilitadas, o usuário `clara-local`, o endereço local `127.0.0.1`, o cookie de sessão seguro e o tratamento automático de cabeçalhos encaminhados desabilitado. O iniciador informa o domínio aprovado. Uma configuração incompleta interrompe a inicialização quando o modo combinado é solicitado.

Os endpoints de consulta verificam a conexão local do proxy, o protocolo HTTPS e o domínio encaminhados pelo Serve, e a origem HTTPS exata nas ações POST. Esses cabeçalhos complementam a verificação do transporte. A autenticação da Clara, o contexto do proprietário e a proteção CSRF continuam obrigatórios. O proprietário pode encerrar a autorização da Clara pela interface ou fechando o iniciador. Na perda do acesso privado ou da configuração válida do Serve, o iniciador encerra a sessão.

O estado da autorização indica quando o modo móvel está ativo, sem retornar o domínio da tailnet nem informações do provedor. O teste de integração HTTP usa uma sessão, cabeçalhos e respostas sintéticos. A política da tailnet, o HTTPS no telefone e as conexões financeiras reais exigem validação pelo titular.

## Lembrar as conexões no Windows

A opção começa desativada. Ao abrir o diário pelo iniciador de bancos, uma segunda confirmação permite guardar apenas os nomes das instituições e os identificadores dos itens escolhidos. O Client ID e o Client Secret continuam sendo solicitados com entrada oculta em cada execução.

- Use **USAR** para reutilizar a seleção exibida.
- Use **EDITAR** para indicar os itens manualmente e confirme se quiser substituir a seleção salva.
- Use **ESQUECER** para remover o arquivo local. Para revogar o compartilhamento externo, acesse também o Passport ou o banco.

O Windows cifra a seleção com DPAPI no escopo do usuário atual. O arquivo `passport-selection.dpapi` fica na pasta privada do diário, fora do PostgreSQL e das cópias de segurança. Os iniciadores bancários o consultam após obter a trava e verificar as permissões da pasta. Se o arquivo estiver inválido ou se o perfil do Windows tiver mudado, informe os itens manualmente. Programas executados com acesso ao seu perfil também podem usar DPAPI. Lembrar uma seleção mantém a exigência de autorização a cada sessão.
