# Banco de teste

Abra a prévia descartável com `Abrir-Clara.cmd` e entre com o usuário temporário. Em **Banco de teste**, verifique a disponibilidade e confirme que a tela indica **Demonstração local**. Clique em **Autorizar leitura por 5 minutos** e depois em **Consultar saldos e movimentos**.

A prévia usa somente um cenário fictício no próprio computador. Uma conta tem saldo de R$ 0,00, débito efetivado de R$ 47,50 e um movimento pendente. A outra tem dados ausentes. Nenhuma conta do diário é alterada. **Revogar e limpar** cancela a autorização da sessão. Sair ou deixar o prazo terminar também encerra o acesso. O navegador não grava a resposta em armazenamento persistente.

Os cartões separam os movimentos por conta e mostram o prazo da autorização na mensagem de consulta. Se a consulta falhar, verifique a situação atual ou revogue a leitura. Se o servidor negar o acesso, o painel limpa a consulta e pede uma nova verificação.

Os iniciadores do diário persistente e do acesso remoto não habilitam a demonstração. A consulta opcional ao sandbox do provedor exige configuração separada no servidor, descrita em [PLUGGY.md](PLUGGY.md). Nunca informe chaves, senhas ou dados bancários no chat ou no repositório.
