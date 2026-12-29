# Plugins da Opus IDE

Plugin é um zip com JavaScript. Ele roda num processo isolado dentro do
Linux da IDE (proot + QuickJS, o `qjs` do Debian), um processo por
plugin, falando com a IDE por JSON em linhas (stdin/stdout). Plugin
travado ou em loop não derruba a IDE: tem processo próprio, thread
própria e watchdog de CPU/memória.

Pré-requisitos pra rodar: Linux instalado (Preparação da IDE), o motor
JS instalado e plugins ativados no projeto (Configurações de build;
padrão desligado, por projeto). O motor é o pacote Debian `quickjs`
(download ~391 KB, ~1,9 MB instalado, sem dependências), instalado via
apt pela própria IDE na primeira vez que um plugin sobe
(`PluginRuntime.ensureEngine()`, em thread de fundo; precisa de rede
nessa primeira vez).

O `main` é um módulo ES: pode usar `import` relativo a outros arquivos
do plugin e top-level `await`. O plugin continua rodando depois que o
`main` termina (pra receber eventos, comandos, serviços e timers) até
ser parado, bloqueado ou morto pelo watchdog. Exceção no carregamento
do `main` encerra o plugin com erro; exceção dentro de handler de
evento/timer/comando/serviço vira log ou erro pra quem chamou, não mata
o plugin.

## Estrutura do zip

```
meu-plugin.zip
  manifest.json
  main.js
  ui.html          (opcional)
  icon.png         (opcional)
```

O `manifest.json` pode estar na raiz do zip ou dentro de uma única
pasta raiz (`meu-plugin/manifest.json`, `meu-plugin/main.js`, ...).
Tetos do zip: 32 MB compactado, 64 MB descompactado, 32 MB por
arquivo, 2000 arquivos. Caminho com `..` ou absoluto recusa o zip
inteiro. Zip inválido não instala nada e não estraga a versão anterior.

Instalar um zip com o mesmo `id` atualiza o conteúdo e mantém bloqueio,
permissões concedidas, descrição/ícone ajustados pelo plugin e os
dados do `opus.storage`. Pare o plugin antes de atualizar: processo já
rodando continua com o código antigo carregado. Apagar o plugin remove
o conteúdo instalado, mas **não** apaga os dados do storage; apagar os
dados é ação separada na tela do plugin.

## manifest.json

```json
{
  "id": "meu-plugin",
  "name": "Meu Plugin",
  "version": "1.0.0",
  "description": "O que ele faz",
  "author": "Seu Nome",
  "license": "MIT",
  "engines": { "opus": ">=18.170" },
  "icon": "icon.png",
  "main": "main.js",
  "ui": "ui.html",
  "permissions": ["storage", "commands", "editor.read"],
  "contributes": {
    "commands": [
      { "id": "meu-plugin.ola", "title": "Dizer olá", "category": "Meu Plugin" }
    ],
    "menus": [
      { "command": "meu-plugin.ola", "title": "Dizer olá" }
    ],
    "panels": [
      { "id": "meu-plugin.painel", "title": "Meu Painel" }
    ],
    "languages": [
      {
        "id": "demo",
        "extensions": [".demo"],
        "rules": [
          { "pattern": "\\b(fn|let|if|else|return)\\b", "scope": "keyword" }
        ]
      }
    ]
  }
}
```

| Campo | Obrigatório | Regra |
|---|---|---|
| `id` | sim | slug: `[a-z0-9][a-z0-9._-]*`, até 64 chars, sem `..` |
| `name` | sim | até 80 chars |
| `version` | não | até 32 chars |
| `description` | não | até 500 chars |
| `author` | não | string ou `{ "name": "..." }`, até 80 chars |
| `license` | não | até 64 chars (ex.: `"MIT"`) |
| `engines.opus` | não | faixa de versão da IDE, ver abaixo |
| `icon` | não | caminho dentro do plugin **ou** data URI `data:image/...;base64,...` de até 32 mil chars |
| `main` | sim | arquivo `.js`/`.mjs` dentro do plugin; é o ponto de entrada |
| `ui` | não | arquivo HTML dentro do plugin (tela do plugin na aba Plugins) |
| `permissions` | não | só as permissões conhecidas (abaixo); desconhecida recusa o zip |
| `contributes` | não | comandos/menus/painéis/linguagens declarados, ver abaixo |

