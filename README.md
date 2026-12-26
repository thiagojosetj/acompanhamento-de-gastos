# Clara · Acompanhamento de Gastos

Diário financeiro local em português, com valores em reais. O painel mostra os lançamentos que formam cada total. Registre gastos no celular, importe extratos OFX e planilhas de conta ou cartão e confira o relatório por conta.

O aplicativo funciona no computador do operador com um usuário configurado por ambiente. Ele não inicia pagamentos nem se conecta a contas bancárias reais.

## No celular

Com o [diário persistente no Windows](docs/PACOTE_WINDOWS.md) aberto, conecte pelo [endereço HTTPS privado](docs/ACESSO_REMOTO.md) ou, no Android, use o assistente local por cabo. Abra **Usar no celular** na tela de entrada. A [instalação](docs/INSTALAR_CLARA.md) é opcional.

Para anotar sem o PC ligado, configure **Mais seções → Captura offline** no aparelho. O cofre tem uma senha própria e aceita até 100 pendências. [Guarde uma cópia delas](docs/COPIA_COFRE.md) antes de trocar de dispositivo. Acesse o mesmo diário quando a conexão voltar e [confira a prévia](docs/CAPTURA.md). O envio exige ação do usuário.

## Contas e cartões

- Comece pelos [arquivos fictícios de BTG, Rico e XP](docs/EXEMPLOS_BANCARIOS.md). Eles servem para ensaiar a conferência. Os formatos efetivamente exportados podem variar.
- Para CSV e TSV, abra **Extrato → Importar planilha CSV do banco**. Escolha a instituição, a origem, o sentido do valor das compras e as colunas. Veja [opções de leitura](docs/LEITURA_BANCARIA.md) e [limites de reconhecimento](docs/PLANILHAS.md).
- Para OFX, escolha um extrato em reais de uma conta corrente ou cartão por vez. Confira cada movimento. No cartão, deixe créditos e pagamentos fora das compras. Evite registrar o mesmo gasto em formatos diferentes.
- Em **Importação manual**, é possível [aplicar uma conta](docs/ESCOLHER_CONTA.md) aos movimentos novos do lote. Confira o nome, os avisos de duplicidade e a seleção antes de confirmar.
- A [consulta de teste da Pluggy](docs/SANDBOX_WINDOWS.md) é opcional e isolada. Nenhuma credencial bancária deve ser enviada ao projeto.

## Por onde começar

No Windows, o [guia do pacote](docs/PACOTE_WINDOWS.md) explica como montar o ZIP e experimentar o diário sem Docker. Para quem já tem o pacote, extraia a pasta inteira e abra **00-Comece-aqui.html**. Há modos separados para conservar os registros de teste e para começar do zero a cada sessão.

