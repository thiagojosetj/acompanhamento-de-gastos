# Importar uma planilha do banco

Em **Extrato bancário OFX**, abra **Importar planilha CSV do banco**. Escolha um arquivo CSV ou TSV de até 64 KiB e 200 movimentos. Use cabeçalho e separe as colunas por vírgula, ponto e vírgula ou tabulação.

O padrão é UTF-8. Para Windows-1252 ou títulos antes do cabeçalho, confira as [opções avançadas de leitura](LEITURA_BANCARIA.md). Se mudar uma opção com a revisão aberta, cancele o descarte para manter suas escolhas.

Escolha o banco, a origem e as colunas de data, descrição, valor em reais e identificador. Quando não houver identificador estável, selecione **Sem identificador**. Informe um apelido ASCII de até 32 caracteres e mantenha o mesmo apelido para a mesma conta ou cartão. Confira o sinal das compras no cartão antes de escolher a origem. O arquivo deve conter somente movimentos em BRL, sem saldos.

Abra a revisão manual, escolha o tratamento de cada movimento e prepare o lote. Para cartão, apenas compras confirmadas podem entrar. A preparação leva os movimentos escolhidos à área de importação manual. Confira a prévia e confirme para gravar. O arquivo bruto permanece no navegador.

Layouts bancários variam e podem exigir ajustes no arquivo antes da leitura. IDs de planilha e OFX usam identificações diferentes. Sem identificador estável, alterações de descrição, data ou valor podem mudar a identidade. Confira possíveis duplicatas antes de confirmar.
