# Acesso remoto privado: preparação

Na tela de entrada, abra **Primeiro acesso aos bancos no celular** para localizar a prévia e o roteiro do pacote. Após entrar, **Como consultar bancos no celular?** fica abaixo da navegação e explica a escolha do iniciador. As duas ajudas são estáticas e ficam recolhidas por padrão.

## O que foi preparado

A alternativa proposta é usar **Tailscale Serve** para encaminhar HTTPS somente dentro de uma rede privada Tailscale até o aplicativo que continua em `127.0.0.1:8080`. O telefone e o computador precisam estar ligados e conectados à mesma rede Tailscale autorizada. O computador permanece responsável por executar o aplicativo e o banco; isso não é hospedagem em nuvem nem disponibiliza o app quando ele está desligado.

O [plano pessoal da Tailscale](https://tailscale.com/docs/account/manage-plans/free-plans-discounts) é anunciado como gratuito, sujeito às condições vigentes. O [Serve](https://tailscale.com/docs/features/tailscale-serve) cria um endereço HTTPS acessível dentro da tailnet; **não use Funnel**, que publica o serviço na internet. O HTTPS termina no cliente Tailscale do computador e o trecho de proxy até o aplicativo usa a interface local; o banco continua sem porta pública. Os dispositivos autorizados pela política de acesso da tailnet podem alcançar o serviço, portanto revise as permissões em vez de presumir que a rede contém apenas seus dois aparelhos. O login do aplicativo continua obrigatório; ele é uma camada adicional, não substitui a política de rede.

O recurso de [certificados HTTPS da Tailscale](https://tailscale.com/docs/how-to/set-up-https-certificates) exige MagicDNS e HTTPS habilitados; os nomes da máquina e da tailnet são publicados em registros públicos de transparência de certificados. Dados financeiros não precisam fazer parte desses nomes. Não avance se não concordar com essa publicação.

## Antes de testar

### Diário persistente do pacote Windows

No pacote extraído, abra **Configurar-Celular.html** pelo guia **00-Comece-aqui.html**. O roteiro começa com **Testar-Bancos.html**, uma prévia fictícia isolada do diário, e **Verificar-Celular.cmd**. Depois acompanha a rede privada, o teste de HTTPS pelo telefone e a conferência dos bancos que você escolher entre BTG, Rico e XP Banking. A seleção ajusta somente o roteiro. As marcações manuais e a seleção se perdem ao recarregar ou fechar. A página funciona offline e não solicita credenciais.

Abra **Verificar-Celular.cmd** com dois cliques no Windows para conferir as pré-condições sem abrir o diário. O diagnóstico procura o JDK 21 nos locais aceitos pelos iniciadores, confere a presença da pasta e dos marcadores do diário e valida a assinatura do Tailscale no local esperado. Se o cliente estiver conectado, consulta apenas o estado local do Tailscale e a configuração de Serve, Funnel e Services. A janela mostra orientações sem exibir nomes de máquina, domínios, endereços ou dados bancários.

Siga as orientações caso apareça uma pendência. Preserve o diário se a pasta dele já existir. Um resultado positivo vale para as checagens locais naquele momento. A integridade do diário, as permissões da rede privada, o certificado HTTPS, o login, o telefone e o consentimento e acesso bancário ficam para as verificações da sessão e do titular. O diagnóstico não escuta portas, não inicia Serve nem altera a configuração de rede. Não exige elevação. Usa o PowerShell 7 com assinatura da Microsoft quando disponível e, nos demais casos, o Windows PowerShell. A política de execução do PowerShell selecionado pode bloquear scripts de um ZIP baixado ou exigir assinatura. Para uso em terminal, `0` indica checagens locais concluídas com êxito, `1` indica pendência e `2` indica verificação inconclusiva ou falha na execução.

Os iniciadores `Abrir-Celular.cmd` e `Abrir-Bancos-Celular.cmd` usam o diário já criado em `%LOCALAPPDATA%\ClaraDiario-v1`, inclusive os registros pessoais já importados. Encerre a sessão do computador antes de começar. Instale e conecte previamente o Tailscale oficial no Windows e no Android, revise as permissões da tailnet e habilite MagicDNS e HTTPS pessoalmente. Os nomes certificados podem aparecer em registros públicos de transparência. Conforme a [documentação oficial do Serve](https://tailscale.com/docs/features/tailscale-serve), no Windows pode ser necessário iniciar por um terminal elevado. O iniciador não instala programas, não solicita elevação automática e exige sua confirmação explícita na janela.

Para ensaiar o acesso privado com **Abrir-Celular.cmd**, use somente um diário que contenha exclusivamente dados fictícios. Se houver registros pessoais ou dúvida, pare e use um perfil separado de testes no Windows. Preserve o diário pessoal sem apagar, mover, sobrescrever ou expor seus dados.

1. Abra **Abrir-Celular.cmd** e aceite a informação de privacidade digitando `SIM` somente se deseja iniciar a sessão. O iniciador exige o cliente oficial com assinatura válida, estado conectado, certificado disponível e configurações Serve, Funnel e Services vazias. Estados incompatíveis interrompem a operação.
2. O diário continua em `127.0.0.1:18181`, com perfil `remote`. O iniciador exige o listener próprio, cookie de sessão `Secure`, `HttpOnly` e `SameSite=Strict` e resposta 401 a consultas anônimas. Ele inicia somente o Serve temporário em primeiro plano, confere a rota HTTPS privada e testa as mesmas respostas através dela. A URL e a senha da sessão são exibidas apenas depois dessas verificações. Não abra o diário pelo endereço HTTP nessa modalidade.
3. No celular conectado à tailnet, abra a URL HTTPS apresentada e confira o certificado desse endereço **antes** de entrar. Pare se houver alerta. Faça login na Clara com as credenciais de teste da janela. Em **Lançamentos**, localize o mês do exemplo fictício e confira a data e o valor que viu no PC.
4. Toque em **Sair** e confirme, após recarregar, que a tela de login apareceu sem o diário. Pressione Enter na janela do Windows para parar o Serve próprio e encerrar o diário. Feche as janelas privadas anteriores e confirme numa nova janela privada que a URL ficou indisponível. A captura offline de uma janela usada anteriormente pode continuar disponível após o encerramento. A sessão do PC continua disponível pelo comando habitual **Abrir-Diario.cmd**, separadamente. Uma falha do modo celular termina a sessão em vez de iniciar outra modalidade.

Não altere outras configurações Serve/Funnel enquanto o diário estiver aberto. O iniciador consulta periodicamente o estado e encerra a sessão quando detecta uma alteração incompatível ou quando o Serve termina. Há um intervalo entre essas consultas. Ele não redefine serviços e não prova a política de rede dos demais aparelhos. As verificações sintéticas não ativam a tailnet. A instalação e o uso pelo celular continuam dependentes do titular.

### Consulta pessoal aos bancos pelo celular

O iniciador **Abrir-Bancos-Celular.cmd** habilita separadamente a consulta ao Pluggy Passport pelo acesso HTTPS privado. Use os passos de preparação acima e teste o acesso privado e a recuperação com dados fictícios antes de ativar o modo pessoal.

Volte ao perfil pessoal no Windows e confira a [recuperação](BACKUP.md) nesse ambiente antes de qualquer consulta pessoal. Preserve o diário em uso. Só faça o ensaio guiado com dados fictícios. Restaure em destino novo, compare a quantidade, as datas e os centavos e confira o original intacto. As marcações do roteiro não passam de um perfil para o outro.

O diagnóstico **Verificar-Bancos.cmd** é opcional. Use-o no PC após autorizar as conexões no Passport. A confirmação `SIM` autoriza a consulta de metadados, sem saldos ou extratos. O atalho não habilita o celular. Confira a leitura real pelo iniciador de bancos antes de continuar.

1. Abra o iniciador no PC. Digite `SIM` no aviso de acesso privado ao diário persistente e, separadamente, no aviso da consulta bancária pessoal. O iniciador exige ambas as confirmações antes da pré-verificação do Tailscale.
2. Após a pré-verificação, informe as conexões selecionadas e as credenciais Passport no console do PC, usando a entrada oculta. O aplicativo recebe as credenciais apenas nesta execução. Confira o funcionamento do Passport e esteja atento à validade do consentimento das instituições.
3. Após o início verificado do Serve privado, entre no diário pela URL HTTPS apresentada, com a senha gerada nesta sessão. Consulte o painel Bancos conectados e revise os movimentos antes de confirmar qualquer importação.
4. A autorização para consultar dura até duas horas. O login exige renovação após 30 minutos de inatividade. A expiração das consultas mantém o diário aberto. Pressione Enter no PC para encerrar o acesso privado e o diário. Revogue o consentimento externo pelo Passport quando quiser.

O iniciador combinado verifica periodicamente a rota, o nome autorizado e os processos do aplicativo e do banco. Uma falha detectada encerra a sessão. **Abrir-Celular.cmd** mantém o acesso remoto comum sem consultas ao Passport. **Abrir-Bancos.cmd** mantém as consultas no PC. A prévia descartável tem seu próprio diário de testes. A política de acesso da tailnet permanece sob responsabilidade do titular.

1. Preserve seus dados com backup e restauração previamente testados, proteja o computador e o celular com bloqueio, mantenha o sistema atualizado e use senhas fortes diferentes das senhas bancárias. A aplicação ainda não tem autenticação em dois fatores nem proteção de senha contra todas as formas de ataque.
2. Instale Tailscale pelos canais oficiais no Windows e no Android, faça login nos dois dispositivos e confirme que ambos estão autorizados na mesma tailnet. Não envie credenciais Tailscale, da aplicação ou do banco para o chat. Revisar política de acesso, remover dispositivos que não devem acessar o serviço e habilitar MagicDNS/HTTPS no painel Tailscale são ações do titular da conta; este projeto não as realiza.
3. Mantenha o servidor Spring e o PostgreSQL ligados apenas ao endereço local; não altere o endereço para `0.0.0.0`, não redirecione portas no roteador e não exponha o banco. Ative o perfil `remote` antes de iniciá-la: ele deve emitir cookie `Secure`, `HttpOnly` e `SameSite=Strict`; a pré-verificação rejeita a configuração sem esses atributos. Nesse modo a sessão exige HTTPS: acesso pelo HTTP local pode não funcionar no navegador.
4. Configure o banco e as variáveis de ambiente conforme [HANDOVER.md](HANDOVER.md). Em vez do comando normal de execução mostrado lá, inicie o pacote **pelo caminho absoluto** com o perfil `remote`; não inicie duas instâncias na porta 8080. No PowerShell aberto na raiz do projeto, o caminho do pacote é `(Resolve-Path 'backend/target/gastos-0.2.0-SNAPSHOT.jar').Path`; use esse valor após `java -jar` e passe `--spring.profiles.active=remote`, conforme abaixo. Inicie em uma janela própria e mantenha-a aberta.

   ```powershell
   $jarPath = (Resolve-Path "backend/target/gastos-0.2.0-SNAPSHOT.jar").Path
   java -jar $jarPath --spring.profiles.active=remote
   ```

## Iniciar e encerrar o acesso

Em outra janela PowerShell, na raiz do projeto, execute:

```powershell
pwsh -NoProfile -File scripts/remote/start-private.ps1
```

O script verifica o estado conectado do Tailscale, recusa configuração Serve ou Funnel já existente ou não reconhecida, exige um único listener local, verifica a linha de comando exata do pacote esperado, a rejeição de acesso anônimo e atributos do cookie. A verificação do caminho e da linha de comando não é uma verificação criptográfica do conteúdo do pacote nem protege contra software malicioso com acesso à máquina. Depois executa `tailscale serve --https=443 http://127.0.0.1:8080` em primeiro plano; o endereço HTTPS é mostrado pelo próprio Tailscale. No celular, conectado à tailnet, abra esse endereço e entre usando a conta do aplicativo. Pressione Ctrl+C na janela do Serve para terminar a exposição privada. Não utilize comandos de reset global: eles podem afetar outros serviços do usuário.

As pré-verificações não provam que a política de acesso da tailnet esteja correta nem são uma auditoria de segurança. O script se recusa a prosseguir caso já exista configuração Serve/Funnel reconhecida pelas consultas de status; o status pode omitir configurações de Tailscale Services, que devem ser verificadas separadamente pelo titular no painel ou via `tailscale serve get-config --all`. Qualquer configuração existente deve ser inspecionada e resolvida pelo usuário antes de usar este fluxo. Há uma pequena janela entre verificar o estado e iniciar o Serve: evite mudanças simultâneas na configuração da rede. Não compartilhe a URL com pessoas não autorizadas, use apenas `https://` e não aceite alertas de certificado inválido.

## Verificação e limites

Teste primeiro com dados sintéticos: do celular, verifique HTTPS válido, login e logout, falha de login anônimo e inclusão de lançamento fictício; desconecte o celular da tailnet e confira que o endereço deixa de ser acessível. Teste também que Ctrl+C interrompe o acesso e que dados persistem após reiniciar o aplicativo. Verifique a política de acesso dos outros dispositivos e confirme que não há exposição pública. Se qualquer verificação falhar, encerre o Serve e investigue antes de usar dados financeiros reais.

Teste local das regras de pré-verificação, sem Tailscale instalado ou alteração de rede:

```powershell
pwsh -NoProfile -File scripts/remote/readiness.Tests.ps1
pwsh -NoProfile -File scripts/local/ClaraMobileReadiness.Tests.ps1
```

Com Node.js e o módulo `playwright` disponíveis, confira o roteiro em navegador com rede desativada usando `node scripts/local/verify-mobile-setup.cjs`. O ensaio abre os arquivos locais e testa marcações, pendências, recarga e layout de 320 pixels ao desktop. No Windows, usa o Edge instalado.

Em 2026-12-01, o Tailscale não foi encontrado na máquina de desenvolvimento. Não houve login, configuração de tailnet, emissão de certificado, alteração de Serve/Funnel nem teste em telefone real. A existência deste roteiro não prova que a conexão privada funcione neste ambiente.
