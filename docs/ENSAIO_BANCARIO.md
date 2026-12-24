# Ensaio da consulta bancária pelo celular

O teste `PassportMobileFlowTest` executa dois cenários com dados inventados, **BTG e Rico** e **BTG e XP**. Cada cenário usa dois itens distintos. A Rico e a XP são configurações separadas, com conectores diferentes. As respostas exercitam o contrato esperado pela Clara para conta digital e cartão. A disponibilidade de cada produto depende da autorização do titular e do que cada instituição oferece.

O navegador é simulado com Spring MockMvc. O teste entra pelo formulário de login, reutiliza a sessão, obtém o CSRF pelo endpoint da Clara e envia o contexto do diário, os cabeçalhos encaminhados pelo proxy privado e a origem HTTPS. O controlador e as verificações de autenticação e contexto são os da aplicação. A consulta JDBC do contexto e a comparação com o histórico de importações são simuladas.

O cliente Passport da Clara faz requisições HTTP reais a um servidor de teste em `127.0.0.1`, numa porta temporária. O servidor confere método, caminho e autenticação de cada requisição. Ele fornece respostas inventadas para autenticação, item, consentimento, contas e movimentos. O ensaio verifica que o cliente confere novamente o item e o consentimento após ler os movimentos.

## O que conferir no resultado

- Sem login, sem CSRF, com contexto inválido ou com origem diferente, a API recusa o pedido antes de consultar o provedor. A verificação de status também não inicia leitura bancária.
- O BTG entrega conta digital e cartão. Na conta, uma saída de R$ 42,75 retorna `-4275` e uma entrada de R$ 123,40 retorna `12340`. No cartão, uma compra de R$ 55,55 retorna `-5555` e um estorno de R$ 3,25 retorna `325`. O movimento pendente aparece apenas na contagem de pendências. No cartão fictício da Rico ou da XP, uma compra de R$ 26,90 retorna `-2690`.
- O intervalo é de 30 dias civis inclusivos no fuso de São Paulo. A primeira leitura cobre 23/11 a 22/12/2026. A segunda atravessa a meia-noite em São Paulo e cobre 24/11 a 23/12/2026. O horário de atualização do provedor e o da consulta da Clara são conferidos separadamente.
- Com 59 segundos decorridos, a API retorna conflito (409) sem novo tráfego ao provedor. Aos 60 segundos, uma nova leitura chega ao provedor. O consentimento da Rico ou da XP expira nesse instante. A fonte afetada retorna `UNAVAILABLE` com orientação `CONSENT`, sem contas, período ou última atualização. O BTG continua disponível.
- As respostas de status e leitura usam `Cache-Control: no-store`. Os resultados expõem apenas os identificadores de conta e movimento derivados pela Clara. O teste verifica que as credenciais, os identificadores brutos de itens, consentimentos, contas e movimentos, o contexto do diário e o domínio privado ficam fora dessas respostas.
- Depois da revogação local, o status fica inativo e a API retorna 410 a uma tentativa feita depois do intervalo mínimo e antes do fim da autorização original. O servidor de teste confirma que o tráfego ao provedor parou.

## Executar

Execute na raiz do repositório com Java 21 e Maven.

```powershell
mvn -B -C --settings .github/maven-settings.xml -f backend/pom.xml verify '-Dtest=PassportMobileFlowTest'
```

O comando executa os dois cenários, empacota o backend e roda PMD. A preparação do Maven pode baixar dependências. A simulação bancária fica inteiramente na interface local e dispensa PostgreSQL, credenciais, conta real, Tailscale e aparelho físico.

O ensaio cobre a API e a leitura local em HTTP. A rotina de atualização do painel, a conferência visual e o descarte da revisão nas abas são exercitados separadamente com respostas simuladas. [Bancos conectados](PAINEL_BANCOS.md)

A validação pelo titular em dispositivo real ainda precisa confirmar o acesso HTTPS privado no telefone e quais contas, cartões e movimentos são disponibilizados pelo Passport. Essas verificações exigem autorização específica e devem ser registradas sem credenciais, identificadores ou dados do extrato. [Consulta pessoal no diário](SERVICO_PASSPORT.md)