Manifest antigo, sem os campos novos, continua válido.

### engines.opus

Faixa de versão da IDE que o plugin aceita: `"*"` (qualquer), exata
`"18.178"`, comparadores `">=18.170"`, `"<19"`, combináveis por espaço
(AND), `"^18.170"` (mesma série maior, maior ou igual) e `"~18.170"`
(mesma série maior e menor, maior ou igual). Versão é numérica
pontuada. Plugin incompatível é recusado na instalação e no start, com
erro nomeando a faixa exigida e a versão da IDE. Sem `engines.opus`,
qualquer versão aceita.

### contributes

Declarações estáticas, validadas na instalação (máximo 50 itens por
lista; item inválido recusa o zip):

- `contributes.commands`: `[{id, title, category?}]`. Aparecem na
  paleta de comandos da aba Plugins mesmo com o plugin parado; tocar
  inicia o plugin antes e espera ele registrar o comando com o mesmo
  `id` via `opus.commands.register` (até 8 s). `id` é slug de até 128
  chars, `title` até 80, `category` até 40, sem `id` duplicado.
- `contributes.menus`: `[{command, title}]`. O comando entra no menu
  do editor com esse título, se o comando existir (registrado ou
  declarado em `contributes.commands`). Menu sem comando executável
  não aparece.
- `contributes.panels`: `[{id, title}]`. Vira um chip com o título do
  painel na aba Plugins, abrindo a UI do plugin — só se o plugin tiver
  UI de verdade (campo `ui` no manifest). Painel sem UI não aparece
  como se funcionasse. Todos os painéis abrem a mesma UI do plugin.
- `contributes.languages`: `[{id, extensions, rules}]`. Linguagem de
  cores declarada: no start do plugin, se `editor.syntax` estiver
  concedida e houver `rules`, registra no editor pelo mesmo caminho do
  `opus.editor.registerSyntax`. Sem `rules` ou sem a permissão, fica só
  declarada nos detalhes, sem colorir nada. `extensions` até 50 itens,
  cada uma começando com `.`.

## Permissões

O plugin **declara** no manifest; o usuário **concede** uma a uma.
Nenhuma vem concedida de fábrica. A permissão efetiva é a interseção:
declarada **e** concedida. Chamada sem concessão (ou sem declaração)
lança exceção JS com texto claro, e revogar vale na chamada seguinte:

```
Error: Permissão negada: files.read (conceda nas configurações do plugin)
```

| Permissão | Libera |
|---|---|
| `files.read` | `opus.files.read/list/exists` |
| `files.write` | `opus.files.write/mkdir/delete` |
| `editor.syntax` | `opus.editor.registerSyntax` e `contributes.languages` com rules |
| `editor.read` | `opus.editor.getActive/getText/getSelection` |
| `editor.write` | `opus.editor.setText/insertText/replaceSelection/open` |
| `build.run` | `opus.build.run` |
| `preview.run` | `opus.preview.run` |
| `logs.read` | `opus.logs.get` |
| `project.config` | `opus.project.config.get/set` |
| `internet` | `opus.net.fetch` |
| `ui` | `opus.ui.setHtml/postMessage` |
| `plugin.meta` | `opus.plugin.setDescription/setIcon` |
| `storage` | `opus.storage.get/set/remove/clear/keys` |
| `terminal.execute` | `opus.terminal.execute` |
| `commands` | `opus.commands.register/unregister/execute/list` |
| `notifications` | `opus.notifications.show` |
| `services` | `opus.services.register/unregister/list/get/call` |

`opus.log`, `console.log` e `opus.on` (eventos) não pedem permissão.
Plugin bloqueado não inicia.

## API `opus.*` (síncrona)

