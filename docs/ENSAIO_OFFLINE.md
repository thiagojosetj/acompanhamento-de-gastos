# Ensaio sem conta bancária

Abra **Testar-Bancos.html** no navegador. Para testar no celular, copie somente esse arquivo. Se o visualizador de arquivos não executar JavaScript, escolha um navegador compatível. Não há formulários de login, armazenamento nem chamadas ao diário ou ao banco.

1. Confira se a tela registra uma consulta com BTG, Rico e XP Banking. Em **Ver contas e avisos**, revise um movimento, deixe outro de fora e prepare o lote fictício.
2. Use **Voltar aos cenários**. Avance uma hora e confira a segunda consulta. Avance mais uma hora e verifique que a autorização encerrou sem uma terceira consulta automática.
3. Mude o cenário para uma permissão vencida da Rico. As demais instituições continuam disponíveis. Confira também os avisos do BTG e da XP e a opção de indisponibilidade geral.
4. Escolha **BTG sem produtos · Rico sem movimentos confirmados**. Confira a orientação de produtos no Passport para o BTG e a conta da Rico sem movimentos confirmados no período. Somente o cartão da XP oferece revisão neste exemplo. Uma leitura sem produtos não permite concluir que os gastos foram zero ou que a autorização falhou.
5. Abra outra revisão e use **Revogar no PC**. A revisão pendente desaparece. Um lote já preparado é independente e permanece até reiniciar. Trocar o cenário também reinicia a simulação.

A página reutiliza o painel de leitura, o formulário de revisão e a geração de lote do aplicativo. As respostas financeiras, a autenticação e o avanço do relógio são simulados. O botão de atualização não aplica o limite do servidor. No uso real, a sessão pode expirar por inatividade antes da leitura seguinte. O ensaio não comprova a disponibilidade de um produto, o acesso HTTPS nem o consentimento em uma instituição.

## Reproduzir

Na raiz do repositório, com Node.js e Playwright instalados, escolha um nome livre fora do repositório. O verificador abre o Edge no Windows ou o Chromium nos demais sistemas.

```powershell
node scripts/review/banks/build.cjs ../Testar-Bancos.html
node scripts/review/banks/verify.cjs ../Testar-Bancos.html
```

O gerador confere os trechos incorporados e o teste web verifica a política de conteúdo. O teste do navegador desliga a rede, observa as requisições e verifica cenários em larguras de 320 a 1280 pixels.
