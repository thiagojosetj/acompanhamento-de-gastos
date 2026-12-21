# Clara | Prévia descartável para Windows

## Montagem manual

Prepare uma pasta externa ao repositório para os testes. Copie para ela os seguintes arquivos deste diretório:

- `Abrir-Clara.cmd`
- `ClaraPreview.java`
- `LEIA-ME.md`

Copie para a mesma pasta o JAR de produção já gerado, com o nome `app.jar`, e a distribuição nativa confiável de PostgreSQL 17 para Windows, já obtida e descompactada. A estrutura deve ficar assim:

```text
Clara/
  Abrir-Clara.cmd
  ClaraPreview.java
  LEIA-ME.md
  app.jar
  pg/
    bin/
    lib/
    share/
```

Use o JDK 21 instalado em `%ProgramFiles%\Java\jdk-21*` ou defina `JAVA_HOME` com o caminho absoluto de uma instalação confiável do JDK 21. O launcher não faz downloads. Não inclua os binários, os bancos temporários nem as credenciais no Git.

## Experimentar

1. Dê duplo clique em **Abrir-Clara.cmd**.
2. Abra o endereço local mostrado na janela e use o usuário e a senha gerados para a sessão.
3. Experimente somente dados fictícios. Pressione Enter na janela para encerrar e apagar o banco.

A prévia usa um servidor e um banco PostgreSQL temporários, acessíveis em portas livres de 127.0.0.1. Ela não instala serviços, não precisa de Docker e não usa bancos existentes. Cada sessão começa vazia. As credenciais são diferentes a cada abertura.

É possível cancelar a inicialização pressionando Enter. Aguarde a mensagem de encerramento antes de fechar a janela. Se houver falha ou interrupção abrupta, a limpeza poderá ficar incompleta. Nesse caso, a janela informará o diretório temporário preservado quando puder concluir o encerramento.

Não utilize dados pessoais, financeiros reais ou credenciais de outras aplicações.

## Ensaio sintético

Para iniciar sem abrir o navegador, execute `Abrir-Clara.cmd --no-browser` na pasta montada. Para conferir o pacote por HTTP, execute `python scripts/preview/verify-preview.py "<pasta-externa-do-pacote>"` na raiz do repositório. O teste requer Python 3 no Windows e verifica login, diário vazio, logout, proteção das APIs e encerramento. Use somente um pacote de testes confiável; o teste não publica credenciais.
