# Cofre local de preparação de lançamentos

O módulo `static/clara-pocket-store.js` permite manter localmente uma lista de até 100 lançamentos provisórios, associada ao contexto UUID do titular do diário. Os lançamentos ficam separados do diário e não alteram seus totais. A origem do navegador possui um único cofre. A senha é exclusiva do cofre, com 12 a 128 caracteres e sem espaços nas extremidades.

## Armazenamento

A chave fixa `clara-pocket-v1` no localStorage guarda exclusivamente a versão, o salt aleatório de 16 bytes, o IV aleatório de 12 bytes e o conteúdo cifrado. A derivação de chave usa PBKDF2 com SHA-256, 600.000 iterações e AES-GCM de 256 bits. A versão da estrutura está associada aos dados autenticados do AES-GCM. O UUID de contexto e a lista de registros ficam dentro do conteúdo cifrado. A CryptoKey derivada não é extraível. Um novo IV é gerado a cada gravação.

A lista de linhas segue o CSV da Clara, com UUID minúsculo precedido por `pocket_`, data civil válida entre os anos 0001 e 9998, descrição de até 120 caracteres sem controles, aspas, vírgulas ou espaços nas extremidades, quantia positiva inteira de até 99.999.999.999 centavos e tipo previsto pelo diário. Identificadores são únicos no lote. Uma edição pode acrescentar ou remover linhas; dados de um identificador preservado precisam continuar idênticos.

Criação, gravação e exclusão exigem uma trava exclusiva Web Locks por origem e conferem o conteúdo original do armazenamento antes de modificar. Gravações concorrentes com uma sessão desatualizada falham. A cifragem e a validação terminam antes da substituição atômica do valor. Falhas de armazenamento ou divergências são apresentadas à interface sem conteúdo financeiro. A exclusão exige uma sessão aberta, autenticada, vazia e da versão atual.

## Contrato do módulo

- `ClaraPocket.exists()` indica se existe um valor armazenado. Uma falha de leitura é um erro de indisponibilidade.
- `ClaraPocket.create(ownerUuid, password)` cria um cofre vazio e devolve uma sessão. Nunca substitui um cofre existente.
- `ClaraPocket.unlock(password)` desbloqueia uma sessão com a senha correta. A interface confere `belongsTo(ownerUuid)` antes de usar os registros.
- `session.entries()` devolve cópias das linhas. A captura offline usa `session.save(rows)` para substituir a lista validada sem depender da rede. `session.destroy()` apaga o cofre vazio da própria versão.
- A limpeza pelo painel usa `session.saveChecked(rows, current, recheck)`. Depois de obter a trava e cifrar a nova lista, o cofre exige que a última consulta `recheck` confirme a seleção com `true`. A função síncrona `current` e a verificação dos dados locais são repetidas ao obter a trava, após cifrar e imediatamente antes de substituir o conteúdo. Se o diário mudou, a função retorna `false` e preserva o cofre. Se a sessão mudou ou a consulta falhou, a função interrompe a gravação.
- `session.close()` elimina as referências da sessão aos registros, ao titular e à chave. A sessão fechada não permite novas alterações e devolve lista vazia.

## Limites

O navegador precisa oferecer Web Crypto e, para gravar, Web Locks. As operações funcionam localmente sem rede. Uma origem diferente ou mudança de porta tem seu próprio armazenamento. Apagar dados do navegador elimina o cofre; não existe recuperação de senha por este módulo.

O cofre protege a informação que permanece no armazenamento enquanto bloqueado. Código executado na mesma origem, extensões com acesso à página ou alguém com acesso ao navegador desbloqueado podem ler informações da sessão. Fechar uma sessão libera as referências mantidas pelo módulo; JavaScript não garante apagamento físico imediato da memória nem invalida cópias de linhas já devolvidas à interface. A comparação do conteúdo atual identifica divergências entre sessões; Web Locks coordena as abas que usam este módulo. Não constitui proteção contra scripts que não respeitam a trava ou contra restauração externa de uma cópia antiga idêntica.

## Verificação

Execute `node --test backend/src/test/js/pocket-store.test.cjs` a partir da raiz. Os testes usam Web Crypto do Node, armazenamento e travas simulados e dados inventados, sem rede ou acesso a cofres de usuários.
