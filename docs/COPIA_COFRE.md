# Cópia e restauração do cofre

O painel confere a versão do worker ativo antes de declarar a captura pronta. Se uma atualização estiver aguardando ativação, feche todas as telas antigas e reabra a Clara. Ao trocar o arquivo durante a conferência da sessão, a recuperação é interrompida. Selecione novamente e confirme a cópia desejada.

1. Desbloqueie a captura offline e use **Salvar cópia cifrada** abaixo das pendências. Confira se o navegador gravou o arquivo `.claracofre` e mantenha-o numa pasta privada. A senha é a mesma do cofre na data da cópia. Guarde-a separadamente.
2. No novo aparelho, entre no mesmo diário. Abra **Captura offline → Preparar neste aparelho**. Em um navegador sem cofre, escolha **Já tenho uma cópia do cofre**, selecione o arquivo e informe a senha da cópia.
3. Confira as pendências depois de recuperar. Uma cópia antiga pode conter anotações já importadas ou descartadas. A recuperação conserva os identificadores. Confira a prévia e deixe de fora o que não desejar. O diário não recebe nenhuma anotação até a etapa de revisão.

Uma cópia do cofre não substitui a cópia do diário no Windows. A tela de captura passou a usar o cache de arquivos públicos `clara-bolso-v2`. O armazenamento do cofre continua compatível com a primeira versão. Em uma atualização, feche as abas antigas e prepare novamente se necessário.

O módulo local permite exportar o envelope cifrado de uma sessão aberta e atual por `session.backup()`. O retorno é uma string ASCII no mesmo formato do armazenamento. O limite em bytes está em `ClaraPocket.backupLimit`.

`ClaraPocket.restore(ownerUuid, password, raw, current)` valida o envelope canônico, autentica e decifra os dados e confere o titular. O callback síncrono `current()` deve retornar `true` apenas enquanto a sessão da interface continuar válida. A gravação exige armazenamento vazio, conferido dentro da trava exclusiva. Uma nova chave derivada de salt novo e um IV novo cifram os mesmos registros e identificadores. O retorno é uma sessão aberta que a interface deve fechar.

A operação recusa cofres existentes, senhas incorretas, arquivos alterados ou fora do formato, titular diferente e sessão obsoleta. A restauração não importa movimentos para o diário. Guarde a cópia em local privado e preserve a senha original. Perder a senha impede a recuperação.

O arquivo continua sensível mesmo cifrado. Quem obtiver a cópia pode tentar adivinhar a senha fora do navegador. A cópia representa apenas a revisão exportada. Limpar dados do navegador pode apagar o cofre local; mantenha a cópia separada se precisar de recuperação.
