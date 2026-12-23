# Consulta pessoal no diário da Clara

A habilitação é exclusiva de **Abrir-Bancos.cmd**, com confirmação local e credenciais temporárias no ambiente do processo. Use somente as conexões autorizadas pelo próprio titular. A permissão de leitura da Clara dura no máximo duas horas a partir da inicialização do serviço, mesmo se o titular entrar de novo. O login expira após 30 minutos de inatividade. Para continuar depois disso, entre novamente.

O painel solicita uma leitura ao entrar e tenta atualizá-la a cada hora enquanto visível, com sessão e permissão válidas. O horário mostrado é o da consulta. A instituição e o provedor definem a atualização dos dados. Não há atualização forçada do banco, escrita no provedor ou tarefa em segundo plano com o diário fechado.

- O servidor exige autenticação, contexto do dono, acesso pela interface local e proteção CSRF nas ações. As conexões são fixadas na abertura e não podem ser escolhidas por uma requisição do navegador.
- Há uma leitura por vez e um intervalo mínimo de 60 segundos entre inícios. Uma falha é indicada separadamente por instituição e não significa saldo ou movimentação zero. Não há cópia de leituras anteriores no servidor.
- Revogar no painel interrompe as próximas consultas em todas as abas desta execução. Requisições já enviadas não podem ser recolhidas. Ao encerrar a sessão de login, sair do prazo ou revogar a permissão durante uma leitura, o servidor descarta o resultado em andamento. Feche também as outras abas para remover informações já exibidas.
- Uma revisão convertida em CSV ou já lançada é independente da leitura. Confira eventuais duplicidades com importações anteriores de arquivos e entre conexões distintas. A permissão não inclui gravar no diário sem confirmação.
- Feche o processo da Clara após o uso. As credenciais permanecem no ambiente do processo até a saída, mesmo após a revogação local. Para cancelar a autorização externa, encerre também o compartilhamento no [Pluggy Passport](https://meu.pluggy.ai/) ou na instituição. Não compartilhe chaves, identificadores, logs ou extratos.

Os testes de `PassportControllerTest` exercitam a cadeia de autenticação, o limite de tempo, falhas parciais, a exclusão de leituras simultâneas, o encerramento da sessão e a revogação durante uma consulta. São usados relógio controlado, sessão de teste e leitor sintético. O banco real depende da confirmação do titular no provedor.
