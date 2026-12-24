# Arquitetura proposta

## Alternativas e escolha
A) Web responsiva instalável (PWA) + API Java: uma interface para celular e desktop, acesso offline limitado e entrega rápida; não lê notificações de outros apps. B) Android nativo + web + API: integração com notificações do Android, porém duas interfaces e maior custo. C) Aplicativo local: menos infraestrutura, mas sincronização e múltiplos usuários ficam difíceis. Proposta A como base e B como extensão quando validação mostrar necessidade; C não atende bem hospedagem e acesso futuro. Direção aprovada pelo usuário em 2026-12-01.

A proposta inicial previa uma PWA em TypeScript/React, API Java/Spring Boot e PostgreSQL. O diário atual usa HTML, CSS e JavaScript estáticos servidos pela própria aplicação Spring Boot. Versões LTS, migrações e pipeline definidos na fase 0; não escolher fornecedor de hospedagem sem verificar limites e orçamento. Segurança e isolamento desde o início mesmo com um usuário. O primeiro incremento utilizável é um protótipo web local em Spring Boot, com PostgreSQL, migrações Flyway e login de um usuário definido no ambiente. Ainda não é uma implantação hospedada, PWA ou serviço para terceiros.

## Fluxo de dados
Conector -> captura bruta minimizada e protegida -> normalização -> validação -> candidatos de conciliação -> revisão se ambíguo -> registro canônico -> relatórios. ID do provedor, conta e identificador externo garantem idempotência quando disponíveis; sem ID confiável, comparação por conta, valor, moeda, data e descrição gera sugestão, nunca prova automática. Alterações de fonte e múltiplos candidatos são auditáveis e reversíveis. Notificações e email podem não representar transação liquidada; nunca somar em duplicidade. Importações registram lote, resultados e erros sem vazar conteúdo.

