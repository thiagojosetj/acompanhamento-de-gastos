# Especificação funcional proposta

## Objetivo e usuários
Aplicação pessoal de finanças com foco em celular e uso também em computador, em português e BRL; preparar isolamento de usuários antes de abertura a terceiros. Priorizar clareza do gasto mensal, origem dos valores e mínima revisão diária. A primeira versão não inicia pagamentos ou movimenta dinheiro.

## Entidades e visões
- Contas e carteiras identificadas por instituição; cartões vinculados quando conhecido. Painel destaca saldo conhecido com data/fonte e fatura atual com período e vencimento; indicar parcial, desconhecido ou desatualizado. Total entre contas somente com cobertura e moeda explícitas; não somar posições de investimento ao saldo disponível silenciosamente.
- Lançamentos: despesa, receita, transferência própria, compra de cartão, pagamento de fatura, ajuste, estorno, saque e movimento de investimento. Rótulos e vínculo explícito quando identificados; transações incertas aguardam revisão. Saldo inicial informado ou obtido de fonte confiável, jamais presumido zero.
- Relatórios por mês da compra e por vencimento da fatura, categoria/subcategoria, meio, conta, estabelecimento e evolução temporal. Sem dupla contagem entre compra e pagamento da fatura ou entre lados da transferência. Compra parcelada: total e parcelas com número, meses, valor e status; parcelas futuras são projeções, não débitos já confirmados. Falta de dados fica explícita.
- Categorias editáveis, hierárquicas, com opção 'não categorizado'; sugestão com indicação de incerteza, confirmação e correção. Categorias iniciais amplas, expansíveis; nunca alegar certeza inexistente.
- Gastos recorrentes têm regra e previsão identificadas como tal; confirmar ocorrência por fonte ou usuário. Orçamentos por mês e categoria, metas e alertas configuráveis; projeções não se misturam com realizados. Notificações priorizam falhas, revisão, limites e vencimentos; consentimento, fuso e controle de frequência.
- Cancelamentos e estornos preservam rastreabilidade e vínculo ao original quando possível; ajustar saldo e relatórios conforme evidência e data, sem excluir histórico. Saques são saída da conta e entrada em dinheiro quando registrados, sem presumir consumo; transferências próprias são neutras para gasto consolidado. Não inferir correspondência incerta automaticamente.

## Captura e confiança
Prioridade de pesquisa: Open Finance para uso pessoal, importação de arquivo e lançamento manual; depois avaliar Android/notificações e email. Cada captura registra origem, instante, identificador externo e estado; conciliação deve evitar duplicidade entre fontes e permitir revisão e desfazer vínculo. Falha ou ausência de atualização gera aviso e ação, nunca um resultado completo falso. Nenhum método garante entrega de todas as movimentações.

## Experiência e limites
Layout responsivo, acessível, navegação simples, busca e filtros, revisão rápida. Offline parcial: consultar dados previamente disponibilizados e, se viável de forma segura, guardar alterações em fila com estados explícitos; nunca prometer sincronização ou privacidade offline antes de testes. Senha e opções de biometria onde suportadas; 2FA opcional, não obrigatório. Não armazenar credenciais bancárias no produto. Português e reais primeiro; acessibilidade, moedas e outras plataformas evoluem por fases.

### Rascunho de um lançamento novo

O link **Clara, início** leva à visão geral na mesma página, preservando os formulários em andamento. O atalho de lançamento indica se vai abrir um formulário vazio, continuar um rascunho ou retomar uma edição. A navegação pelo atalho mantém os campos intactos e não envia dados.

Ao escolher “Editar” em outra linha, o formulário preserva qualquer campo de criação já alterado, inclusive um valor incompleto, a data em branco ou apenas a escolha do tipo. “Descartar rascunho” volta ao formulário inicial sem gravar nada. Se uma criação ainda estiver pendente, atualize o mês ou use a opção de cancelar a operação antes de descartar os campos. O botão de descarte aguarda a conferência do recibo, mesmo quando outra aba encerra a criação. Se você digitar novamente depois do envio ou do aviso de outra aba, o recibo conserva o rascunho, mesmo quando os dados coincidem. Sair de um campo sem alterar nada permite limpar o formulário confirmado. Depois da confirmação ou do cancelamento, o painel atualiza os botões mesmo que não consiga consultar o mês. Ao sair, o rascunho é limpo.

