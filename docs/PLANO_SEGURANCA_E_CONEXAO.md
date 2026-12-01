# Plano: proteção, acesso privado e início da conexão

Objetivo aprovado: preparar backup recuperável, acesso remoto seguro e iniciar integração bancária exclusivamente de leitura. A execução deve manter o serviço privado, sem assumir consentimentos, acesso real, contratação ou proteção que não puder provar.

## Incrementos
1. Backup autenticado/criptografado fora do repositório, sem segredos no Git ou logs; recuperação para banco explicitamente escolhido e vazio, sem sobrescrever banco existente. Testar backup e restauração de dados sintéticos em PostgreSQL real, além de senha errada, arquivo corrompido e destino inseguro.
2. Acesso privado via Tailscale Serve (HTTPS somente para tailnet), com Spring ligado a localhost e cookie Secure em perfil remoto. Não usar Funnel nem habilitar acesso público; testar cookies, proteger estado existente e documentar necessidade de configuração e teste real no telefone. Computador deve permanecer ligado e conectado. Antes de uso real: revisar permissões da tailnet, riscos de quem tenha acesso, backups e segurança do dispositivo.
3. Adaptador Pluggy sandbox de leitura apenas, sem rotas de pagamento ou envio de credenciais bancárias. API do agregador recebe credenciais próprias apenas no backend; usar testes com dados e serviço locais fictícios. Paginar, limitar tempo e tamanho, rejeitar falhas e respostas incompletas sem fabricar zero ou sucesso. Não persistir/importar automaticamente antes de reconciliação. Não alegar conexão real ou compatibilidade de instituição sem consentimento e verificação reais.
4. Coordenador revisa as três lentes, executa os testes de cada incremento e portão geral, testa mutações relevantes, atualiza documentação, realiza commits em inglês e push na branch de trabalho.

A preparação não instala clientes, cria contas, habilita rede, inicia conexões bancárias nem agenda cópias reais por conta própria. Essas operações dependem de dados, software ou consentimento do titular; documentar precisamente o que foi e o que não foi validado.
