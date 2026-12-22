# Captura offline

A página `/bolso.html` abre um cofre já criado em **Mais seções → Captura offline** no painel. A página precisa estar disponível no dispositivo antes de ficar sem conexão. O diário pode ser aberto pelo link **Voltar ao diário** quando o servidor estiver disponível.

Digite a senha de 12 a 128 caracteres para desbloquear. Informe data, descrição, valor em reais e tipo. Os valores são guardados em centavos inteiros. Use até duas casas decimais, com vírgula ou ponto, sem separador de milhar. A descrição aceita até 120 caracteres e não aceita aspas, vírgulas, controles ou espaços nas extremidades.

O cofre comporta até 100 pendências. Para corrigir uma linha, exclua-a após confirmar e faça uma nova captura. A página não envia lançamentos ao diário e não calcula saldos. Bloqueie o cofre ao terminar. Ocultar a página, sair dela ou ficar dois minutos sem interação também bloqueia o acesso e limpa os campos exibidos.

Se o cofre não existir, crie-o no painel. Se a gravação falhar, desbloqueie novamente para conferir o conteúdo antes de repetir. A disponibilidade offline depende da preparação da página e dos recursos pelo mecanismo de instalação da Clara.

Durante a gravação, os campos ficam indisponíveis para evitar perder a próxima digitação. A descrição aceita apóstrofo e rejeita separadores de linha e sequências Unicode inválidas. A senha considera cada ponto de código Unicode como um caractere.

## Testes

Execute `node --test backend/src/test/js/bolso.test.cjs` na raiz do projeto. Os testes usam dados sintéticos e sessões simuladas.