### Legibilidade e teclado

O mês de referência conserva o contorno de foco ao navegar pelo teclado. Sobre o cartão escuro, o link “Conferir cálculo” usa contorno branco. Em telas estreitas, o campo reserva espaço para o ano e o calendário. Os textos auxiliares, as datas da lista e o rótulo do mês usam tons mais escuros sobre fundos claros. A conferência em navegador mede o contraste nas telas de teste e a largura do painel. Avaliações com leitores de tela e aparelhos reais continuam pendentes.

### Edição de metas manuais

Se a pessoa continuar digitando enquanto salva, a confirmação preserva o rascunho, inclusive campos incompletos. Isso inclui o prazo, a data do progresso, um espaço no fim do nome e os centavos enquanto ainda estão sendo preenchidos. A edição seguinte usa a revisão que acabou de ser confirmada. Se outra aba já mudou a mesma meta, a pessoa pode conferir a lista atual e o rascunho antes de decidir como prosseguir. Uma rejeição só é definitiva após a confirmação do cancelamento. Se houver dúvida, a pessoa pode atualizar o mês para consultar o recibo.

Uma criação já confirmada exige alterar os dados antes de registrar outra meta. Mudar só a apresentação dos centavos ou incluir espaços no fim do nome mantém a proteção contra duplicatas. Os dados novos digitados durante o envio já contam como alteração. Se outra aba concluir mais operações nesse intervalo, o painel também confere o recibo da tentativa local antes de liberar outro envio. O rascunho fica apenas na aba atual até limpar o formulário ou sair.

Ao abrir o histórico de uma meta, o foco vai ao título do histórico e retorna ao botão correspondente ao fechar. Caso a lista seja atualizada enquanto o foco está no histórico, o título de metas oferece um ponto de retorno. Se o botão de origem estiver focado durante a atualização, o foco acompanha sua nova versão ou retorna ao título de metas. Ao solicitar outra página, o foco vai ao título antes de os controles ficarem indisponíveis. As respostas da consulta preservam a posição escolhida durante a espera.

### Filtros mensais do diário

O resumo e os estornos registrados aparecem com o mês. O painel consulta os originais para estorno e os vínculos de transferências separadamente quando cada seção chega a 300 px da área visível ou recebe foco. Sem suporte à observação de visibilidade, a consulta é imediata. Os botões de paginação consultam a página solicitada diretamente.

Na lista de lançamentos, a busca por descrição ignora diferenças de maiúsculas e acentos. Ela pode ser combinada com tipo, conta ou carteira e categoria exata. Escolher a categoria principal não inclui subcategorias. Quando há barras ou aspas nos nomes, a tela distingue cada parte com aspas e indica a categoria principal após “em”. Durante a atualização do mês, cada seletor de vínculo aguarda o catálogo correspondente. “Sem conta informada” e “Não categorizado” selecionam apenas lançamentos sem aquela atribuição. Se a consulta de uma lista falhar, o filtro correspondente fica indisponível. O contador acompanha os resultados e os totais continuam considerando o mês inteiro. “Limpar filtros”, trocar o mês ou sair encerra a seleção. Os estornos continuam em uma seção separada.

Com filtros ativos e resultados, “Subtotais da seleção” soma separadamente as despesas e compras no cartão e as receitas visíveis. O traço indica que a seleção não tem registros daquele grupo. A soma de despesas e compras é bruta. Estornos ficam fora da lista, assim como ficam fora dos subtotais as transferências, os pagamentos de fatura e os movimentos de investimento. Nenhum desses filtros altera o gasto líquido do mês.

### Confirmação de cartões, faturas e planos parcelados

