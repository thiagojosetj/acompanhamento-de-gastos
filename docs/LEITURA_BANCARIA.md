# Opções de leitura de planilhas do banco

Em **Extrato bancário OFX → Importar planilha CSV do banco**, a leitura padrão aceita arquivo delimitado em UTF-8 com ou sem BOM e considera a primeira linha como cabeçalho. O arquivo original permanece no aparelho. A seleção do banco, origem, colunas e convenção do cartão e a conferência da moeda seguem as regras da [leitura de planilhas](PLANILHAS.md).

Se o banco produzir texto legado, abra **Opções avançadas de leitura** antes de escolher o arquivo:

- Selecione **Windows-1252 (legado)** somente quando souber que o arquivo foi salvo nessa codificação. O leitor não tenta outra codificação automaticamente. Um arquivo com BOM UTF-8 exige o modo UTF-8; BOM de UTF-16 é recusado. Bytes inválidos em UTF-8, caracteres de controle incompatíveis e dados que não forem uma tabela válida continuam causando erro. Confira os acentos nas descrições, pois arquivos sem BOM não identificam necessariamente a sua codificação.
- Selecione de zero a dez **Linhas iniciais a ignorar**. Ignore somente títulos ou metadados que antecedem o cabeçalho. Nunca pule linhas de movimentos. O leitor descarta exatamente o número escolhido de linhas físicas e considera a linha seguinte como cabeçalho. Zero mantém a interpretação anterior.

O resumo mostra a codificação e o número de linhas iniciais antes da leitura. Após ler, a mensagem confirma quantas linhas foram ignoradas e quantos movimentos foram encontrados. Confira a quantidade de movimentos contra a exportação do banco antes de aceitar a revisão. O parser não identifica automaticamente títulos ou movimentos nas linhas descartadas.

Com a revisão da planilha aberta, mudar a codificação ou o número de linhas iniciais pede confirmação. **Cancelar** restaura as opções anteriores e mantém a planilha, o mapeamento e as escolhas de cada movimento. **Confirmar** descarta essa leitura e mantém as novas opções. Escolha o arquivo novamente e refaça o mapeamento. O CSV já preparado e o diário permanecem intactos.

Se a leitura ainda estiver em andamento ou a revisão não tiver sido aberta, mudar uma dessas opções invalida a leitura sem pedir confirmação. A saída do diário e o descarte do fluxo restauram UTF-8 e zero linhas.

Os limites permanecem 64 KiB do arquivo inteiro, incluindo as linhas ignoradas, e 200 movimentos depois do cabeçalho. O separador continua sendo detectado apenas se houver uma interpretação inequívoca entre ponto e vírgula, vírgula e tabulação. A leitura não grava nem envia o arquivo original; somente o CSV preparado, revisado explicitamente, pode ser conferido no servidor local.

## Verificação

Os testes em `bank-sheet.test.cjs` conferem UTF-8, Windows-1252, BOM incompatível, acentos, linhas ignoradas, rejeição de ambiguidades e limites. Os testes em `sheet-panel.test.cjs` conferem invalidação durante a leitura e revisão, escolhas incompatíveis e limpeza. Execute na raiz:

```powershell
pwsh -NoProfile -File scripts/quality/check-web.ps1
```

## Leitura no telefone

As áreas de aviso permanecem na página mesmo antes da escolha de arquivo para que leitores de tela possam acompanhar a primeira mensagem.

Ao escolher o arquivo, confira a quantidade de movimentos na mensagem verde. O controle passa a exibir **Trocar planilha**. O nome do arquivo não fica na tela. No cartão, a explicação sobre créditos e pagamentos fica acima do seletor para que a escolha **Deixar de fora** caiba na tela estreita.
