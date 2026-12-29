# Logs da Opus IDE

Mapa unico dos logs: fonte, arquivo, formato e como
correlacionar a mesma execucao entre console, arquivo e
MCP. Regra geral: console curto (etapa/tempo/erro limpo,
explicacao no maximo 2 linhas), detalhe tecnico no
arquivo; log do projeto e log da IDE sao fontes
separadas, nunca misturadas num texto so.

## Id de sessao

Toda execucao tem um id curto `kind-MMdd-HHmmss-xxxx`
(`LogFormat.newSessionId`), gravado entre colchetes nos
registros em arquivo: `[build-1227-202501-3f9a]`,
`[preview-...]`, `[crash-...]`, `[mcp-...]`. A fonte
app usa `app-<pid>-<inicio>` (derivado do `state.txt`
do debug injetado; no preview isolado o pid casa com o
pid do `INICIO` da caixa-preta). No console o id aparece
uma vez (fim da 1a linha do build, linha de estado do
Logger); no arquivo, em cada registro da fonte.

## Fontes

| fonte | o que e | onde mora | formato |
|---|---|---|---|
| `build` | saida do ultimo build do projeto, como no console | pasta de trabalho da IDE, `log.txt` | texto do console; 1a linha termina com `[build-...]` |
| `ide` | eventos da IDE sobre o projeto (build ok/falhou/cancelado) | pasta de trabalho da IDE, `androidlogger.txt` | `MM-dd HH:mm:ss L OpusIDE [build-...]: msg`, 1 registro por linha (continuacao indentada) |
| `app` | eventos do app em execucao (debug injetado, sem logcat/Shizuku) | `opus-debug/events.log` (+ `state.txt`, `crash-last.txt`) no canal do APK instalado ou do preview | `<epoch> <kind> <texto>`; leitura formatada `HH:mm:ss L kind: texto` |
| `preview` | caixa-preta da sessao de preview (contencao, etapa, heartbeat, fim/morte) | `<projeto>/.opus/preview-blackbox.log` (legivel) + principal em `preview-blackbox/` do external da IDE; rotacao `.prev.log`/`.prev2.log` | `HH:mm:ss.SSS [preview-...] msg`, append+fsync por evento |
| `crash` | crash da propria IDE (nao do projeto) | `crash.txt` (pendente) + `crash-last.txt` (ultimo) nos files da IDE | cabecalho `yyyy-MM-dd HH:mm:ss.SSS [crash-...] ide · onde` + pilha |
| `mcp` | historico de chamadas e eventos internos do servidor MCP | `files/mcp/history.jsonl` | JSON por linha, com campo `session` (`mcp-...` da instancia), redacao antes de gravar |

Console da aba Build mostra a fonte `build` ao vivo e
reabre do arquivo salvo. Aba Logger mostra a fonte
`app` ao vivo (poll de 1s, sem botao atualizar) com
controles do debug injetado. Card/dialogo da
caixa-preta mostram o fim da fonte `preview`
(`SandboxBlackBox.LastEnd`, com `sessionId`). Tela de
crash e "ultimo erro" das configuracoes leem a fonte
`crash`. Linha do tempo MCP (aba do projeto e
configuracoes) le a fonte `mcp`.

Detalhe de contencao/diagnostico do preview vai so pra
caixa-preta pelo canal `detail()` do `SandboxHost`
(console recebe etapa/tempo/erro que muda decisao).
Erro de compilacao sai limpo uma vez pelo `BuildLog`
(`cleanCompiler`), sem repetir bloco nem pilha; pilha
resumida so em falha da IDE/processador.

## Leitura programatica

`com.opus.engine.LogReader` e a porta unica por fonte
(build/ide/app/preview/crash), sem o chamador conhecer
arquivo/formato:

```java
List<LogReader.Entry> LogReader.read(
    Context ctx, File projectDir, String packageName,
    String source, int limit)   // Entry{source, sessionId, level, text}
String LogReader.readText(
    Context ctx, File projectDir, String packageName,
    String source, int limit)
String LogReader.lastSessionId(
    Context ctx, File projectDir, String packageName,
    String source)
```

`packageName` so e usado na fonte `app`. Fonte
ausente/vazia = lista vazia, nunca frase fake. A fonte
`mcp` continua no `McpHistory` (`query(...)`, campo
`session` em cada registro, `history.sessionId` da
instancia atual).

Outros pontos estaveis:

- `AndroidLogger.readBuildLog/readIdeLog(ctx, dir, max)`
  separados; `readProjectLog` e compat (secoes
  `--- ide ---` / `--- build ---`, vazio = `""`).
- `SandboxBlackBox.currentSessionId(projectKey)` e
  `LastEnd.sessionId` pra status correlacionar a sessao.
- `DebugInjector.snapshot(...).sessionId` (fonte app).
- Nivel: regra unica em `LogFormat`
  (`normalizeLevel`/`levelRank`/`lineLevel`); o nivel
  das configuracoes do Logger filtra a fonte `ide` de
  verdade ao gravar.

## Limpeza

Cada fonte limpa so a si mesma: limpar a aba Logger
limpa os eventos `app`; limpar o console do build apaga
o `build` salvo; configuracoes do Logger apagam
`build`+`ide` de todos os projetos (acao explicita);
caixa-preta tem exclusao propria
(`SandboxBlackBox.deleteLogs`, preserva `INICIO` de
sessao viva); historico MCP limpa pelo `McpHistory`.

## Fora do mapa (de proposito)

- Logcat (`android.util.Log`): so fallback quando nao ha
  console/arquivo (sessao sem tela, instalacao sem
  ouvinte, icone). Tag unica `OpusIDE` (sandbox usa
  `OpusSandbox` no espelho do console), fonte no
  prefixo `[install]`/`[preview]`/`[icon]`. Nunca e
  fonte de leitura da UI/MCP.
- Arquivos temporarios de ferramenta (shim nativo,
  dex isolado, daemon Gradle): nascem e morrem na
  execucao, nao sao log do usuario.
- Diagnostico de preview (`PreviewDiagnostics`): metrica
  ao vivo na tela, nao grava log.