Enquanto a aba aguarda uma confirmação, o painel compara os campos com o formulário original. A confirmação direta ou pela lista só limpa o formulário da mesma tentativa quando os campos continuam iguais. A comparação preserva espaços, centavos ainda em edição, datas incompletas e a escolha do cartão. Se você digitar ou selecionar novamente o valor original, o painel também preserva o rascunho. Cada formulário acompanha suas próprias alterações. Os campos ficam na memória da aba até a confirmação, cancelamento ou saída. Se a página recarregar, confira o registro anterior na lista antes de enviar outro. O painel não envia o novo rascunho por conta própria.

Se outra aba usar a mesma chave para cadastrar um plano diferente, a atualização da lista mantém o rascunho e avisa sobre a divergência. A conferência compara o nome, o total em centavos, a quantidade de parcelas e a primeira data. Confira a compra registrada antes de enviar o rascunho como uma nova compra.

### Vínculo de compras parceladas

A lista de cada parcela mostra apenas compras de cartão do mês selecionado com o valor exato da parcela e ainda livres em todos os planos. Compras diferentes com o mesmo valor continuam elegíveis. Se a lista estiver vazia, o seletor explica o motivo e o botão de vínculo fica desabilitado. Uma desvinculação confirmada libera a compra na próxima leitura. Uma operação incerta mantém o aviso e as opções de recuperação. Vincular e desvincular não alteram o gasto realizado.

### Composição do gasto líquido

“Conferir cálculo” abre as parcelas do total mensal. O painel soma despesas e compras no cartão e desconta estornos ativos pela data do estorno, mesmo que o lançamento original pertença a outro mês. Receitas, transferências, investimentos e pagamentos de fatura ficam de fora. Os filtros do diário não alteram o cálculo.

Sem eventos aplicáveis, a tela indica que não há registros. Uma compensação exata mantém as parcelas visíveis e mostra o total zero. O cálculo usa centavos inteiros e só aparece quando os registros do período conferem com o total do mês. Se a composição não puder ser conferida, o painel informa a indisponibilidade.

### Movimentos por categoria

Em **Gastos por categoria**, cada grupo com valor líquido diferente de zero abre a lista dos movimentos que formam o total. As despesas e compras entram pela data do lançamento e os estornos ativos pela própria data, inclusive quando a compra ocorreu em outro mês. A categoria principal e suas subcategorias ficam separadas. Registros sem categoria formam outro grupo.

O painel confere os centavos de cada grupo e o total do mês antes de exibir os detalhes. Se faltar a identificação de categoria ou houver divergência, exibe o aviso de indisponibilidade e preserva o resumo válido. A abertura é local e independe dos filtros do diário.

### Gasto líquido por conta

