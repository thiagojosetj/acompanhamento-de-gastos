# Pesquisa de integração bancária

Pesquisa de documentação pública oficial em 2026-12-01; condições e cobertura podem mudar. Nenhuma conta foi criada, nenhum consentimento concedido e nenhum dado financeiro real foi consultado. Esta pesquisa não comprova que o usuário conseguirá conectar suas contas nem que seus produtos serão retornados.

## Alternativa pessoal prioritária: Meu Pluggy

O [guia oficial de uso pessoal](https://docs.pluggy.ai/pt/docs/guides/meu-pluggy-personal-use) descreve acesso gratuito aos próprios dados com Meu Pluggy mais o conector MeuPluggy, até cinco conexões e sem uso comercial. O titular autoriza cada instituição no Meu Pluggy; depois autoriza sua própria aplicação por meio do conector no Dashboard. O guia informa atualização a cada 24 horas, sem atualização manual, e webhooks. O plano não assegura SLA; os detalhes e o limite devem ser reconfirmados antes da adoção. Um app oferecido para outras pessoas exige reavaliar licença e custo, mesmo que comece pessoal.

A autorização entre Meu Pluggy e a aplicação dura um ano, separada dos consentimentos bancários. Segundo o guia consultado em 2026-12-07, após expirar as listas podem retornar vazias e o item informa imediatamente `LOGIN_ERROR` e `USER_AUTHORIZATION_EXPIRED`; o webhook pode chegar apenas na próxima atualização; não interpretar lista vazia como conta sem movimentações. O guia identifica `consentExpiresAt` no item como a data dessa autorização. Guardar e acompanhar a data de validade, informar problemas e exigir renovação pelo titular; data ausente ou ilegível não comprova autorização vigente. A documentação diz que a listagem de todos os itens `GET /v2/items` não está disponível em contas pessoais; o fluxo deve armazenar os identificadores necessários com segurança. Mudanças no identificador de item após renovação exigem reconciliação; não presumir continuidade. Não gravar identificadores reais ou segredos em código, fixtures, logs ou repositório.

O guia distingue os dados reais do Meu Pluggy do [ambiente Sandbox](https://docs.pluggy.ai/pt/docs/sandbox), que deve ser usado inicialmente com dados fictícios. Credenciais do agregador pertencem ao backend e a um armazenamento seguro; credenciais bancárias são inseridas somente no fluxo autorizado pelo banco/provedor, nunca no nosso aplicativo. A integração prevista aqui é somente leitura; não iniciar pagamentos.

## Instituições mencionadas pelo usuário

A tabela oficial [Cobertura de Instituições Open Finance da Pluggy](https://docs.pluggy.ai/en/docs/open-finance/institutions-coverage) indica produtos na **união dos contextos** de cada linha: um produto marcado como disponível pode existir apenas em um dos contextos. Isso **não prova** disponibilidade de cada produto no contexto pessoal, no Meu Pluggy, na conta específica ou em determinado momento. O consentimento e a disponibilidade reais continuam a verificar.

| Instituição | Evidência pública encontrada | Conclusão para este projeto |
| --- | --- | --- |
| Nubank | Na tabela da Pluggy, contextos pessoal e empresarial; contas, transações, cartões, investimentos e transações de investimento marcados como disponíveis na união dos contextos. | Candidato para prova real somente após confirmar contexto pessoal e conector MeuPluggy; não há conexão validada. |
| BTG Banking | Linha BTGPactual com contextos pessoal e empresarial e as cinco categorias marcadas na união. | Candidato; verificar produtos da conta e cartão específicos no contexto pessoal. |
| BTG investimentos | Linha BTGPactual Investimentos com contextos empresarial e investimentos e as cinco categorias marcadas na união. | Candidato separado; verificar se e como aparece no Meu Pluggy e se consome conexão própria. |
| Rico (XP) | Linha Rico Investimentos com contexto de investimentos e as cinco categorias marcadas. | Candidato; confirmar produtos e permissões reais. |
| XP | Linha XP Banking com contextos pessoal e empresarial e as cinco categorias marcadas na união; [lista de conectores diretos](https://docs.pluggy.ai/pt/docs/connections/connectors-coverage) também menciona XP Investimentos sob condições próprias. | Não assumir que XP Banking equivale à conta Rico ou que conector direto esteja disponível no plano pessoal. Verificar qual produto o usuário realmente utiliza e qual via é permitida. |
| 99Pay | Linha pessoal com contas e transações disponíveis; cartões, investimentos e transações de investimento indisponíveis naquela tabela. | Candidato para conta/transações, sujeito à confirmação no Meu Pluggy. Não prometer dados de cartão ou investimentos por esse conector. |
| Samsung Wallet | A [Samsung explica](https://www.samsung.com/br/apps/samsung-wallet/) que a carteira é interface de pagamento e não acessa saldos ou extratos de conta; o [FAQ](https://www.samsung.com/br/apps/samsung-wallet/faq/) descreve cartões tokenizados. | Não foi comprovada API de extrato da Wallet para este projeto. Investigar registros na instituição/cartão subjacente; reconciliar antes de combinar com notificações e não contar uma compra duas vezes. |

O [diretório oficial do Open Finance Brasil](https://openfinancebrasil.org.br/quem-participa/) lista marcas como Nubank, BTG Banking, BTG Investimentos, Banco XP (Rico) e 99Pay; participação no ecossistema não prova que todos os produtos estejam disponíveis para a conexão deste usuário. O próprio catálogo da Pluggy recomenda consultar o endpoint de conectores e o campo `products` para dados atuais por contexto.

## Custos e transição

Na consulta, a [página de preços da Pluggy](https://www.pluggy.ai/precos) apresenta plano comercial de Dados a partir de R$ 2.500/mês e informa que o conector pessoal não tem SLA. A mesma página afirma que, na migração ao plano comercial, conexões, transações e configurações do período gratuito não são portáveis: avaliar exportação e preservação permitidas, novo consentimento e reconciliação, sem prometer migração. [Belvo](https://belvo.com/pt-br/planos-precos/) anuncia Launch a partir de R$ 1.500/mês; seu [sandbox usa dados fictícios](https://developers.belvo.com/pt-br/developer_resources/resources-sandbox). Confirmar preços, impostos, limites e contrato diretamente antes de qualquer gasto.

## Validações necessárias antes de afirmar integração real

1. Verificar termos atuais de uso pessoal, eventual hospedagem e uso futuro por terceiros; confirmar que o caso concreto é elegível sem contratação.
2. Sem usar credenciais bancárias no app, validar sandbox com fixtures sintéticas, paginação, repetição idempotente, datas, centavos, cartão, consentimento, erros, expiração e revogação. Não registrar respostas financeiras em logs.
3. Para cada instituição e tipo de produto do usuário, somente após configuração segura e consentimento explícito do titular no fluxo oficial: verificar se aparece, quais dados e histórico chegam, horários de atualização, categorias ausentes e procedimento de recuperação. Verificar o limite de cinco conexões para os contextos distintos.
4. Comparar dados reais privadamente com a fonte, sem salvar extratos no Git nem enviar detalhes ao chat; testar reconciliação com fatura, Pix, notificações e lançamentos manuais. Valores não recebidos ou desatualizados devem permanecer explicitamente desconhecidos/incompletos.
5. Testar revogação/renovação, falhas, mudança de item e restauração segura antes de considerar o conector apto. Integração para terceiros depende de outra avaliação de segurança, termos e custos.

Em 2026-12-02, o guia oficial de uso pessoal foi novamente consultado: a autorização da aplicação é separada dos consentimentos bancários, e renovação pode mudar o identificador do item. Essa consulta não valida nenhuma conexão real.
