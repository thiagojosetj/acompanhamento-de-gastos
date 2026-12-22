# Importar uma planilha do banco

Em **Extrato bancário OFX**, abra **Importar planilha CSV do banco**. Escolha um arquivo UTF-8 CSV ou TSV de até 64 KiB e 200 movimentos. O leitor aceita cabeçalho e separadores vírgula, ponto e vírgula ou tabulação.

Escolha o banco, a origem e as colunas de data, descrição, valor em reais e identificador. Quando não houver identificador estável, selecione **Sem identificador**. Informe um apelido ASCII de até 32 caracteres e mantenha o mesmo apelido para a mesma conta ou cartão. Confira o sinal das compras no cartão antes de escolher a origem. O arquivo deve conter somente movimentos em BRL, sem saldos.

Abra a revisão manual, escolha o tratamento de cada movimento e prepare o lote. Para cartão, apenas compras confirmadas podem entrar. A preparação leva os movimentos escolhidos à área de importação manual. Confira a prévia e confirme para gravar. O arquivo bruto permanece no navegador.

Layouts bancários variam e podem exigir ajustes no arquivo antes da leitura. IDs de planilha e OFX usam identificações diferentes. Sem identificador estável, alterações de descrição, data ou valor podem mudar a identidade. Confira possíveis duplicatas antes de confirmar.