Todas as chamadas são síncronas: retornam o valor ou lançam `Error` com
a mensagem do host (ou a de permissão negada). Chamada lenta segura só
aquele plugin, não a IDE nem os outros plugins.

```js
opus.id                                // id do plugin
opus.log("mensagem")                   // vai pro log do plugin
console.log("também vai")              // idem (info/warn/error também)
opus.on("editor.save", function (data) {})
setTimeout(fn, ms); setInterval(fn, ms);
clearTimeout(id); clearInterval(id);
```

### Timeout por chamada

| Chamada | Timeout |
|---|---|
| padrão (maioria) | 30 s |
| `opus.build.run` / `opus.preview.run` | 10 min |
| `opus.net.fetch` | 60 s |
| `opus.terminal.execute` | o `timeoutMs` pedido (padrão 30 s, teto 120 s) |
| callback de comando/serviço | 30 s |

Estourar o timeout lança `Error` no plugin
(`Timeout: files.read não respondeu em 30s`) e o resultado tardio é
descartado; a chamada seguinte funciona normalmente. Build/preview
retornam assim que iniciam (não esperam o fim), então o teto de 10 min
é só da chamada em si.

### Arquivos do projeto: `opus.files.*`

Caminhos relativos ao projeto aberto (absoluto dentro do projeto também
é aceito). O caminho é conferido canônico, pós-symlink: `..`, absoluto
fora do projeto e symlink pra fora são erro. A raiz do projeto,
`config.json` e `.opus/` são protegidos de escrita/apagar
(`config.json` vai por `opus.project.config.set`).

```js
opus.files.read("src/main.txt")   // -> string; teto 1 MiB, acima volta cortado
opus.files.write("src/novo.txt", "conteúdo")  // cria pastas pai; teto 2 MiB
opus.files.list("src")            // -> [{name, path, directory, size, modified}]
opus.files.exists("src/main.txt") // -> boolean
opus.files.mkdir("src/pasta")     // cria a árvore
opus.files.delete("src/velho")    // recursivo, dentro do projeto
```

`list` devolve no máximo 1000 entradas. Sem projeto aberto, toda
chamada `files.*` é erro (`nenhum projeto aberto`).

### Dados próprios: `opus.storage.*`

Chave → valor JSON, persistente fora da pasta instalada
(`filesDir/plugin-data/<id>/storage.json`). Sobrevive a parar/iniciar,
atualizar, reinstalar e até apagar o plugin; só some com a ação
separada de apagar dados, ou com `clear()`.

```js
opus.storage.set("contador", 1);       // qualquer valor JSON, menos null/undefined
opus.storage.get("contador");          // -> 1; chave ausente -> undefined
opus.storage.remove("contador");       // -> true se existia
opus.storage.keys();                   // -> ["contador", ...] ordenadas
opus.storage.clear();                  // apaga tudo do plugin
```

Tetos: chave de 1 a 256 chars, valor serializado até 256 KiB, total
até 5 MiB, no máximo 1000 chaves. Estourar é erro claro e nada é
gravado pela metade (escrita atômica).

### Editor: `opus.editor.*`

Só enxerga arquivo **aberto** no editor; arquivo fechado é
`opus.files.*`. `setText` marca o arquivo como alterado e **não
salva** — salvar é do usuário. `config.json`/`.opus` também são
protegidos aqui.

```js
opus.editor.getActive()
// -> {open, path, absolutePath, name, active, dirty, line, column, loaded}
//    sem arquivo aberto: {open: false, path: null, loaded}
opus.editor.getText()              // -> string do arquivo ativo
opus.editor.getText("src/a.txt")   // -> string, se estiver aberto
opus.editor.getSelection()
// -> {open, path, ..., text, truncated, empty,
//     startLine, startColumn, endLine, endColumn}  (1-based)
opus.editor.setText("novo texto")            // arquivo ativo
opus.editor.setText("novo texto", "src/a.txt")
opus.editor.insertText("trecho")             // na posição do cursor
opus.editor.replaceSelection("trecho")       // troca a seleção
opus.editor.open("src/a.txt")                // abre no editor
```

