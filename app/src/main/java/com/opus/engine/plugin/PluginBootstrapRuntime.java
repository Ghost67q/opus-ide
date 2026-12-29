package com.opus.engine.plugin;

/** Bootstrap JS: console, timers, idle e carga do main. */
final class PluginBootstrapRuntime {

    private PluginBootstrapRuntime() {}

    static void append(StringBuilder sb) {
        sb.append("\n");
        sb.append("function joinArgs(args) {\n");
        sb.append("  const parts = [];\n");
        sb.append("  for (let i = 0; i < args.length; i++) {\n");
        sb.append("    const a = args[i];\n");
        sb.append("    parts.push(typeof a === \"string\" ? a\n");
        sb.append("               : JSON.stringify(a));\n");
        sb.append("  }\n");
        sb.append("  return parts.join(\" \");\n");
        sb.append("}\n");
        sb.append("globalThis.console = {\n");
        sb.append("  log: function () { logLine(joinArgs(arguments)); },\n");
        sb.append("  info: function () { logLine(joinArgs(arguments)); },\n");
        sb.append("  warn: function () { logLine(joinArgs(arguments)); },\n");
        sb.append("  error: function () { logLine(joinArgs(arguments)); }\n");
        sb.append("};\n");
        sb.append("\n");
        sb.append("if (typeof globalThis.setTimeout !== \"function\") {\n");
        sb.append("  globalThis.setTimeout = function (fn, ms) {\n");
        sb.append("    return os.setTimeout(fn, ms || 0);\n");
        sb.append("  };\n");
        sb.append("  globalThis.clearTimeout = function (id) {\n");
        sb.append("    os.clearTimeout(id);\n");
        sb.append("  };\n");
        sb.append("}\n");
        sb.append("if (typeof globalThis.setInterval !== \"function\") {\n");
        sb.append("  let nextTimer = 1;\n");
        sb.append("  const intervals = {};\n");
        sb.append("  globalThis.setInterval = function (fn, ms) {\n");
        sb.append("    const id = nextTimer++;\n");
        sb.append("    const tick = function () {\n");
        sb.append("      if (!intervals[id]) return;\n");
        sb.append("      try { fn(); } catch (e) {\n");
        sb.append("        logLine(\"Erro no timer: \"\n");
        sb.append("                + (e && e.message ? e.message : e));\n");
        sb.append("      }\n");
        sb.append("      if (intervals[id]) {\n");
        sb.append("        intervals[id] = os.setTimeout(tick, ms || 0);\n");
        sb.append("      }\n");
        sb.append("    };\n");
        sb.append("    intervals[id] = os.setTimeout(tick, ms || 0);\n");
        sb.append("    return id;\n");
        sb.append("  };\n");
        sb.append("  globalThis.clearInterval = function (id) {\n");
        sb.append("    if (intervals[id]) {\n");
        sb.append("      os.clearTimeout(intervals[id]);\n");
        sb.append("      delete intervals[id];\n");
        sb.append("    }\n");
        sb.append("  };\n");
        sb.append("}\n");
        sb.append("\n");
        sb.append("// Idle: eventos do host chegam pelo read handler; timers\n");
        sb.append("// do plugin rodam no loop do qjs. Durante uma chamada\n");
        sb.append("// opus.* quem le o stdin e a propria chamada (bloqueante);\n");
        sb.append("// evento/invoke que chega no meio fica em pending e roda\n");
        sb.append("// depois que a chamada voltar.\n");
        sb.append("os.setReadHandler(0, function () {\n");
        sb.append("  const n = os.read(0, readBuf, 0, readBuf.byteLength);\n");
        sb.append("  if (n === 0) {\n");
        sb.append("    os.setReadHandler(0, null);\n");
        sb.append("    std.exit(0);\n");
        sb.append("  }\n");
        sb.append("  if (n < 0) return;\n");
        sb.append("  inBuffer += utf8Decode(new Uint8Array(readBuf, 0, n));\n");
        sb.append("  const lines = takeLines();\n");
        sb.append("  for (let i = 0; i < lines.length; i++) {\n");
        sb.append("    if (!lines[i]) continue;\n");
        sb.append("    let msg;\n");
        sb.append("    try { msg = JSON.parse(lines[i]); } catch (e) { continue; }\n");
        sb.append("    dispatch(msg);\n");
        sb.append("  }\n");
        sb.append("});\n");
        sb.append("\n");
        sb.append("import(mainPath).then(function () {\n");
        sb.append("  ready = true;\n");
        sb.append("  flushPending();\n");
        sb.append("}).catch(function (e) {\n");
        sb.append("  const message = e && e.message ? e.message : String(e);\n");
        sb.append("  logLine(\"Erro ao carregar plugin: \" + message);\n");
        sb.append("  if (e && e.stack) std.err.puts(String(e.stack) + \"\\n\");\n");
        sb.append("  std.exit(1);\n");
        sb.append("});\n");
    }
}