A versão integrada fica na branch [`main`](https://github.com/thiagojosetj/acompanhamento-de-gastos/tree/main). Para uma cópia nova com essa versão, use um diretório livre.

```powershell
git clone --branch main https://github.com/thiagojosetj/acompanhamento-de-gastos.git
Set-Location acompanhamento-de-gastos
```

| Para | Consulte |
| --- | --- |
| Conservar um diário de testes no Windows sem Docker | [Diário local com perfil privado](scripts/local/LEIA-ME.md) |
| Iniciar o diário com banco local persistente | [Instalação e execução](docs/HANDOVER.md#experimentar-no-próprio-computador) |
| Experimentar a revisão de capturas fictícias em ambiente descartável | [Ensaio de revisão](docs/REVISAO_SINTETICA.md) |
| Entender lançamentos, relatórios e limites | [Especificação funcional](docs/PRODUCT_SPEC.md) e [contratos de dados](docs/DATABASE.md) |
| Acompanhar o que foi entregue e o que está pendente | [Estado do projeto](docs/ESTADO.md) e [roteiro](docs/ROADMAP.md) |

## Exemplo de um mês

Em uma instância de testes vazia do diário, escolha junho de 2026. Em **Mais seções**, abra **Importação**, cole o exemplo abaixo e use **Conferir prévia**. Os cinco registros devem aparecer como novos. **Confirmar importação** grava o lote no banco dessa instância.

```csv
id,date,description,amount_minor,kind
ex-jun-01,2026-06-01,Receita de exemplo,20000,INCOME
ex-jun-02,2026-06-03,Feira,3500,EXPENSE
ex-jun-03,2026-06-05,Caderno,1250,CARD_PURCHASE
ex-jun-04,2026-06-08,Pagamento da fatura,1250,INVOICE_PAYMENT
ex-jun-05,2026-06-10,Entre contas,3000,OWN_TRANSFER
```

O CSV usa centavos inteiros. A feira de R$ 35,00 e a compra de R$ 12,50 formam **R$ 47,50 de gasto líquido**. O pagamento da fatura não entra de novo no gasto. A transferência entre contas próprias também fica fora do total. A receita de R$ 200,00 aparece separadamente.

- **Conferir cálculo** mostra as despesas, compras no cartão e estornos que compõem o valor.
- Em **Lançamentos**, os filtros mudam a lista e a contagem. O total no alto do painel continua considerando o mês inteiro.
- Uma nova prévia do mesmo lote deve reconhecer os cinco registros já importados. Mantenha o identificador de cada movimento ao reimportar. Veja o [formato CSV aceito](docs/DATABASE.md#importação-manual-em-formato-próprio-v23).

O gasto líquido considera os estornos ativos na data do estorno. Os saldos manuais mantêm a data informada em cada conta. Um saldo desconhecido fica sem valor. Parcelas previstas e recorrências permanecem separadas dos lançamentos confirmados.

## Instalar como aplicativo web

Com o diário em execução, abra `http://127.0.0.1:8080/` no computador. Procure a opção de instalar a Clara no menu de aplicativos do navegador (Chrome ou Edge, por exemplo). Se o navegador oferecer a instalação, o manifesto permite abrir o diário em uma janela própria com seu ícone.

No celular, a instalação depende primeiro da configuração e validação do [acesso privado por HTTPS](docs/ACESSO_REMOTO.md). A opção pode aparecer como **Adicionar à tela inicial** ou **Instalar aplicativo**, conforme a plataforma. A disponibilidade e o comportamento da instalação ainda precisam ser confirmados nos aparelhos do titular.

A Clara instalada precisa de conexão com o PC e login para consultar o diário ou confirmar uma importação. No endereço fixo do seu diário, abra **Mais seções → Captura offline → Preparar neste aparelho** e crie uma senha exclusiva. Depois de testar sem rede, você poderá guardar até 100 lançamentos no cofre local com o PC desligado. Reconecte o aparelho ao mesmo endereço para [revisar e importar os rascunhos](docs/CAPTURA.md). A cópia de segurança do diário não inclui esses rascunhos.

## Verificar uma alteração

Use JDK 21, Maven 3.9, Node.js, Python 3.11 ou mais recente, PowerShell 7 e Docker com contêineres Linux. Consulte a [conferência do Jira](docs/JIRA.md) antes de abrir ou integrar um PR. Na raiz da cópia de desenvolvimento, execute o mesmo portão dos PRs.

```powershell
pwsh -NoProfile -File scripts/verify.ps1
```

O [script](scripts/verify.ps1) cria um PostgreSQL 17 descartável, executa os testes, o PMD e o build, confere o JAR, verifica a prontidão do acesso remoto e testa o backup com dados fictícios. Os relatórios Java ficam em `backend/target/surefire-reports` e os de mutação em `backend/target/pit-reports`. A [CI](.github/workflows/ci.yml) verifica PRs destinados a `main` e `docs/fundacao`.

Para conferir a resolução de dependências, execute `python -B scripts/ci/test_maven.py -v`. Esse teste usa um projeto fictício e dois repositórios simulados em um servidor temporário em `127.0.0.1`. Simula a limitação de downloads (HTTP 429), a falta de um artefato e um checksum incorreto. Ele também verifica o reaproveitamento local do POM pai.

No GitHub, o `setup-java` guarda o repositório Maven com uma chave que considera `backend/pom.xml` e [a configuração da CI](.github/maven-settings.xml). O [cache criado em um PR](https://docs.github.com/en/actions/reference/workflows-and-actions/dependency-caching#restrictions-for-accessing-a-cache) pode atender novas execuções daquele PR. Cada PR novo precisa funcionar mesmo com cache vazio.

Só na etapa do portão hospedado, o Maven procura as versões publicadas de dependências e plugins primeiro na [cópia pública do Maven Central mantida pelo Google](https://docs.cloud.google.com/docs/buildpacks/java#hosted_maven_central_mirror). Se faltar um arquivo, o Maven também consulta o Central. A opção `-C` exige a verificação de checksums nos downloads. Falhas de resolução, testes ou relatórios continuam interrompendo a CI. O comando local acima mantém as fontes de dependências da máquina.

Antes de cada etapa, o [verificador de relatórios](scripts/quality/check_reports.py) remove em `backend/target` apenas os XMLs anteriores daquela etapa, `surefire-reports/TEST-*.xml` para o Java ou `pit-reports/mutations.xml` para o PIT. O verificador usa arquivos temporários em `backend` para medir o início e o fim pelo relógio do sistema de arquivos. Isso evita que diferenças entre esse relógio e o do Windows invalidem uma gravação rápida. A conferência final rejeita relatórios ausentes ou gravados fora do intervalo da própria etapa.

Cada suíte precisa ter pelo menos um teste Java, com os casos identificados e sem erros, falhas ou omissões. O verificador também recusa um contador de testes instáveis inválido ou maior que zero e resultados ocultos nos metadados ou na saída de texto. O PIT precisa registrar pelo menos uma mutação e produzir resultados coerentes com os testes executados. O resumo separa mutações detectadas, sobreviventes, sem cobertura e com tempo excedido. Se o comando for interrompido ou faltar o resumo, execute o portão novamente antes de publicar.

Depois do portão, o [ensaio opcional no navegador](docs/ENSAIO_PAINEL.md) executa o exemplo deste guia com o JAR de produção e uma base descartável. Também confere filtros, mudança de mês, composição dos gastos e saída da sessão.

## Limites de uso

O serviço escuta em `127.0.0.1` por padrão. A [restauração em destino novo](docs/BACKUP.md) e o [acesso HTTPS privado pelo celular](docs/ACESSO_REMOTO.md) ainda dependem de conferência pelo titular no ambiente dele. O ensaio de [integração sintética](docs/INTEGRACAO_SEGURA.md) usa dados fictícios.

Mantenha credenciais, arquivos de backup, extratos, notificações e demais informações pessoais fora do repositório e dos registros de teste.