Texto de `setText`/`insertText`/`replaceSelection` tem teto de 2 MiB;
seleção volta cortada em 64 Ki chars (`truncated: true`).

Sintaxe de cores (permissão `editor.syntax`):

```js
opus.editor.registerSyntax({
  extensions: [".demo"],
  rules: [
    { pattern: "\\b(fn|let|if|else|return)\\b", scope: "keyword" },
    { pattern: "\"[^\"]*\"", scope: "string" },
    { pattern: "//.*", scope: "comment" },
    { pattern: "\\b[0-9]+\\b", scope: "number" }
  ]
});
```

`rules` é regex Java por linha + escopo: `keyword`, `string`,
`number`, `comment`, `type` (aliases `class`/`builtin`), `function`
(`method`), `operator`, `tag`, `attribute`, `property`, `value`
(`constant`/`literal`), `annotation` (`decorator`), `normal`
(`plain`/`variable`). Escopo desconhecido ou regex inválida é erro pro
plugin, nada é gravado. Tetos: 32 extensões, 64 regras, pattern até
512 chars. Atalho: sem `rules`, `keywords: ["fn", "let"]` vira uma
regra `keyword`. O registro é persistido e o editor recolori na hora;
quem registra por último ganha a extensão disputada, e a cor continua
valendo com o plugin parado, bloqueado ou até apagado (o registro não
é removido junto).

### Comandos: `opus.commands.*`

```js
opus.commands.register({
  id: "meu-plugin.ola",
  title: "Dizer olá",
  category: "Meu Plugin",          // opcional
  execute: function (args) { return "olá, " + args; }
});
// forma curta: opus.commands.register("meu-plugin.ola", function (args) {});

opus.commands.execute("meu-plugin.ola", "mundo");  // -> "olá, mundo"
opus.commands.list();
// -> [{id, pluginId, title, category?}] de todos os plugins rodando
opus.commands.unregister("meu-plugin.ola");
```

Comando registrado aparece na paleta da aba Plugins e pode ser chamado
por outro plugin com `execute`. O callback recebe `args` (qualquer
JSON, ou `undefined` quando chamado pela paleta/menu) e o retorno
(qualquer JSON; `undefined` vira `null`) volta pra quem chamou.
Registrar `id` que outro plugin já registrou é erro; registrar de novo
o próprio `id` substitui. Parar o plugin tira os comandos dele do ar.
Comando declarado em `contributes.commands` aparece na paleta mesmo
parado (tocar inicia o plugin); comando só registrado em runtime só
aparece rodando.

### Serviços entre plugins: `opus.services.*`

```js
// plugin A expõe:
opus.services.register("meu-plugin.math", {
  soma: function (args) { return args.a + args.b; }
});
// ou uma função só: register(nome, function (metodo, args) {})

opus.services.unregister("meu-plugin.math");

// plugin B consome:
opus.services.list();
// -> [{name, pluginId, methods: ["soma"]}]
opus.services.get("meu-plugin.math");   // -> o mesmo objeto, ou null
opus.services.call("meu-plugin.math", "soma", { a: 20, b: 22 });  // -> 42
```

Os dois lados precisam da permissão `services`. Nome é slug de até 128
chars; no máximo 50 métodos. Registrar nome que outro plugin já
registrou é erro; o próprio nome pode ser registrado de novo. Chamar
serviço ausente (plugin parado ou sem registrar) ou método fora da
lista é erro claro. Parar o plugin tira os serviços dele do ar.

### Terminal no guest: `opus.terminal.execute`

```js
const r = opus.terminal.execute("echo oi; pwd", { timeoutMs: 30000 });
// -> {stdout, stderr, exitCode, timedOut, durationMs,
//     stdoutTruncated, stderrTruncated}
opus.terminal.execute("ls src", { cwd: "src" });  // subpasta do projeto
```

