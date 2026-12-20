# Quindim

[English](README.md) · **Português**

O Quindim corrige o que você digita no navegador. Acentos e erros de digitação são acertados assim que você termina a palavra, em português do Brasil e em inglês, no seu próprio computador: nada do que você digita é enviado. Se você já assina uma IA, conecte e o Quindim confere também gramática e pontuação.

<p align="center"><img src="docs/images/pt-BR/basic.png" width="784" alt="Um e-mail sendo escrito, com palavras corrigidas sozinhas em tracejado verde e um cartão oferecendo Manter e Desfazer"></p>

O nome vem do Quindim, o rinoceronte que guia a turma pela gramática em *Emília no País da Gramática*, de Monteiro Lobato, publicado em 1934 e hoje em domínio público.

## Instalar

Funciona no Chrome, Edge, Brave e Vivaldi, no Windows, no Linux e no Mac. Ele ainda não está na Chrome Web Store, então você carrega pelo modo do desenvolvedor. Leva um minuto.

1. Baixe o [`quindim-extension.zip`](https://github.com/Gabrielmarlier3/quindim/releases/latest/download/quindim-extension.zip) e descompacte numa pasta que vai ficar onde está. O navegador carrega a extensão dessa pasta, então não apague depois.

   <img src="docs/images/release-extension.png" alt="A página da versão, com o quindim-extension.zip destacado na lista de arquivos">

2. Digite `chrome://extensions` na barra de endereço (`edge://extensions` no Edge, `brave://extensions` no Brave).
3. Ligue o **Modo do desenvolvedor** (1), clique em **Carregar sem compactação** (2) e escolha a pasta que você descompactou, a que tem o `manifest.json` dentro.

   <img src="docs/images/pt-BR/developer-mode.png" alt="A página de extensões, com a chave Modo do desenvolvedor e o botão Carregar sem compactação marcados como 1 e 2">

   O Quindim aparece na lista:

   <img src="docs/images/pt-BR/loaded.png" width="448" alt="O cartão do Quindim na página de extensões, ligado">

4. Clique na peça de quebra-cabeça ao lado da barra de endereço e fixe o Quindim, para o botão dele ficar à vista.

   <img src="docs/images/pt-BR/pin.png" width="370" alt="O menu de extensões, com o alfinete ao lado do Quindim destacado">

Pronto. Abre uma página para você experimentar. Recarregue as abas que já estavam abertas e deixe o **Modo do desenvolvedor** ligado: sem ele, o navegador desliga o Quindim.

## Atualizar

Quando sai uma versão nova, o botão do Quindim ganha uma setinha azul e avisa. **Como atualizar** abre três passos: baixar, trocar os arquivos da pasta e recarregar. Os seus ajustes ficam.

<p align="center"><img src="docs/images/pt-BR/update.png" width="640" alt="Os três passos para atualizar: baixar a versão nova, copiar para a pasta do Quindim e recarregar o Quindim"></p>

## Como usar

- Escreva em qualquer campo de texto. Uma palavra errada é corrigida quando você termina de digitá-la e ganha um tracejado verde. Passe o mouse em cima para ver o que mudou e, se tinha escrito assim de propósito, clique em **Desfazer**.
- Uma palavra que ele não conhece, ou que pode ser mais de uma, ganha um sublinhado vermelho. Clique nela e escolha uma de até três opções.

  <img src="docs/images/pt-BR/options.png" width="784" alt="Uma palavra desconhecida sublinhada em vermelho, com um cartão oferecendo “sistema” e mais duas opções">

- Ele só troca uma palavra quando tem quase certeza. Nomes, siglas e código ficam em paz, e o texto que você cola é só sublinhado.
- A bolinha no canto do campo abre todas as correções de uma vez, e `Alt+Shift+K` também.
- Prefere decidir sempre? Desligue **Corrigir ortografia sozinho** no botão do Quindim, e as palavras são só sublinhadas. O mesmo botão desliga o Quindim num site ou em todos.

  <img src="docs/images/pt-BR/popup-auto-fix.png" width="460" alt="A chave Corrigir ortografia sozinho no botão do Quindim">

Ele cuida da ortografia: o que depende do sentido, como *esta* no lugar de *está*, precisa de uma IA.

## Gramática também, com a sua IA

Opcional. O Quindim pode usar a IA que você já assina, pela ferramenta de linha de comando da própria empresa, então não tem chave de API para comprar. Erros de gramática e pontuação ganham sublinhados próprios, cada um com uma explicação curta.

<p align="center"><img src="docs/images/pt-BR/hero.png" width="784" alt="Um e-mail sendo escrito, com erros sublinhados e um cartão sugerindo “às” no lugar de “as”"></p>

A bolinha mostra todos por tipo, para aplicar um por um ou todos juntos.

<p align="center"><img src="docs/images/pt-BR/list.png" width="640" alt="A lista de correções ao lado do e-mail, com filtros por tipo e o botão Aplicar todas"></p>

Com uma IA ligada, as frases que você digita vão para a empresa dela. Sem IA, nada do que você digita sai do seu computador.

### 1. A ferramenta da sua IA

Instale uma destas, abra um terminal e entre com a sua conta. Pode ter mais de uma.

| IA | Assinatura | Ferramenta | Login |
|---|---|---|---|
| Claude | Pro, Max ou Ultra | [Claude Code](https://code.claude.com/docs/pt/setup) | `claude`, depois `/login` |
| ChatGPT | Qualquer uma; na gratuita e na Go, conforme a OpenAI for liberando | [Codex CLI](https://github.com/openai/codex): `npm i -g @openai/codex` | `codex login` |
| Google (experimental) | Qualquer conta Google, até a gratuita | [Antigravity CLI](https://antigravity.google/docs/getting-started/?tab=cli) | `agy` |

### 2. O ajudante

Só no Windows e no Linux, por enquanto. Uma extensão de navegador não consegue usar a sua assinatura de IA sozinha, então um programinha no seu computador faz isso por ela. Ele acha todas as ferramentas da tabela que você tiver. Baixe na [última versão](https://github.com/Gabrielmarlier3/quindim/releases/latest):

- **Windows:** baixe o [`quindim-windows-amd64.exe`](https://github.com/Gabrielmarlier3/quindim/releases/latest/download/quindim-windows-amd64.exe) e abra. O arquivo ainda não é assinado, então o Windows pode dizer que protegeu o computador: clique em *Mais informações* e depois em *Executar assim mesmo*.
- **Linux:** cole isto num terminal:

  ```
  curl -fsSL https://github.com/Gabrielmarlier3/quindim/releases/latest/download/install.sh | sh
  ```

Navegadores instalados como Flatpak ou Snap não conseguem abrir o ajudante; o instalador avisa se encontrar um. [Mais sobre o ajudante](docs/helper.md) (em inglês).

### 3. Conectar

Clique no botão do Quindim, depois em **Conectar uma IA** e em **Este computador**, e deixe o navegador permitir. Quando aparecer **Pronto para corrigir**, acabou. Com mais de uma IA no computador, escolha ali mesmo qual responde.

<img src="docs/images/pt-BR/popup-connect.png" width="460" align="top" alt="O botão do Quindim com o aviso do que a IA recebe e as opções Este computador e Servidor"> <img src="docs/images/pt-BR/popup-ready.png" width="460" align="top" alt="O botão do Quindim mostrando Pronto para corrigir">

**Usar sem IA**, no mesmo lugar, volta atrás.

## No celular (Android)

O app de Android corrige acentos e erros de digitação dentro dos outros apps, com o teclado que você já usa. Quando você faz uma pausa, as palavras erradas são trocadas e ganham um tracejado verde, e uma bolinha ao lado do campo mostra o que mudou, com **Desfazer** em cada palavra. A palavra em que ele tem dúvida ganha um sublinhado vermelho, e a bolinha mostra até três opções. É tudo no próprio celular: nada do que você digita é enviado.

1. No celular, baixe o [`quindim-android.apk`](https://github.com/Gabrielmarlier3/quindim/releases/latest/download/quindim-android.apk) e abra. O Android pede para permitir instalações pelo navegador. Se o Play Protect avisar que o app é desconhecido, instale mesmo assim.
2. Ligue a bolinha: abra o Quindim, toque em **Abrir Acessibilidade**, depois em Quindim em *Apps instalados* (ou *Serviços instalados*), e ative. No Android 13 em diante, se a chave estiver cinza, abra as informações do app, toque em ⋮, escolha **Permitir configurações restritas** e tente de novo.

   <img src="docs/images/pt-BR/phone-accessibility.png" width="360" alt="A página de acessibilidade do Android para o Quindim, ativada">

Pronto. A correção já vem ligada, e o app tem um campo para você experimentar ali mesmo.

<p align="center">
  <img src="docs/images/pt-BR/phone-home.png" width="360" align="top" alt="A tela inicial do app: Ligado em todos os apps, um campo para experimentar com três palavras corrigidas e as duas chaves principais">
  <img src="docs/images/pt-BR/phone-doubt.png" width="360" align="top" alt="O painel da bolinha com uma palavra em dúvida e as opções sistema, si tema e sétima">
</p>

### Gramática no celular

Para apontar também gramática e pontuação, e deixar a IA escolher pelo contexto as palavras em dúvida, o app precisa de **um servidor seu** rodando o `quindim serve`, com a IA que você já assina: um computador em casa ou um servidor pequeno na nuvem, alcançado pela sua rede ou por uma VPN como a Tailscale. [Como montar o servidor](docs/server.md) (em inglês).

<p align="center">
  <img src="docs/images/pt-BR/phone-bubble.png" width="360" align="top" alt="Uma mensagem no celular com as palavras corrigidas, dois erros de gramática sublinhados e a bolinha mostrando 2">
  <img src="docs/images/pt-BR/phone-panel.png" width="360" align="top" alt="O painel da bolinha mostrando um erro, com Aplicar, Ignorar e Corrigir todos os 2">
</p>

1. No app, abra **Gramática com a sua IA**, coloque o endereço e a chave de acesso do seu servidor e toque em **Salvar e testar**.

   <img src="docs/images/pt-BR/phone-settings.png" width="360" alt="A tela Gramática com a sua IA, com os campos do endereço e da chave">

2. Na mesma tela, em **Segundo plano**, toque em **Permitir**, para ele continuar conferindo enquanto você usa outros apps.
3. Reinicie o celular uma vez.

Com um servidor, o app também pode ser o corretor ortográfico do celular e corrigir um trecho selecionado pelo menu de texto. [Mais sobre o app de Android](docs/android.md) (em inglês).

## Perguntas

**Custa alguma coisa?** Não. Com uma IA, ele usa a sua assinatura, como a ferramenta da própria IA, e conta nos mesmos limites de uso. O Quindim se recusa a fazer uma conferência que cobraria uma chave de API ou créditos que você comprou.

**O que ele envia?** Sem IA, nada do que você digita. No máximo duas vezes por dia ele pergunta ao GitHub se há versão nova, e dá para desligar isso nas configurações avançadas. Com uma IA, ele envia as frases que você escreve em campos de texto, para a empresa da IA escolhida, pela ferramenta dela no seu computador. Ele nunca lê campos de senha, cartão, e-mail ou número, e dá para desligar por site. [Política de privacidade](PRIVACY.pt-BR.md).

**Ele guarda o meu texto?** Não. Com uma IA, para responder frases repetidas mais rápido, ele guarda uma impressão digital de cada uma e as correções encontradas, nunca a frase.

**Qual IA é melhor?** No nosso teste de 40 erros conhecidos, repetido várias vezes, o Antigravity do Google achou os 40, o Claude Sonnet e o ChatGPT (Codex) 38 ou 39 e o Claude Haiku de 35 a 38. O Codex leva uns 4 s por conferência, o Antigravity uns 8 s. O GitHub Copilot vem a seguir; a Perplexity não tem como usar a assinatura fora dos apps dela.

**É da Anthropic, da OpenAI ou do Google?** Não, é um projeto independente.

**Google Docs?** Não funciona: o Docs desenha o texto de um jeito que extensões não conseguem ler.

## Mais

[Política de privacidade](PRIVACY.pt-BR.md). Documentação técnica, em inglês:

- [Como funciona](docs/how-it-works.md)
- [O ajudante](docs/helper.md)
- [Rodar o seu servidor](docs/server.md)
- [O app de Android em detalhe](docs/android.md)
- [Compilar a partir do código](docs/development.md)

Licença MIT, veja [LICENSE](LICENSE). As listas de palavras têm [licenças próprias](lists/data/NOTICE.md).
