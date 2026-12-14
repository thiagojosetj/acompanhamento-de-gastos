# Ensaio local de revisão de capturas

A [GAST-20](https://tjprojects.atlassian.net/browse/GAST-20) usa um servidor de teste e um banco descartável para praticar decisões com dados fictícios. O ensaio roda separado do painel de uso. Não conecte uma conta, não use credenciais reais e não publique a porta. A fila e a agenda permanecem desligadas.

## Preparar e encerrar

Use PowerShell 7.2 ou posterior, JDK 21, Maven e o Docker local com contêineres Linux. Use um terminal sem configurações da aplicação, de banco, de Docker ou de opções da JVM e do Maven herdadas. O lançador só aceita o socket local do Linux ou o pipe do Docker Desktop Linux no Windows. Ele não troca o contexto do Docker.

Prepare a imagem e o cache local das dependências na raiz da cópia de desenvolvimento. Esta preparação pode baixar pacotes. O lançador usa o Maven em modo offline e só usa a imagem já presente.

```powershell
docker pull postgres:17-alpine
mvn -B -f backend/pom.xml test-compile org.apache.maven.plugins:maven-dependency-plugin:3.10.0:build-classpath '-Dmdep.outputFile=target/review-classpath.txt' '-DincludeScope=runtime'
```

Para conferir a inicialização, a autenticação e o descarte sem digitar uma senha, execute o ensaio curto.

```powershell
pwsh -NoProfile -File scripts/review/Start-SyntheticReview.ps1 -SmokeTest
```

Para abrir um ensaio interativo, use o mesmo comando sem `-SmokeTest`.

```powershell
pwsh -NoProfile -File scripts/review/Start-SyntheticReview.ps1
```

O lançador recompila o código atual em uma pasta exclusiva `backend/.review-build-<id>` ignorada pelo Git. Assim, uma compilação anterior, mesmo com arquivos mais recentes, não substitui a tela atual. O perfil Maven `synthetic-review-build` só é ativado quando o lançador fornece o identificador. O JAR e os relatórios de `backend/target` ficam separados. A pasta `backend` precisa ser um diretório local, sem link ou junção.

1. Crie no terminal uma senha fictícia de pelo menos 12 caracteres e no máximo 72 bytes UTF-8. Use o usuário `demo`. Não copie a senha para arquivos, URLs ou histórico de comandos.
2. Use o endereço completo que o processo imprime, inclusive o caminho aleatório e a barra final. Cada início escolhe portas e caminho novos. Abra esse endereço no navegador da mesma máquina. Entre com a senha fictícia.
3. Ao terminar, pressione **Enter** no terminal original. Isso encerra o servidor e remove o contêiner e a pasta de compilação dessa execução. Sair da sessão HTTP mantém o ensaio em execução. Uma nova execução começa com dados fictícios novos.
4. Se o terminal ou o Docker cair antes da limpeza, a remoção não é garantida. Confira os contêineres locais. Se o lançador informar falha de limpeza, use o identificador informado para conferir somente o contêiner desse ensaio. Não faça limpeza global.

## Praticar uma revisão

A [GAST-23](https://tjprojects.atlassian.net/browse/GAST-23) oferece a tela em português somente no endereço do ensaio. Em tela estreita, escolha uma captura para ver os detalhes e use **Capturas** para voltar à lista. Em tela larga, os dois painéis ficam lado a lado.

1. Confira a origem, o estado e a revisão. Use **Referências locais** para diferenciar capturas que parecem iguais. Uma captura antiga pode ter histórico desconhecido ou pertencer a outra geração.
2. Em **Vincular lançamento**, escolha manualmente uma opção. Use **Próxima** para ver as demais. A tela não seleciona um lançamento de antemão. Confira o valor, o tipo, a data e as duas referências em **Revisar vínculo**. Só **Confirmar vínculo** grava a decisão.
3. Use **Desfazer vínculo** para separar os registros. **Rejeitar** marca a captura e **Reabrir** desfaz a rejeição. Cada ação pede confirmação. Uma divergência aberta impede um vínculo novo. Origem desconhecida ou de teste pode permitir apenas consulta.
4. Se outra aba decidir antes, confira a lista atualizada após a recusa. Se o login mudar, use **Recarregar sessão** ou entre de novo. Os campos e os dados anteriores são retirados da tela.

### Quando a resposta não chega

Use **Consultar recibo**. Se a ausência persistir e o pedido exato ainda estiver nessa página, **Repetir a mesma operação** usa a mesma chave e o mesmo comando. Recarregar a aba consulta o recibo e, quando possível, volta à captura correspondente, inclusive em outra página. Nenhuma gravação é reenviada só por recarregar ou entrar de novo.

A memória da aba guarda o comando e o contexto enquanto a página está aberta. O `sessionStorage` guarda somente o UUID da operação pendente em um espaço aleatório separado por usuário e execução. Nenhum desses valores autoriza uma consulta. A senha, o contexto, o CSRF e o corpo do pedido ficam fora desse armazenamento. A recuperação depois de nova entrada depende de manter a mesma aba, o mesmo ensaio e o mesmo usuário. Fechar a aba, apagar os dados do navegador ou escolher **Esquecer referência e voltar** pode remover a única referência local. Isso não cancela uma operação já recebida. Encerre o processo no terminal para descartar todo o ensaio.

## Limites do ambiente

O [lançador](../scripts/review/Start-SyntheticReview.ps1) recusa opções herdadas de aplicação e conexão antes de compilar. Ele cria um PostgreSQL 17 novo com diretório de dados em `tmpfs`, porta publicada em `127.0.0.1` e senha aleatória entregue pela entrada padrão. A JVM do ensaio recebe um conjunto fechado de variáveis. A aplicação não lê o destino de uma instalação nem aceita uma URL ou perfil como argumento.

Antes de criar o esquema, [ReviewDatabase](../backend/src/test/java/br/com/gastosdemo/ReviewDatabase.java) verifica o banco, o usuário, o esquema corrente e a presença de um esquema de controle aleatório pertencente ao usuário de teste. A verificação se repete em cada nova conexão, inclusive nas migrações. O Flyway usa um esquema isolado por execução.

[ReviewWeb](../backend/src/test/java/br/com/gastosdemo/ReviewWeb.java) exige os perfis `synthetic-review` e `synthetic-integration` sem `remote`. O servidor local usa HTTP em IPv4, sem proxy e sem acesso pelo celular. Exige endereço e origem locais, respostas sem armazenamento em cache, sessão própria e CSRF nas alterações. A sessão expira após 15 minutos de inatividade. O portão confere a ausência de `br/com/gastosdemo` e `review-demo` no JAR comum.

Este ensaio pressupõe computador, ferramentas, imagem e cache locais confiáveis. Não atesta consentimento bancário, suporte ao acesso remoto ou recuperação de uma instalação real.

## Consultar dados fictícios

A [GAST-21](https://tjprojects.atlassian.net/browse/GAST-21) prepara oito capturas e cinco lançamentos. Há valores e datas desconhecidos, divergência aberta, uma geração anterior e uma origem sem histórico comprovado. O diário inclui compra no cartão, pagamento de fatura e transferência própria. A lista não soma capturas nem sugere pares.

Todas as rotas abaixo são relativas ao endereço do ensaio. Use um cliente local que mantenha os cookies da sessão em memória. O contexto identifica a sessão observada. Não é uma autorização nem substitui o CSRF.

| Requisição | Resultado ou condição |
| --- | --- |
| `GET api/csrf` | Devolve o nome do cabeçalho e o valor a enviar nas alterações. Consulte de novo após entrar. |
| `POST login` | Formulário com `username` e `password` e cabeçalho de CSRF. Sucesso em 204. |
| `GET api/revisao/status` | Confirma o ambiente fictício da sessão autenticada. |
| `GET api/revisao/contexto` | Fornece `context` para o cabeçalho `X-Review-Context` das consultas e decisões. O campo `receiptScope` separa pendências do navegador por dono nesta execução. |
| `GET api/revisao/capturas` | Página de capturas e possibilidades de decisão naquele instante. |
| `GET api/revisao/manuais` | Página de lançamentos ativos do dono com a revisão de cada escolha. |
| `POST logout` | Com CSRF, encerra a sessão e retorna 204. |

As duas listas aceitam só `size` de 1 a 50, com padrão 5, e `after` com UUID canônico minúsculo. Use o campo `next` para a próxima página. O valor nulo indica fim. A API recusa parâmetros repetidos ou inesperados. Valores em centavos, revisões e gerações chegam como texto decimal ou nulo para preservar os inteiros de 64 bits. Datas e valores ausentes continuam desconhecidos. A resposta omite texto livre dos lançamentos, item e chaves externas. Consulte o [contrato das consultas](INTEGRACAO_SEGURA.md#consultas-para-revisão).

## Aplicar e recuperar uma decisão

A [GAST-22](https://tjprojects.atlassian.net/browse/GAST-22) usa `PUT api/revisao/decisoes/{operation}` e `GET` no mesmo endereço. Gere um UUID canônico minúsculo por intenção. Envie o contexto atual em ambos e o CSRF no PUT. Nenhuma das rotas aceita parâmetros na URL.

O PUT recebe um objeto JSON em UTF-8 de até 1.024 bytes, com `Content-Type: application/json`. Envie apenas os campos abaixo, todos como texto, uma única vez.

| Campo | Origem |
| --- | --- |
| `action` | `LINK`, `UNLINK`, `REJECT` ou `REOPEN` entre as ações disponíveis. |
| `source`, `generation` | UUID da fonte e geração **atual** indicados em `origin`. |
| `capture`, `revision` | UUID da captura e revisão da decisão observada. |
| `manual`, `manualRevision` | Obrigatórios só em `LINK`. Use o UUID e a revisão do lançamento escolhido. |

Com 200, confira a chave do recibo. `APPLIED` descreve a decisão histórica com ação, captura e revisão resultante. `DECLINED` é uma recusa definitiva sem essas referências. Uma nova decisão requer leitura atualizada. Um pedido inválido pode retornar 400 e o reuso conflitante de chave aplicada retorna 409. A falta de autenticação ou de CSRF válido impede a alteração.

**Resposta perdida ou contexto alterado.** A conferência local da sessão pode interromper uma decisão que esperava pelo banco. Uma troca após a última verificação ainda pode coincidir com o commit. Portanto, 412 ou falha de entrega não comprovam cancelamento. Com a sessão do dono, consulte o GET pela chave original. Um 404 é inconclusivo, inclusive durante outra transação. Se precisar repetir, preserve chave e comando integral. Nunca conclua o resultado pela situação corrente da captura. Veja os [recibos internos](INTEGRACAO_SEGURA.md#recibos-de-decisão).