Roda comando shell (`bash -c`) no Linux guest, processo próprio, nunca
a sessão do Console do usuário. O cwd padrão é a pasta do projeto,
montada no mesmo caminho lógico do host; `cwd` é subpasta relativa do
projeto. Sem projeto aberto, o cwd é a home do guest (`/root`).
`timeoutMs` padrão 30 s, teto 120 s; comando até 8000 chars. É a
permissão mais forte da lista: o comando enxerga o projeto montado e o
guest inteiro — conceda só pra plugin confiável.

### Notificações: `opus.notifications.show`

```js
opus.notifications.show("Título", "texto");
opus.notifications.show({ title: "Título", body: "texto" });
```

Aviso interno da IDE (pill com o nome do plugin) + linha no log do
projeto. Título corta em 120 chars, corpo em 500; os dois vazios é
erro. Não é notificação do Android.

### Build, preview, logs, config, rede

```js
opus.build.run();
// -> {started: true, target: "apk" | "preview"}
//    ou {started: false, reason: "build ja em andamento"}
//    Inicia o mesmo build do botão principal (com destino local
//    ligado, abre o preview); não espera terminar. O fim chega
//    pelos eventos build.success/build.error ou preview.start.
opus.preview.run();
// -> {started: true} ou {started: false, reason: "..."}
opus.logs.get();          // -> string: log de build + log do app
opus.logs.get("build");   // só build (200 últimas linhas)
opus.logs.get("app");     // só app (canal de debug do Logger)
opus.logs.get("ide");     // só log da IDE
opus.project.config.get("versionName");   // -> valor, ou null
opus.project.config.set("versionName", "1.2.0");
opus.net.fetch("https://exemplo.com/dados", {
  method: "POST",                       // GET (padrão), POST, PUT, DELETE, HEAD
  headers: { "Content-Type": "application/json" },
  body: "{\"a\":1}"
});
// -> {status, headers, body, truncated}
```

`project.config` só lê/escreve as chaves seguras: `name`,
`versionName`, `versionCode`, `javaVersion`, `minSdk`, `targetSdk`,
`type`, `buildMode`, `minify`, `obfuscate`, `useDx`,
`transitiveDeps`, `deviceType`, `tvOnly` (leitura também expõe essas;
`package`/assinatura/keystore nem leitura). Valor inválido é erro e
nada é aplicado.

`net.fetch` é HTTP(S) de verdade, só host público: loopback, rede
privada e link-local são barrados (o plugin não alcança serviços
locais da IDE por aqui). Corpo enviado e resposta têm teto de 2 MiB
(resposta acima volta cortada, `truncated: true`); redirect é seguido
em GET/HEAD. Timeout de conexão/leitura de 10 s no host, dentro do
teto de 60 s da chamada.

### UI HTML: `opus.ui.*`

O arquivo do campo `ui` é o HTML inicial da tela do plugin na aba
Plugins. Em runtime o plugin troca o conteúdo e conversa com a tela
por mensagens de texto nos dois sentidos:

```js
opus.ui.setHtml("<b>oi</b>");            // teto 4 MiB
opus.ui.postMessage("texto");            // plugin -> tela
opus.ui.onMessage(function (msg) {});    // tela -> plugin (string)
```

Na página, a ponte é mínima:

```html
<button onclick="opusUi.postMessage('contar')">Contar</button>
<script>
  window.onOpusMessage = function (msg) { /* texto do plugin */ };
</script>
```

A tela é um WebView compartilhado, um plugin por vez: JavaScript
ligado, mas **sem rede** (http/https/ws/wss/file/content barrados, sem
navegação pra fora, sem DOM storage, sem acesso a arquivo). O plugin
não tem acesso ao DOM além dessas mensagens. Fora da aba Plugins o
WebView fica totalmente inativo.

### Meta do plugin: `opus.plugin.*`

```js
opus.plugin.setDescription("nova descrição");        // até 500 chars
opus.plugin.setIcon("data:image/png;base64,...");    // ou caminho interno
```

Ajusta descrição/ícone exibidos; o nome nunca muda por aqui. Valor
inválido é ignorado (mantém o anterior), sem erro. O ajuste sobrevive
a atualizar o plugin.

