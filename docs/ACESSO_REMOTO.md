# Acesso remoto privado: preparação

## O que foi preparado

A alternativa proposta é usar **Tailscale Serve** para encaminhar HTTPS somente dentro de uma rede privada Tailscale até o aplicativo que continua em `127.0.0.1:8080`. O telefone e o computador precisam estar ligados e conectados à mesma rede Tailscale autorizada. O computador permanece responsável por executar o aplicativo e o banco; isso não é hospedagem em nuvem nem disponibiliza o app quando ele está desligado.

O [plano pessoal da Tailscale](https://tailscale.com/docs/account/manage-plans/free-plans-discounts) é anunciado como gratuito, sujeito às condições vigentes. O [Serve](https://tailscale.com/docs/features/tailscale-serve) cria um endereço HTTPS acessível dentro da tailnet; **não use Funnel**, que publica o serviço na internet. O HTTPS termina no cliente Tailscale do computador e o trecho de proxy até o aplicativo usa a interface local; o banco continua sem porta pública. Os dispositivos autorizados pela política de acesso da tailnet podem alcançar o serviço, portanto revise as permissões em vez de presumir que a rede contém apenas seus dois aparelhos. O login do aplicativo continua obrigatório; ele é uma camada adicional, não substitui a política de rede.

O recurso de [certificados HTTPS da Tailscale](https://tailscale.com/docs/how-to/set-up-https-certificates) exige MagicDNS e HTTPS habilitados; os nomes da máquina e da tailnet são publicados em registros públicos de transparência de certificados. Dados financeiros não precisam fazer parte desses nomes. Não avance se não concordar com essa publicação.

## Antes de testar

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
```

Em 2026-12-01, o Tailscale não foi encontrado na máquina de desenvolvimento. Não houve login, configuração de tailnet, emissão de certificado, alteração de Serve/Funnel nem teste em telefone real. A existência deste roteiro não prova que a conexão privada funcione neste ambiente.
