# Clara no Android por cabo USB

## Ligação USB assistida

No ZIP para Windows, o assistente fica na raiz da pasta Clara, ao lado de `Abrir-Diario.cmd`. Para acesso ao diário persistente já iniciado, use `Abrir-Android-USB.cmd`. Verifique a origem do SDK antes de autorizar a ligação. O assistente usa a seleção USB, a lista e o encaminhamento reverso da [CLI oficial do ADB](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/user/adb.1.md). Não é necessário executar o script PowerShell do repositório. Os dois caminhos são alternativos e não devem ser executados juntos.

O atalho opcional `scripts/android/Abrir-Android-USB.cmd` usa Java 21 e o ADB já instalado no SDK Android padrão ou em `ANDROID_HOME`. Não instala programas, altera políticas ou abre aplicativos no telefone.

Abra primeiro o diário Windows na porta local 18181. Conecte apenas um Android físico por USB, autorize a depuração no aparelho e execute o atalho. Digite SIM no console para iniciar. No Chrome do telefone, abra `http://localhost:18181/`. Use dados fictícios e mantenha o diário aberto. Pressione Enter para encerrar. A sessão termina também após duas horas.

O assistente verifica a página Clara e a resposta 401 da API local, exige um único transporte USB identificado e cria o encaminhamento com `--no-rebind`. Na saída, confere novamente o aparelho e o destino antes de remover o vínculo. Se a identidade ou o destino mudar, a remoção automática é recusada. Uma falha durante a criação pode deixar o resultado incerto. Confira manualmente antes de repetir.

Para conferir, use o `adb.exe` do SDK com `reverse --list` no aparelho correto. Remova manualmente apenas um vínculo comprovadamente criado para esta sessão com `reverse --remove tcp:18181`. Não use `--remove-all`. O encaminhamento não possui identificador de proprietário, portanto evite ferramentas concorrentes que usem a mesma porta. Desconecte o cabo e desative a depuração USB se não precisar dela.

Os testes em `ClaraAndroidTest.java` usam uma ponte falsa e não acessam dispositivos. A validação física depende do titular.

O assistente usa `adb -d get-serialno` para selecionar USB e exige correspondência com o único dispositivo autorizado de `devices -l`. O marcador `usb:` pode estar ausente conforme o backend do ADB. Em caso de identidade ambígua, emulador ou transporte de rede, a conexão é recusada.

A cada cinco segundos o assistente revalida o diário local e o vínculo. Em caso de falha, encerra a sessão e tenta remover apenas o vínculo confirmado. A limpeza também é tentada uma única vez no encerramento do processo. A remoção é conferida depois do comando. Encerramento forçado pode impedir a limpeza. O atalho exige JDK 21 e não aceita argumentos.


Esta opção serve para desenvolvimento e testes com dados fictícios. O diário continua no computador e precisa estar aberto em `127.0.0.1:18181`. O script não instala aplicativos, não abre o navegador do telefone e não expõe o servidor à rede local.

## Conectar

1. Instale o [SDK Platform-Tools oficial do Android](https://developer.android.com/tools/releases/platform-tools) no computador. O script procura `adb.exe` nas pastas usuais do SDK indicadas por `LOCALAPPDATA`, `ANDROID_HOME` ou `ANDROID_SDK_ROOT`. Confira a procedência antes de executar.
2. No Android, habilite as opções do desenvolvedor e a depuração USB. Conecte um único aparelho por cabo e autorize somente o computador de confiança. Mantenha o diário aberto no computador.
3. Execute `scripts/android/Conectar-Android.cmd` com dois cliques. A política efetiva do Windows PowerShell precisa permitir esse script. Em uma máquina com política `AllSigned`, é necessária uma assinatura válida e confiável; com `Restricted`, o script não pode ser iniciado. Uma cópia descarregada também pode exigir assinatura sob `RemoteSigned`. O iniciador não altera a política de execução. Use uma cópia assinada ou aprovada conforme o procedimento do responsável pelo computador. Se o SDK estiver em outro lugar e a política permitir, execute no PowerShell `& .\scripts\android\Conectar-Android.ps1 -AdbPath 'C:\caminho\platform-tools\adb.exe'`.
4. No Chrome do telefone, abra `http://localhost:18181/` e faça login com a senha exibida pelo iniciador do diário.
5. Saia da Clara no telefone e pressione Enter na janela do script para retirar o vínculo. Depois desabilite a depuração USB e desconecte o cabo.

O script verifica o serviço local e uma API sem autenticação antes de criar o encaminhamento reverso. Usa somente o aparelho USB único autorizado, recusa uma porta já encaminhada e confere a identidade do aparelho e o destino antes de remover o vínculo. Se o aparelho desaparecer ou o vínculo mudar, ele preserva os mapeamentos e avisa.

Se a criação do vínculo perder a resposta ou retornar erro depois de enviar o comando, o resultado pode ser inconclusivo. O iniciador encerra com aviso e não remove automaticamente nenhum vínculo. Mantenha o aparelho conectado e confira a lista antes de tentar novamente. Se a remoção também não puder ser confirmada, o iniciador encerra com falha e orienta a mesma conferência.

## Conexão manual com as ferramentas oficiais

Se o iniciador não estiver disponível, o [encaminhamento reverso do Android](https://developer.android.com/develop/ui/views/layout/webapps/access-local-server) também funciona diretamente pelo ADB. Use um computador de confiança, a Clara já aberta e apenas um Android autorizado. Não altere a política de execução.

1. No terminal da pasta oficial `platform-tools`, execute `.\adb.exe devices -l`. Pare se houver mais de um aparelho, se o aparelho não for o esperado ou se o estado não for `device`.
2. Confira `.\adb.exe -d get-serialno` e `.\adb.exe -d reverse --list`. Se a porta 18181 já estiver encaminhada, pare. Guarde o número de série apenas localmente.
3. Execute `.\adb.exe -d reverse --no-rebind tcp:18181 tcp:18181`. Só continue se o comando concluir com êxito. Abra `http://localhost:18181/` no Chrome do Android.
4. Ao terminar, saia do diário no aparelho. Confira novamente o número de série e a lista. Remova o vínculo criado por você conforme a próxima seção. Desative a depuração USB e desconecte o cabo.

## Vínculo preservado

Confira primeiro `adb -d get-serialno` e `adb -d reverse --list`. Somente se confirmar que o aparelho é o mesmo e que o vínculo pertence a esta sessão, execute `adb -s SERIAL reverse --remove tcp:18181`. Substitua `SERIAL` pelo número conferido. Não use `--remove-all` e não encerre o servidor ADB para resolver esse aviso.

O ADB não fornece um identificador exclusivo para uma sessão de encaminhamento. Se outra ferramenta puder ter substituído um vínculo por outro idêntico, não é possível distinguir os dois automaticamente. Evite gerenciar a mesma porta em paralelo.

## Testes sintéticos

Execute `pwsh -NoProfile -File scripts/android/test-usb.ps1` ou `powershell -NoProfile -File scripts/android/test-usb.ps1`. Os testes simulam respostas do ADB e do servidor local. Não acessam um dispositivo ou a rede.

Referências oficiais: [ADB e encaminhamento reverso](https://developer.android.com/develop/ui/views/layout/webapps/access-local-server) e [encaminhamento pelo Chrome DevTools](https://developer.chrome.com/docs/devtools/remote-debugging/local-server/).