O painel mostra quanto cada conta ou carteira contribui para o gasto líquido mensal. Despesas e compras sem conta aparecem em um grupo próprio. Estornos ativos reduzem o grupo do lançamento original no mês do estorno. Um total de zero indica compensação entre registros, enquanto uma lista vazia indica ausência de gastos e estornos ativos. A [regra de cálculo](DATABASE.md#gastos-líquidos-por-conta-e-carteira) é independente dos filtros e dos saldos informados.

### Criação de categorias

A confirmação direta ou pelo recibo preserva o que foi digitado na mesma aba depois do envio, inclusive espaços. Para enviar outro rascunho, altere o nome ou a categoria principal e escolha “Adicionar categoria”. O formulário confere o nome sem espaços nas pontas e a categoria principal na lista atual. Se a combinação já existir, não há novo envio. O servidor também exige nomes únicos entre categorias principais diferentes. Se recusar um nome, os campos ficam disponíveis para correção após atualizar o mês. Sem confirmação da operação anterior, confira a situação antes de prosseguir.

### Situação dos orçamentos

Definir um limite mensal ou renomear uma conta, carteira ou categoria abre uma caixa de edição com o valor atual e o contexto do item. O campo apresenta erros antes do envio, aceita Enter para confirmar e Escape ou Cancelar para fechar. O foco retorna ao botão correspondente, ou ao título da seção se a lista estiver indisponível. A troca de sessão descarta a edição. Um mês ou uma revisão desatualizados exigem conferir os dados antes de confirmar. Uma operação não confirmada continua sujeita ao mecanismo de recibos.

Se o envio for rejeitado ou ficar sem confirmação, a mesma aba conserva o texto digitado e o contexto em “Rascunho de edição”. Esse texto permanece disponível para conferência e pode ser descartado antes de abrir outra edição. Confirmar o recibo ou cancelar a operação pendente encerra a tentativa. Descartar apenas o rascunho não cancela a operação financeira; use os controles de recuperação existentes. O texto fica apenas na memória da aba e é removido ao sair ou trocar de sessão.

Em “Orçamento do mês”, os filtros mostram quantas categorias estão acima, no limite, abaixo ou sem limite. “Todas” volta à lista completa. As contagens sempre consideram o mês inteiro e cada categoria aparece uma vez. Filtrar só muda as linhas visíveis. Os botões de definir e remover continuam associados à categoria e ao mês da linha.

Cada limite vale para os gastos diretos da categoria. Subcategorias são comparadas separadamente. Um limite de zero é atingido quando o gasto líquido é zero. Se os estornos superarem os gastos, a categoria fica abaixo de qualquer limite definido. A diferença é matemática e não representa saldo disponível. Um limite removido deixa a categoria sem limite.

Na visão geral, o aviso de orçamento aparece quando há categorias acima do limite ou exatamente no limite. Ele informa as duas contagens e a soma dos excessos das categorias acima do limite, calculada em centavos inteiros. As sobras de outras categorias e os gastos negativos não reduzem esse excesso. Os atalhos aplicam o filtro correspondente no orçamento do mês e levam o foco ao botão daquele filtro. O aviso desaparece sem situações a sinalizar ou quando os dados ficam indisponíveis, inclusive ao mudar o mês, sair ou aguardar uma operação. A indicação não altera o orçamento, nem entrega notificações externas.

Quando nenhuma categoria corresponde ao filtro, a tela oferece a volta à lista completa. Se não houver categorias cadastradas, a tela orienta a criar uma. Mudar o mês, sair, iniciar uma operação de orçamento ou receber dados incompatíveis retira as comparações e ações anteriores. Uma inconsistência restrita ao orçamento preserva o diário e os outros resumos válidos.

Se o servidor rejeitar uma alteração de limite e confirmar o cancelamento, a tela consulta de novo o mês selecionado. Quando a resposta continua incerta, o painel mantém os valores ocultos e indica como recuperar a operação.

### Rascunho de recorrência

Ao preencher qualquer campo de uma nova recorrência, inclusive apenas o tipo, a pessoa pode concluir o cadastro ou escolher “Descartar rascunho”. Tentar editar outra regra mantém os campos e mostra essa orientação. Ativar ou desativar uma regra salva somente a mudança daquela regra. O rascunho permanece no formulário da sessão atual.

Durante uma criação sem confirmação, o painel bloqueia o descarte até que o resultado seja esclarecido. Se a lista confirmar a criação anterior, o formulário só é limpo quando ainda corresponde ao que foi enviado. O painel leva em conta o texto digitado. Mesmo um espaço ao fim do nome, a edição dos centavos ou um último mês incompleto preservam o rascunho. Uma criação ou edição confirmada limpa o próprio formulário. Sair encerra a sessão e limpa os campos.

### Navegação e saldos

O menu do painel leva diretamente aos lançamentos, à evolução, ao orçamento e às faturas. As demais seções ficam em “Mais seções”. Escape fecha essa lista e devolve o foco ao controle. O rodapé permite voltar aos atalhos.

Ao editar o mês de referência, o painel retira imediatamente os totais, lançamentos, relatórios, previsões e ações do mês anterior. Respostas atrasadas não podem repor esses dados. A consulta começa ao confirmar um mês válido entre janeiro de 0001 e dezembro de 9998. “Atualizar mês” repete a consulta sem trocar a referência nem reenviar alterações. “Mês atual” volta ao mês do calendário local, inclusive se o campo estiver incompleto. Se uma gravação terminar durante a navegação, o painel respeita a última escolha explícita, mesmo que a pessoa tenha voltado ao mês inicial. Uma rejeição confirmada mantém o rascunho e consulta o período novamente. Se faltar o mês, houver falha ou uma operação ainda não estiver confirmada, o painel explica como continuar e encerra os indicadores de carregamento.

Os rascunhos e as opções de recuperação são preservados. Ao confirmar um lançamento, o painel acompanha o mês do registro, exceto quando a pessoa já escolheu outro mês durante o envio. A recuperação de um orçamento pendente continua vinculada ao mês original.

“Saldos informados” conta as contas e carteiras com um valor manual, inclusive zero, entre os cadastros consultados. Cada valor se refere à sua própria data. Ao consultar as contas, o painel distingue lista vazia, saldo desconhecido, operação em aberto e falha de leitura.

“Informar saldo” abre um formulário com a conta identificada, teclado decimal, controle para inverter o sinal e seletor de data. É possível corrigir a data sem perder o valor. Abrir outra conta preserva o rascunho atual até concluir ou descartá-lo. O envio é explícito e usa a revisão do saldo consultado ao abrir o formulário. Se essa revisão mudar, o rascunho permanece disponível para conferir antes de iniciar uma nova edição. Uma tentativa pendente mantém os campos bloqueados e permite repetir o envio original ou consultar o recibo ou cancelá-la. Sair limpa os dados do formulário.

Se a troca de mês interromper uma consulta de saldos, permanece a última contagem confirmada. Sem leitura anterior, a contagem fica indisponível. Uma operação pendente mantém os saldos a confirmar.

### Repetir uma criação iniciada em outra aba

Se uma tentativa de adicionar um lançamento não chegou ao servidor, a outra aba mostra um aviso. Atualize o mês para consultar o recibo da operação. Se a consulta confirmar que ainda não existe recibo, você pode repetir os mesmos dados da criação ou cancelar a tentativa. O painel reutiliza a chave original só após um envio explícito. Se a chave mudar, a sessão terminar ou a consulta falhar, confira a situação novamente antes de prosseguir.

Na aba de origem, atualizar ou trocar o mês durante a preparação do primeiro envio pode mostrar uma tentativa ainda sem recibo. Se a consulta confirmar essa ausência e a mesma tentativa continuar pendente, o envio já solicitado prossegue uma única vez. O painel respeita o mês escolhido durante a espera.

O botão “Cancelar operação não confirmada” vale apenas para a tentativa exibida naquela sessão. Se outra aba substituir ou remover a tentativa, o painel interrompe o cancelamento e pede uma atualização do mês. Essa proteção também vale para importações e outras operações do diário. Depois de atualizar, confira qual tentativa continua pendente antes de cancelar. Se o cancelamento já tiver sido enviado, atualizar o mês durante a espera permite receber o resultado da mesma tentativa. Se o lançamento já tiver sido aplicado, o painel consulta o recibo.

### Recuperação de uma edição do diário

Se a confirmação da edição chegar ao atualizar o mês, um formulário inalterado volta ao modo de criação. Os dados digitados após a perda da resposta permanecem na edição, inclusive um espaço ao final da descrição, a edição dos centavos ou um campo de valor ou data ainda em branco. O próximo envio explícito usa a revisão que corresponde à alteração confirmada, sem assumir a versão mais recente de outra aba. Abrir uma linha durante a edição mantém o rascunho até a pessoa salvar ou cancelar. A confirmação de um lançamento novo em outra aba não limpa uma edição em andamento, mesmo se os campos coincidirem.

### Faturas do mês

O cartão da visão geral resume as faturas manuais com vencimento no mês escolhido. Informa a quantidade, o primeiro vencimento no mês e quantas estão sem valor informado. A seção Faturas por vencimento soma em centavos inteiros os valores conhecidos das faturas registradas, informa quantas têm valor e identifica a soma parcial quando há valores desconhecidos. Zero é um valor conhecido. Sem faturas ou sem nenhum valor conhecido, não há soma monetária. A resposta indisponível, inválida ou pendente, a troca de mês e a saída da sessão retiram os dados anteriores. A lista detalhada distingue o período da fatura e a data de vencimento. A soma não compõe o gasto do mês; os valores informados não demonstram dívida, atraso ou pagamento, e podem existir faturas ainda não registradas.

### Conferência da importação manual

A importação usa o [formato CSV próprio](DATABASE.md#importação-manual-em-formato-próprio-v23). O limite é de 200 registros além do cabeçalho e 65.536 bytes no total. A prévia precisa corresponder a todas as linhas enviadas, na mesma ordem, com o estado de cada uma. Um conflito permite conferir os registros e impede a confirmação. Uma resposta incompleta ou divergente invalida a prévia inteira.

A pessoa pode colar o conteúdo ou escolher um arquivo local. O arquivo é lido em UTF-8 estrito (BOM inicial removido e quebras CRLF convertidas para LF) e não é enviado até a solicitação explícita de prévia. Se houver texto, a substituição exige confirmação. Erro de leitura mantém o texto anterior. A escolha do arquivo invalida a prévia anterior, e digitar, escolher outro arquivo ou sair da sessão descarta leituras atrasadas. Tanto a prévia quanto a confirmação continuam explícitas, inclusive quando existe uma operação pendente.

Ao confirmar, a pessoa ainda pode editar o texto. A tela identifica o resultado do lote anterior e exige nova prévia para o texto editado. Uma rejeição com cancelamento confirmado é definitiva. Se a resposta se perder, a pessoa pode atualizar o mês para consultar o recibo, reapresentar o conteúdo original ou cancelar a tentativa pendente. A nova prévia sozinha não envia outra gravação.

A prévia vale apenas para a tentativa consultada. Uma repetição explícita usa a mesma chave e o mesmo conteúdo. Se a tentativa for confirmada, cancelada ou substituída, inclusive em outra aba, a tela descarta a prévia e orienta a próxima conferência sem apagar o texto. Antes de gravar, o aplicativo verifica novamente se a tentativa continua a mesma.

### Transferências em páginas diferentes

Ao consultar a página seguinte, as duas escolhas ficam bloqueadas até a resposta. Um lançamento selecionado em outra página continua disponível. Se reaparecer com revisão, identificação da conta, data, valor ou descrição diferentes, ou se constar em um vínculo da página, a seleção afetada é desfeita e o painel pede nova conferência. Uma resposta incompleta não habilita ações. A gravação revalida os dados e os vínculos no servidor.

### Conferência do estorno manual

Antes de informar data e valor, a pessoa escolhe uma despesa ou compra no cartão. O resumo exibe tipo, data, descrição completa, referência, valor original, valor já estornado e saldo disponível para estorno. Um texto longo deve quebrar linha em telas pequenas. A seleção pelo teclado atualiza a área de estado. Enquanto a página de originais estiver incompleta ou indisponível, a interface bloqueia o envio com uma referência incerta. O servidor volta a calcular o limite ao gravar.

### Revisão de capturas fictícias

O [ensaio local](REVISAO_SINTETICA.md) permite comparar capturas e lançamentos, escolher um vínculo, desfazê-lo, rejeitar ou reabrir uma captura. O painel em uso permanece separado. Nenhum par é escolhido automaticamente. Uma transferência própria, uma compra no cartão e um pagamento de fatura mantêm suas classificações e os totais originais.

A revisão mostra valores e datas desconhecidos, divergências e limitações da origem. A tela distingue a confirmação histórica da tentativa e a situação atual da captura. Uma recusa é definitiva para aquela chave. Uma resposta perdida permite consulta do recibo, sem repetir a gravação ao recarregar.

## Aceite inicial
Com dados sintéticos, registrar/editar movimentações e categorias, exibir totais consistentes e transparência de fonte e data, distinguir transferências e cartão, e informar indisponibilidade. Integração real e recursos avançados só são declarados entregues após teste real documentado. Nenhum histórico prévio é necessário.

### Filtros durante indisponibilidade dos catálogos

Ao atualizar o mesmo mês, uma seleção de conta ou categoria fica suspensa enquanto seu catálogo estiver indisponível. Os subtotais usam somente os filtros disponíveis e avisam sobre os filtros suspensos. Sem filtros ativos, os subtotais ficam ocultos. Quando o catálogo voltar, a seleção é restaurada se ainda existir. Limpar filtros, mudar de mês ou sair da sessão remove a seleção suspensa.

A busca reaproveita as linhas da mesma lista e dos mesmos catálogos confirmados. Mudanças de sessão, catálogo, vínculos incertos ou operações invalidam essas linhas.