## Eventos: `opus.on`

```js
opus.on("editor.save", function (data) {
  opus.log("salvou " + data.path);
});
```

| Evento | Quando | `data` |
|---|---|---|
| `plugin.start` | processo subiu | `{id, version}` |
| `plugin.stop` | parada intencional começou | `{id}` |
| `plugin.dispose` | logo após o stop; prazo de limpeza | `{id}` |
| `project.open` | projeto aberto com plugins rodando | `{project, path}` (path absoluto do projeto) |
| `project.close` | projeto fechando/trocando, antes de parar | `{project, path}` |
| `editor.open` | arquivo aberto no editor | `{project, path, name}` (path relativo) |
| `editor.save` | arquivo salvo | `{project, path, name}` |
| `editor.change` | texto mudou (debounce) | `{project, path, name, length, dirty: true}` |
| `editor.selection` | seleção/cursor mudou (debounce) | `{project, path, name, line, column, endLine, endColumn, empty}` (1-based) |
| `build.start` | build de APK começou | `{project, path}` |
| `build.success` | build de APK terminou bem | `{project, path, success: true, cancelled, detail?}` |
| `build.error` | build de APK falhou/cancelou | `{project, path, success: false, cancelled, detail?}` |
| `preview.start` | preview subiu de verdade | `{project, path, mode: "isolated" \| "embedded"}` |
| `preview.stop` | preview parou | `{project, path, reason?}` |
| `ui.message` | mensagem da tela do plugin | a string (mesmo que `opus.ui.onMessage`) |

Detalhes que importam:

- **Aliases legados:** `project.opened` e `build.finished` continuam
  funcionando pra plugin antigo. A IDE entrega o nome oficial e o
  alias com o mesmo número de sequência, e o bootstrap roda só o
  primeiro handler que existir — registrar os dois não duplica.
  `build.finished` recebe o mesmo `data` de `build.success`/
  `build.error` (com `success`/`cancelled`).
- **Debounce:** `editor.change` e `editor.selection` são coalescidos
  por 150 ms: rajada vira uma entrega com o payload mais recente. O
  payload é enxuto (caminho, posição, tamanho), nunca o texto.
- **Tetos:** payload de evento frequente até 64 KiB, comum até 256 KiB
  (acima, chega `{truncated: true, bytes, event}` no lugar); no máximo
  200 eventos por segundo por plugin, excedente é descartado
  (`plugin.*` de ciclo de vida não cai nesse teto).
- **Preview não é build:** o compile do preview não emite `build.*`;
  ele emite `preview.start` quando o guest sobe. Troca de sessão de
  preview emite `preview.stop` com `reason: "replaced"` antes do novo
  `preview.start`. `build.*` é só do build de APK.
- Evento de projeto que não é o atual não vaza pros plugins do projeto
  novo. Evento que chega durante uma chamada `opus.*` espera a chamada
  voltar (invoke de comando/serviço, não: roda já, mesmo aninhado).

## Ciclo de vida e estados

Estados exibidos: `installed` (instalado, parado), `blocked`
(bloqueado, não inicia), `updating` (instalando/atualizando),
`starting`, `running`, `stopping`, `stopped` (parou limpo ou por
parada intencional) e `crashed` (morreu sozinho com erro, foi morto
pelo watchdog, ou falhou ao subir).

- **Start** recusa, com erro curto e sem subir nada: plugin bloqueado,
  `engines.opus` incompatível, conteúdo adulterado (integridade),
  Linux não instalado ou motor JS não instalado. Já rodando, start
  reinicia.
- **Stop** é com graça: envia `plugin.stop` e `plugin.dispose`, espera
  1,5 s pra limpeza síncrona do handler (dá pra gravar no storage
  dentro do `dispose`), depois fecha o stdin, destrói e mata a árvore.
  Handler de `dispose` que não termina no prazo é morto do mesmo
  jeito. Parada intencional não é crash.
