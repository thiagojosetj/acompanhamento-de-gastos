# Agenda de leitura bancária

Em **Bancos conectados**, os horários usam a data e a hora local do aparelho. Uma autorização local ativa é necessária para ver a agenda.

| Campo | O que conferir |
| --- | --- |
| Última tentativa de leitura | Quando a Clara começou a tentar consultar as fontes. A tentativa pode terminar antes de consultar as instituições, por exemplo, se a verificação da conexão falhar. |
| Última consulta concluída | Horário da resposta do serviço da Clara, inclusive quando alguma instituição está indisponível. Veja a atualização e o período do Passport separadamente no cartão de cada instituição. |
| Próxima tentativa | Previsão para esta aba. Uma consulta ocupada pode gerar uma repetição após um minuto. Após essa repetição, vale o intervalo de uma hora. Se não foi possível verificar o acesso, a agenda identifica a próxima tentativa de acesso. |
| Limite da autorização local | Prazo informado pelo diário no computador. Uma previsão no horário do limite ou depois dele aparece como **Sem tentativa prevista antes do fim da autorização**. O prazo local é independente do consentimento no banco. |

Antes de iniciar uma leitura, a Clara confirma a seleção de uma a três instituições distintas entre BTG Pactual, Rico e XP Banking. Cada instituição selecionada precisa aparecer uma vez na resposta, mesmo que esteja indisponível. A ordem pode variar. Se a seleção mudar na mesma sessão ou a lista vier incompleta, repetida ou diferente, a aba suspende as leituras e limpa o resultado e a revisão bancária vinculada. Use **Encerrar conexão local** e confira a seleção no computador antes de iniciar outra sessão.

O horário previsto depende de a aba estar visível e de o login e a autorização ainda estarem válidos. A sessão pode expirar após 30 minutos de inatividade. Uma leitura vencida enquanto a aba estava oculta é retomada quando ela volta a ficar visível, se houver acesso. A Clara não mantém o login ativo com requisições adicionais.

No celular, voltar à aba primeiro verifica a autorização com o servidor do computador. Se a tentativa ainda não estiver vencida, a verificação mantém os horários e o resumo da última leitura, inclusive quando ela foi parcial ou todas as instituições estavam indisponíveis. **Verificar conexão** também só verifica a autorização. **Atualizar leitura** inicia uma tentativa e, se ela terminar com um relatório, programa o próximo intervalo a partir dessa conclusão. Ao ocultar a página ou se a verificação falhar no celular, os resultados, o resumo e os horários anteriores ficam protegidos até a confirmação do acesso. Essas informações ficam apenas na memória da aba e são descartadas ao sair, encerrar a conexão ou atingir o limite local.

## Conferência com BTG, Rico e XP Banking

1. Com o diário aberto pelo iniciador de bancos e uma sessão válida, confira **Última tentativa de leitura** e **Última consulta concluída**. Em cada instituição autorizada, compare o período e o horário de atualização do Passport com o extrato. Uma resposta parcial pode incluir uma consulta concluída mesmo quando uma instituição estiver indisponível.
2. Confira **Próxima tentativa** e **Limite da autorização local**. Se o prazo comportar uma nova consulta, deixe a página visível com sessão válida e compare o horário de consulta após a tentativa. O resultado por instituição depende da conexão compartilhada e dos dados disponibilizados.
3. No celular com o modo combinado, saia da aba e volte antes do horário. A verificação de acesso deve conservar o resumo, o horário da última consulta e o da próxima tentativa. Após o limite local ou o encerramento no computador, voltar à aba deve remover a agenda e a leitura.

Os testes de `backend/src/test/js/passport-ui.test.cjs` usam relógio falso e respostas sintéticas. Exercitam a retomada antes e depois do horário, a tentativa com consulta ocupada, a falha de status, a troca de sessão e a limpeza ao encerrar, expirar ou sair.

O ensaio `checkPassportClock` em `scripts/panel/panel.cjs` usa o login do diário descartável e avança somente o relógio do navegador. Com respostas fictícias do Passport para BTG, Rico e XP, confere a leitura inicial, a volta à aba antes do horário sem nova leitura e uma única segunda leitura ao completar uma hora. O ensaio confere se a retomada preserva o resumo parcial e o aviso de consentimento no cartão da Rico sem nova leitura. Na segunda hora, a autorização encerra e a interface limpa a agenda sem nova requisição bancária. Em outra sessão, uma resposta `401` na verificação de retorno pede novo login e cancela a leitura atrasada. O ensaio confere a ausência de gravações no diário.

O relógio do servidor continua real. O cenário de relógio acelerado exercita o agendamento da interface com sessão válida, e a resposta `401` simulada testa a reação à perda de acesso. A disponibilidade das contas do titular e o acesso por um celular físico exigem conferência no ambiente dele.

```powershell
pwsh -NoProfile -File scripts/quality/check-web.ps1
```
