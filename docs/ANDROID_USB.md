# Clara no Android por cabo USB

Esta opção serve para desenvolvimento e testes com dados fictícios. O diário continua no computador e precisa estar aberto em `127.0.0.1:18181`. O script não instala aplicativos, não abre o navegador do telefone e não expõe o servidor à rede local.

## Conectar

1. Instale o [SDK Platform-Tools oficial do Android](https://developer.android.com/tools/releases/platform-tools) no computador. O script procura `adb.exe` nas pastas usuais do SDK indicadas por `LOCALAPPDATA`, `ANDROID_HOME` ou `ANDROID_SDK_ROOT`. Confira a procedência antes de executar.
2. No Android, habilite as opções do desenvolvedor e a depuração USB. Conecte um único aparelho por cabo e autorize somente o computador de confiança. Mantenha o diário aberto no computador.
3. Execute `scripts/android/Conectar-Android.cmd` com dois cliques. A política efetiva do Windows PowerShell precisa permitir esse script. Em uma máquina com política `AllSigned`, é necessária uma assinatura válida e confiável; com `Restricted`, o script não pode ser iniciado. Uma cópia descarregada também pode exigir assinatura sob `RemoteSigned`. O iniciador não altera a política de execução. Use uma cópia assinada ou aprovada conforme o procedimento do responsável pelo computador. Se o SDK estiver em outro lugar e a política permitir, execute no PowerShell `& .\scripts\android\Conectar-Android.ps1 -AdbPath 'C:\caminho\platform-tools\adb.exe'`.
4. No Chrome do telefone, abra `http://localhost:18181/` e faça login com a senha exibida pelo iniciador do diário.
5. Saia da Clara no telefone e pressione Enter na janela do script para retirar o vínculo. Depois desabilite a depuração USB e desconecte o cabo.

O script verifica o serviço local e uma API sem autenticação antes de criar o encaminhamento reverso. Usa somente o aparelho USB único autorizado, recusa uma porta já encaminhada e confere a identidade do aparelho e o destino antes de remover o vínculo. Se o aparelho desaparecer ou o vínculo mudar, ele preserva os mapeamentos e avisa.

Se a criação do vínculo perder a resposta ou retornar erro depois de enviar o comando, o resultado pode ser inconclusivo. O iniciador encerra com aviso e não remove automaticamente nenhum vínculo. Mantenha o aparelho conectado e confira a lista antes de tentar novamente. Se a remoção também não puder ser confirmada, o iniciador encerra com falha e orienta a mesma conferência.

## Vínculo preservado

Confira primeiro `adb -d get-serialno` e `adb -d reverse --list`. Somente se confirmar que o aparelho é o mesmo e que o vínculo pertence a esta sessão, execute `adb -s SERIAL reverse --remove tcp:18181`. Substitua `SERIAL` pelo número conferido. Não use `--remove-all` e não encerre o servidor ADB para resolver esse aviso.

O ADB não fornece um identificador exclusivo para uma sessão de encaminhamento. Se outra ferramenta puder ter substituído um vínculo por outro idêntico, não é possível distinguir os dois automaticamente. Evite gerenciar a mesma porta em paralelo.

## Testes sintéticos

Execute `pwsh -NoProfile -File scripts/android/test-usb.ps1` ou `powershell -NoProfile -File scripts/android/test-usb.ps1`. Os testes simulam respostas do ADB e do servidor local. Não acessam um dispositivo ou a rede.

Referências oficiais: [ADB e encaminhamento reverso](https://developer.android.com/develop/ui/views/layout/webapps/access-local-server) e [encaminhamento pelo Chrome DevTools](https://developer.chrome.com/docs/devtools/remote-debugging/local-server/).