- Comandos e serviços saem do ar assim que a parada começa.
- Trocar/fechar o projeto emite `project.close` e para os plugins
  dele. Abrir projeto com plugins ativados sobe os não bloqueados e
  emite `project.open`.

### Origem, integridade e histórico

Cada instalação grava: origem (nome do zip, ou URL sem credencial e
sem query), SHA-256 do pacote (o zip inteiro), SHA-256 do conteúdo
instalado e hash por arquivo, mais o histórico das últimas 20
instalações (versão, data, origem, hash do pacote). Os detalhes do
plugin mostram autor, licença, `engines.opus` e compatibilidade,
origem, hashes, histórico e o estado da integridade.

No start, o conteúdo instalado é conferido contra os hashes gravados:
arquivo gravado alterado, sumido ou virado symlink pra fora recusa o
start com erro nomeado (`Integridade falhou: arquivo alterado após a
instalação: main.js (reinstale o plugin)`). Arquivo **extra** (cache
do plugin) não conta. Plugin instalado antes desta versão, sem hash
gravado, grava o hash atual no primeiro start (confiança no primeiro
uso) e passa a ser conferido daí em diante.

Consequência prática: plugin que reescreve um arquivo do próprio zip
em runtime (pela pasta dele no guest) é recusado no próximo start.
Dado que precisa persistir vai pro `opus.storage`, não pra pasta
instalada.

## Exemplos

### Storage + comando

```json
{
  "id": "contador",
  "name": "Contador",
  "version": "1.0.0",
  "main": "main.js",
  "permissions": ["storage", "commands"],
  "contributes": {
    "commands": [{ "id": "contador.incrementar", "title": "Incrementar contador" }]
  }
}
```

```js
opus.commands.register({
  id: "contador.incrementar",
  title: "Incrementar contador",
  execute: function () {
    const total = (opus.storage.get("total") || 0) + 1;
    opus.storage.set("total", total);
    return total;
  }
});
opus.log("contador em " + (opus.storage.get("total") || 0));
```

### Reagir ao salvar

```json
{
  "id": "avisa-save",
  "name": "Avisa Save",
  "version": "1.0.0",
  "main": "main.js",
  "permissions": ["notifications", "storage"]
}
```

```js
opus.on("editor.save", function (data) {
  const saves = (opus.storage.get("saves") || 0) + 1;
  opus.storage.set("saves", saves);
  opus.notifications.show("Salvou", data.path + " (" + saves + " saves)");
});
```

### Serviço entre dois plugins

Plugin A (`permissions: ["services"]`):

```js
opus.services.register("exemplo.math", {
  soma: function (args) { return args.a + args.b; }
});
```

Plugin B (`permissions: ["services", "commands"]`):

```js
opus.commands.register({
  id: "exemplo.somar",
  title: "Somar 20 + 22",
  execute: function () {
    return opus.services.call("exemplo.math", "soma", { a: 20, b: 22 });
  }
});
```

### UI + arquivo

```json
{
  "id": "linhas",
  "name": "Linhas",
  "version": "1.0.0",
  "main": "main.js",
  "ui": "ui.html",
  "permissions": ["files.read", "ui"]
}
```

`ui.html`:

```html
<button onclick="opusUi.postMessage('contar')">Contar linhas de README.md</button>
<p id="saida"></p>
<script>
  window.onOpusMessage = function (msg) {
    document.getElementById("saida").textContent = msg;
  };
</script>
```

`main.js`:

```js
opus.ui.onMessage(function (msg) {
  if (msg !== "contar") return;
  try {
    const texto = opus.files.read("README.md");
    opus.ui.postMessage("README.md tem " + texto.split("\n").length + " linhas");
  } catch (e) {
    opus.ui.postMessage("erro: " + e.message);
  }
});
```

## Limites honestos

- **Permissão é trava da API `opus.*`, não sandbox.** O JS roda no
  guest Linux com os módulos `std`/`os` do QuickJS: enxerga o rootfs
  do Debian, a home do guest (`/root`, compartilhada com o Console
  Linux) e a pasta do próprio plugin (leitura e escrita). O que ele
  **não** enxerga direto é o projeto: a pasta do projeto não é montada
  pro processo do plugin, arquivo do projeto só via `opus.files.*` com
  permissão — exceto `opus.terminal.execute`, que monta o projeto como
  cwd do comando. Instale só plugin de fonte confiável; bloquear um
  plugin impede ele de iniciar.