Na prova local do Meu Pluggy, as capturas ficam separadas do livro manual. O lote sintético registra origem, geração do item e leitor para capturas novas. Um serviço interno exige principal autenticado para cada decisão. Vincular e rejeitar exigem a origem pessoal revisada e a geração atual. Uma divergência aberta ou rejeição impede o vínculo. Desfazer exige a revisão esperada e mantém o histórico da origem anterior. A [V33](DATABASE.md#v33--gerações-de-item-sintético) registra trocas futuras sem presumir a sequência anterior à migração. A [V34](DATABASE.md#v34--recibos-de-decisão-sintética) guarda o resultado da tentativa com uma chave por dono. A validação de um provedor real continua fora deste ensaio.

A [interface de revisão](REVISAO_SINTETICA.md) e suas rotas pertencem ao processo de teste. O servidor usa banco descartável, caminho e cookie próprios. Cada operação exige a sessão observada, e cada alteração exige CSRF. A aba guarda a referência da decisão até obter um recibo e perde a possibilidade de repetir o comando ao recarregar. O dono pode consultar a mesma chave após entrar novamente. O contexto da sessão nunca é gravado no armazenamento da página.

Saldo do banco é instantâneo com data, fonte e cobertura; cálculo derivado só pode usar ponto inicial e eventos completos, com sinalização. Transações de cartão, transferências e investimentos têm semântica própria. API usa inteiros para centavos e datas com fuso explícito.

## Segurança e operação
TLS; autenticação segura, autorização por proprietário no servidor em toda consulta e operação; segredos em gestor de ambiente, criptografia em repouso quando suportada e backups protegidos/testados. Tokens somente no backend, criptografados com chave separada, escopo mínimo, rotação e revogação; não registrar tokens, corpo de extrato ou identificadores pessoais em logs. Logs estruturados com códigos e identificadores aleatórios; métricas de sincronização e falha sem valores financeiros. Política de retenção, exclusão, restauração, gestão de incidentes e revisão antes de uso público.

Cache offline deve evitar dados sensíveis por padrão até modelo de ameaça aprovado; fila durável, criptografia e conflitos exigem desenho e testes específicos, incluindo perda de sessão e aparelho compartilhado. Service worker nunca armazena resposta financeira em cache compartilhado. Biometria via capacidades seguras do dispositivo/navegador, sem guardar biometria; avaliar WebAuthn e recuperação de conta.

## Implementação local atual
A aplicação escuta apenas 127.0.0.1; não possui TLS nem autorização para publicação. Segurança via Spring Security, sessão, CSRF, cookie HttpOnly/SameSite, credenciais configuradas externamente e bcrypt em memória. Toda consulta de lançamentos filtra pelo principal autenticado. O PostgreSQL persiste os registros do diário e mantém as capturas sintéticas em tabelas separadas. Nas operações do diário que usam recibos, a interface guarda uma referência à tentativa associada ao proprietário. A recarga pode consultar o resultado sem repetir a gravação. O contrato de cada fluxo está em [DATABASE.md](DATABASE.md). Existe um cliente Pluggy isolado para sandbox, sem rota ou integração operacional; o ensaio de composição está descrito em INTEGRACAO_SEGURA.md.

## Concorrência nas escritas do diário

Em PostgreSQL, a transação que já obteve uma fotografia em `REPEATABLE READ` pode esperar por uma trava e continuar sem ver um vínculo, estorno ou reserva confirmado por outra conexão. Por isso, a edição e a exclusão de lançamentos, as atribuições de categoria e conta e os caminhos que usam as travas de operações do diário, faturas, parcelas e hierarquia de categorias exigem `READ COMMITTED`. O serviço confere o isolamento efetivo da transação antes de prosseguir. Em outro isolamento, inclusive `SERIALIZABLE`, devolve conflito (409). Quem iniciou a transação precisa encerrá-la e reler o estado antes de decidir novamente.

As travas transacionais continuam usando as mesmas chaves e espaços de nomes. Nas operações com trava consultiva, a instrução que adquire a trava verifica o isolamento. A próxima consulta pode ver as confirmações feitas durante a espera. Na inclusão pelo repositório gerenciado pelo Spring, a transação cobre a reserva e a inserção da linha. As escritas dependem do gerenciamento transacional do Spring. Instanciar manualmente o repositório fora de uma transação não oferece a mesma garantia.

O repositório de lançamentos confere a chave de operação sob a trava do proprietário, inclusive nas chamadas internas. Uma reserva de categoria ou orçamento, um cancelamento ou o recibo de outra ação impedem a inclusão. Uma criação já aplicada só devolve o lançamento ativo com os mesmos dados originais. O controlador mantém a transação até gravar o recibo. Outro proprietário pode usar a mesma chave.

A consulta da chave de operação e o bloqueio da linha do lançamento continuam separados do controle de revisão. O servidor verifica proprietário, revisão e vínculos na transação autorizada. As verificações não alteram o nível de isolamento da instalação e não protegem alterações feitas por SQL externo ao serviço.

## Troca de usuário entre abas

Depois da primeira consulta mensal autenticada, a interface guarda em memória o contexto opaco associado ao dono. As consultas posteriores e as operações da interface enviam `X-Ledger-Context`. O servidor compara um único valor com o contexto já cadastrado para o principal da sessão. Em caso de divergência ou cabeçalho repetido, a API devolve 412 antes de chamar o controlador. A sessão, o filtro por dono e o CSRF continuam obrigatórios nas operações que os exigem.

A interface verifica a sessão novamente após obter uma trava do navegador e depois de aguardar recibos. Se receber 412 no contexto corrente, limpa o painel e os rascunhos em memória e pede novo login. A chave pendente do usuário anterior continua separada para recuperação quando ele voltar. Respostas antigas não devem renderizar parcelas ou faturas na sessão seguinte.

O contexto identifica o dono e pode permanecer igual entre entradas do mesmo usuário. A primeira consulta mensal estabelece o contexto. Clientes anteriores que omitem o cabeçalho seguem sujeitos à sessão, sem a detecção de aba antiga. Uma requisição já autorizada pode concluir na sessão original. A tela só detecta uma mudança externa ao entrar em contato com o servidor.

## Preparação de proteção e provedor
O perfil remote usa cookie de sessão Secure enquanto o Spring continua em localhost. O proxy privado HTTPS Tailscale Serve é opcional e requer ativação e validação no ambiente real. O backup cifrado em arquivo fora do Git pode ser restaurado para um banco novo. Veja [BACKUP.md](BACKUP.md) para a política de cópias e restauração.

O cliente [sandbox](PLUGGY.md) continua separado do [leitor pessoal do Passport](PASSPORT_CLIENT.md). A leitura pessoal exige autorização no PC e seleção explícita das instituições. O modo combinado exige também consentimento para o acesso privado e valida a origem aprovada. A leitura não cria lançamentos no diário. Consulte [o serviço do Passport](SERVICO_PASSPORT.md) e [o acesso pelo celular](ACESSO_REMOTO.md).
