# Estado vivo

Atualizado em 2026-12-02. Branch `docs/fundacao`; consultar `git status -sb` e `git log -1` para commit e remoto.

## Pronto e verificado
Aplicativo manual local de usuário único em Java 21/Spring Boot 3.5.16 e PostgreSQL 17, com login/sessão, CSRF, isolamento por proprietário e migrações V1–V3. O perfil `remote` mantém o bind localhost e marca cookie de sessão Secure, testado via servidor HTTP real com banco sintético; o perfil não ativa rede remota por si só.

Backup manual autenticado/cifrado para fora do repositório, com restauração somente para banco novo. Três testes sintéticos em PostgreSQL/Docker verificam recuperação, senha incorreta, adulteração, ausência de sobrescrita, diretórios e watchdog; não há backup real agendado, cópia externa criada nem restauração real testada. Leia BACKUP.md, inclusive que timeout do cliente Docker não garante parar processo no contêiner e o destino pode ficar indeterminado.

Scripts opcionais preparam Tailscale Serve privado, com 15 checagens de pré-condições testadas localmente; Tailscale não está instalado nem configurado, HTTPS da tailnet e celular não foram testados. Não se demonstrou ausência de exposição pública nem permissões reais de rede. Leia ACESSO_REMOTO.md antes de qualquer ativação.

Adaptador Pluggy é estritamente sandbox e interno, sem bean, rota, persistência, importação ou leitura de banco real. Efetua autenticação e coleta de contas/transações em HTTP simulado, pagina, verifica sandbox e estados e não trata valores ausentes como zero. Token da Pluggy tem privilégios potencialmente amplos, apesar dos métodos deste cliente serem de leitura. Ainda não há consentimento, guarda de credenciais, reconciliação, sandbox real ou validação por instituição; ver PLUGGY.md e INTEGRACOES.md.

## Portão e revisão
`pwsh -NoProfile -File scripts/verify.ps1`: 36 testes Java, 3 JavaScript, 15 verificações de acesso remoto e 3 testes Python/PostgreSQL passaram; compilação com avisos como erro, PMD sobre produção e JAR concluídos. PIT gerou 177 mutações: 151 KILLED, 2 TIMED_OUT, 22 SURVIVED, 2 NO_COVERAGE; PIT apresenta 153 como detectadas somando timeouts. Sobreviventes incluem limites de paginação, cancelamento do subscriber e limites exatos; quatro apenas mudam representações redigidas para texto vazio. Não tratar resultado PIT como garantia de segurança ou cobertura total. O PIT detectou alterações na operação de limite de resposta e na validação de texto obrigatório. Em cópias sintéticas isoladas, o coordenador confirmou que os testes detectam mutações na proteção de sandbox, validação de moeda BRL, proteção da pasta de backup e condição de cookie seguro. Portão não testa ACL Windows de backup, HTTPS real, dispositivo real nem integração com provedor. Ferramentas emitem avisos sobre Mockito e plugin Spring opcional do PIT.

Revisões independentes de domínio, privacidade/dados e experiência/build identificaram e levaram a correções de moeda, limites, timeout e logs do conector, caminhos de backup, timeout de processo e identidade/cookie de sessão remota. Os testes não substituem auditoria externa. O processo e contêineres de teste desta etapa foram encerrados.

## Revalidação em 2026-12-02

Na branch `docs/fundacao`, partindo de `ba7ad39` e árvore limpa, `python scripts/backup/test_backup.py` passou 3 testes sintéticos após iniciar o Docker Desktop; a primeira tentativa executou 0 testes porque o daemon estava parado. `pwsh -NoProfile -File scripts/remote/readiness.Tests.ps1` passou 15 verificações locais. O Tailscale não foi encontrado no PATH. Não houve restauração de cópia real, teste em celular ou conexão bancária. Estas verificações não repetiram o portão completo nem PIT; os números acima são da etapa anterior. Revisão realizada pelo coordenador, sem revisor independente nesta revalidação. Nenhuma alteração de código ou esquema.

## Incremento de proteção do sandbox em 2026-12-02

O cliente rejeita respostas JSON com campos duplicados; um teste sintético demonstrou que indicadores `isSandbox` contraditórios eram aceitos antes da alteração e agora interrompem a coleta antes das contas. Nenhuma integração real ou rota foi habilitada. `pwsh -NoProfile -File scripts/verify.ps1` passou: 37 testes Java, 3 JavaScript, 15 verificações remotas e 3 testes sintéticos de backup; compilação, PMD e pacote de produção concluídos. PIT gerou 177 mutações: 151 KILLED, 2 TIMED_OUT, 22 SURVIVED e 2 NO_COVERAGE; o relatório contabiliza os timeouts entre 153 detectadas. A execução anterior ao ajuste, com a proteção ausente, confirmou que o novo teste falha; isso exercita a remoção dessa proteção, não substitui mutações das demais regras. Revisão adversarial pelo próprio coordenador, em passagens de domínio, privacidade e operação, sem revisor independente: respostas ambíguas falham fechadas e não exibem conteúdo; o teste usa somente dados sintéticos. Continuam as limitações de PIT, ACL, rede e provedor descritas acima.

## Próximos passos e armadilhas
Antes de dados reais: executar backup e teste de restauração com dados próprios em diretório privado, preservar senha e cópias externas; configurar tailnet e testar HTTPS, autorização e isolamento com celular real; validar políticas e custos; desenhar guarda e revogação de credenciais, vinculação de usuário/consentimento e reconciliação de fontes. Não usar Funnel nem tornar o servidor ou PostgreSQL públicos. Alterar APP_USERNAME muda identidade proprietária. Sem edição, categorias, PWA/offline, MFA, recuperação de conta ou hospedagem gerenciada.