- **A permissão `internet` não restringe a rede do guest.** Ela libera
  só o `opus.net.fetch` (que barra host local/privado). Dentro do
  guest, se houver ferramenta instalada (ex.: `curl` via apt) ou o
  próprio `std`/`os`, a rede do aparelho está acessível sem passar por
  essa permissão. A tela HTML do plugin, ao contrário, não tem rede.
- **Watchdog:** CPU da árvore (proot + qjs) medida via `/proc`. Uso
  alto sustentado (≥80% de um núcleo por 5 s, ou RSS ≥256 MB) avisa
  uma vez; ≥90% sustentado por 20 s, RSS ≥512 MB ou 600 s de CPU
  total mata o plugin (árvore inteira). Plugin ocioso custa ~6 MB de
  RSS (proot + qjs) e CPU ~0.
- **Protocolo:** uma linha JSON por mensagem, teto de 4 MB por linha
  (HTML da UI precisa caber). Chamada `opus.*` é síncrona e bloqueia
  o plugin até o host responder ou o timeout estourar.
- **Sem Linux ou sem motor:** start falha com erro curto
  (`Linux não instalado` / `Motor JS não instalado`). Instalar o motor
  é passo separado (apt, precisa de rede na primeira vez).
- **Dados do plugin:** escrever na pasta instalada funciona, mas
  atualizar substitui a pasta e reescrever arquivo do zip quebra a
  integridade no próximo start. Pra persistir, `opus.storage`.
- O QuickJS não é Node nem navegador: sem `require`, sem DOM, sem
  `fetch` nativo (use `opus.net.fetch`). Módulos `std`/`os` do
  QuickJS existem, mas são do guest, não da IDE.

## Pra quem implementa o host (IDE)

`PluginHost.call(pluginId, method, params)` recebe o que o runtime não
resolve sozinho, já com a permissão conferida. Internos do runtime
(não chegam ao host): `log`, `ui.setHtml/postMessage`,
`plugin.setDescription/setIcon`, `storage.*`, `commands.*`,
`services.*` e `terminal.execute`. O resto:

| Método | params | retorno esperado |
|---|---|---|
| `files.read` | `{path}` | `{content}` (host pode incluir `path/size/truncated`) |
| `files.write` | `{path, content}` | `{}` |
| `files.list` | `{path}` | `{entries: [{name, path, directory, size, modified}]}` |
| `files.exists` | `{path}` | `{exists}` |
| `files.mkdir` / `files.delete` | `{path}` | `{}` |
| `editor.registerSyntax` | `{syntax}` | `{}` |
| `editor.getActive` | `{}` | objeto do arquivo ativo (ver API) |
| `editor.getText` | `{path}` (null = ativo) | `{text}` |
| `editor.getSelection` | `{}` | objeto da seleção (ver API) |
| `editor.setText` | `{text, path}` (null = ativo) | `{}` |
| `editor.insertText` / `editor.replaceSelection` | `{text}` | `{}` |
| `editor.open` | `{path}` | `{}` |
| `notifications.show` | `{title, body}` | `{}` |
| `build.run` / `preview.run` | `{}` | objeto livre (volta pro plugin) |
| `logs.get` | `{category}` | `{text}` (ou `{lines: [...]}`) |
| `project.config.get` | `{key}` | `{value}` |
| `project.config.set` | `{key, value}` | `{}` |
| `net.fetch` | `{url, method, headers, body}` | `{status, headers, body}` |

Retorno `null` vira `{}`. Exceção vira erro JS com a mensagem. A
chamada roda em thread do pool do protocolo (nunca na thread de
leitura nem na UI), com o timeout por método da tabela acima; chamada
lenta demais vira erro JS pro plugin e o resultado tardio é
descartado.
