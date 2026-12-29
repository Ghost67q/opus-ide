package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.List;

/**
 * Execucao do processo Gradle: saida repassada com
 * progresso e deteccoes (OOM, glibc, tarefa ausente,
 * JDK incompativel) e retry unico de OOM/correcao
 * nativa com o aprendido gravado por projeto.
 */
final class GradleRunner {

    private GradleRunner() {}

    /**
     * Roda o Gradle; se morrer com OutOfMemoryError e
     * ainda houver teto, repete uma vez com heap maior e
     * lembra o heap que funcionou pra esse projeto.
     * Erro que nao e OOM nao repete; cancelamento (excecao
     * do runner) nao chega aqui.
     */
    static int runWithOomRetry(
            ProcessBuilder builder,
            BuildEngine.Listener log) throws Exception {
        int exit = GradleRunner.runGradleProcess(builder, log);
        // Processador com nativo glibc: repete uma vez
        // com a correcao ligada (init script + .so
        // Android oficial). Passando, grava o marcador
        // e os proximos builds ja nascem corrigidos.
        if (exit != 0 && GradleRunState.lastNativeGlibc
                && !GradleRunState.nativeFixApplied && !GradleRunState.nativeFixRetried
                && !GradleRunState.cancelRequested
                && !BuildEngine.isCancelled()) {
            GradleRunState.nativeFixRetried = true;
            log.onLog(EngineTexts.t("s_tx_eng_33", "  processador com nativo glibc; repetindo com sqlite-jdbc Android"));
            GradleNativeFix.applyProcessorNativeFix(builder, log);
            exit = GradleRunner.runGradleProcess(builder, log);
            if (exit == 0 && GradleRunState.nativeFixMarkerFile != null) {
                try {
                    GradleWorkCopy.writeIfChanged(GradleRunState.nativeFixMarkerFile,
                            "sqlite-jdbc-android\n");
                    log.onLog(EngineTexts.t("s_tx_eng_34", "  correcao funcionou; lembrada p/ o projeto"));
                } catch (Exception e) {
                    log.onLog("  aviso: marcador da correcao"
                            + " nativa nao gravado ("
                            + e.getMessage() + "); proximo"
                            + " build repete a deteccao");
                }
            }
            if (exit == 0) return exit;
        }
        // Plugin/dependencia nao encontrado: com
        // --offline e artefato fora do cache o Gradle
        // diz so "nao encontrado nos repositorios"
        // (offline invisivel no erro); online, cache
        // negativo de falha anterior segura o artefato
        // por ate 24h. Retry unico tirando o offline
        // deste build (config do projeto intacta) e
        // com --refresh-dependencies, que e o caminho
        // oficial do Gradle pra revalidar o cache.
        if (exit != 0 && GradleRunState.lastResolutionNotFound
                && !GradleRunState.resolutionRetried
                && !GradleRunState.cancelRequested
                && !BuildEngine.isCancelled()) {
            GradleRunState.resolutionRetried = true;
            List<String> cmd = builder.command();
            boolean wasOffline = cmd.remove("--offline");
            if (!cmd.contains("--refresh-dependencies")) {
                cmd.add("--refresh-dependencies");
            }
            log.onLog(EngineTexts.t(wasOffline
                    ? "s_tx_eng_212" : "s_tx_eng_213",
                    wasOffline
                        ? "  offline sem o artefato no cache; repetindo online uma vez"
                        : "  artefato nao encontrado; repetindo com --refresh-dependencies"));
            exit = GradleRunner.runGradleProcess(builder, log);
            if (exit == 0) return exit;
        }
        // Saida do link nativo sumiu entre compilar e
        // linkar (ld.lld failed to open .../obj/local/
        // <abi>/lib*.so): a pasta existia no compile
        // (objeto dentro dela) e o make a recria na
        // segunda passada. Retry unico nomeado; erro
        // de codigo nao casa o padrao e nao repete.
        if (exit != 0
                && GradleRunState.lastNativeOutputMissing
                && !GradleRunState.nativeOutputRetried
                && !GradleRunState.cancelRequested
                && !BuildEngine.isCancelled()) {
            GradleRunState.nativeOutputRetried = true;
            log.onLog(EngineTexts.t("s_tx_eng_249",
                    "  saida do link nativo sumiu; repetindo uma vez"));
            exit = GradleRunner.runGradleProcess(builder, log);
            if (exit == 0) return exit;
        }
        if (exit == 0 || !GradleRunState.lastRunOom || GradleRunState.oomRetried
                || GradleRunState.cancelRequested
                || BuildEngine.isCancelled()) {
            return exit;
        }
        int next = GradleHeap.nextHeapMb(GradleRunState.currentHeapMb, GradleRunState.heapCapMb);
        if (next <= GradleRunState.currentHeapMb) {
            log.onLog(EngineTexts.t("s_tx_eng_35", "  OOM no teto de heap ({0} MB); sem repetir", GradleRunState.currentHeapMb));
            return exit;
        }
        GradleRunState.oomRetried = true;
        log.onLog(EngineTexts.t("s_tx_eng_36", "  OOM: repetindo com heap {0} -> {1} MB",
                GradleRunState.currentHeapMb, next));
        List<String> cmd = builder.command();
        for (int i = 0; i < cmd.size(); i++) {
            String arg = cmd.get(i);
            if (arg.equals("-Xmx" + GradleRunState.currentHeapMb + "m")) {
                cmd.set(i, "-Xmx" + next + "m");
            } else if (arg.startsWith(
                    "-Dorg.gradle.jvmargs=-Xmx"
                            + GradleRunState.currentHeapMb + "m")) {
                cmd.set(i, "-Dorg.gradle.jvmargs=-Xmx"
                        + next + "m" + arg.substring(
                        ("-Dorg.gradle.jvmargs=-Xmx"
                                + GradleRunState.currentHeapMb + "m")
                                .length()));
            }
        }
        // Copia de trabalho acompanha o heap novo.
        if (GradleRunState.heapWorkDir != null) {
            try {
                File props = new File(GradleRunState.heapWorkDir,
                        "gradle.properties");
                String text = props.isFile()
                        ? Files.readText(props) : "";
                String jvmArgs = GradleProperties.value(
                        text, "org.gradle.jvmargs");
                if (jvmArgs != null) {
                    // So o token -Xmx solto muda; -Xmx
                    // dentro de valor citado fica.
                    StringBuilder updated =
                            new StringBuilder();
                    for (String token : GradleProperties
                            .tokens(jvmArgs)) {
                        String clean = GradleProperties
                                .sanitizeJvmArgs(token);
                        if (clean.isEmpty()) continue;
                        if (clean.equals("-Xmx"
                                + GradleRunState.currentHeapMb
                                + "m")) {
                            clean = "-Xmx" + next + "m";
                        }
                        if (updated.length() > 0) {
                            updated.append(' ');
                        }
                        updated.append(clean);
                    }
                    GradleWorkCopy.replacePropertyLine(props,
                            "org.gradle.jvmargs=" + updated);
                }
            } catch (Exception ignored) {}
        }
        GradleRunState.currentHeapMb = next;
        exit = GradleRunner.runGradleProcess(builder, log);
        if (exit == 0 && GradleRunState.heapLearnedFile != null) {
            try {
                GradleWorkCopy.writeIfChanged(GradleRunState.heapLearnedFile,
                        String.valueOf(next));
                log.onLog(EngineTexts.t("s_tx_eng_199", "  heap {0} MB funcionou; lembrado", next));
            } catch (Exception e) {
                log.onLog("  aviso: heap aprendido nao"
                            + " gravado (" + e.getMessage()
                            + "); proximo build pode repetir"
                            + " o OOM");
            }
        }
        return exit;
    }

    /**
     * Linha de OOM de verdade, nao mencao ao nome:
     * flag de JVM (-XX:+HeapDumpOnOutOfMemoryError,
     * -XX:OnOutOfMemoryError=...) aparece em toda
     * linha de daemonOpts/comando que o Gradle loga
     * e disparava retry de heap em build sem OOM
     * nenhum. Tira as flags conhecidas e exige o
     * nome como token (java.lang.OutOfMemoryError:,
     * OutOfMemoryError solto), nao dentro de outro
     * identificador (OutOfMemoryErrorTest).
     */
    static boolean isOomLine(String shown) {
        if (shown.contains("GC overhead limit exceeded")) {
            return true;
        }
        String clean = shown
                .replace("HeapDumpOnOutOfMemoryError", "")
                .replace("OnOutOfMemoryError", "");
        String token = "OutOfMemoryError";
        int at = clean.indexOf(token);
        while (at >= 0) {
            int end = at + token.length();
            boolean beforeOk = at == 0
                    || !isIdentChar(clean.charAt(at - 1));
            boolean afterOk = end >= clean.length()
                    || !isIdentChar(clean.charAt(end));
            if (beforeOk && afterOk) return true;
            at = clean.indexOf(token, at + 1);
        }
        return false;
    }

    /**
     * Falha de resolucao de artefato, nao erro de
     * compilacao: plugin nao encontrado nas fontes,
     * dependencia sem versao em cache no offline, ou
     * "Could not find grupo:artefato:versao". Erro de
     * codigo ("cannot find symbol") nao entra.
     */
    static boolean isResolutionNotFoundLine(String shown) {
        if (shown.contains(
                "was not found in any of the following sources")) {
            return true;
        }
        if (shown.contains("No cached version")
                && shown.contains("offline")) {
            return true;
        }
        return shown.startsWith("Could not find ")
                && shown.contains(":");
    }

    /**
     * Linker nao abriu a saida dentro de obj/ (pasta
     * que o make cria): nao e erro de codigo nem de
     * simbolo, e a pasta sumindo no guest entre o
     * compile e o link do mesmo modulo.
     */
    static boolean isNativeOutputMissingLine(
            String shown) {
        return (shown.contains("ld.lld: error: failed to open")
                || shown.contains(
                        "clang: error: linker command failed"))
                && shown.contains("/obj/")
                && shown.contains(
                        "No such file or directory");
    }

    private static boolean isIdentChar(char c) {
        return Character.isLetterOrDigit(c)
                || c == '_' || c == '$';
    }

    /** Roda o Gradle e repassa a saida; devolve o exit. */
    static int runGradleProcess(ProcessBuilder builder,
            BuildEngine.Listener log) throws Exception {
        log.onStep("Gradle \u00b7 iniciando", -1f);
        GradleRunState.lastTaskLines = 0;
        GradleRunState.lastTaskNotFound = false;
        GradleRunState.lastRunOom = false;
        GradleRunState.lastResolutionNotFound = false;
        GradleRunState.lastIncompatibleJdk = false;
        GradleRunState.lastNativeGlibc = false;
        GradleRunState.lastNativeOutputMissing = false;
        GradleRunState.lastNativeAndroidFailure = null;
        Process process;
        try {
            process = builder.start();
        } catch (java.io.IOException e) {
            // Sem isto era o IOException cru do linker/
            // java, sem dizer que o Gradle nem subiu.
            throw new IllegalStateException(
                    "nao foi possivel iniciar o Gradle"
                            + " (linker/JDK): "
                            + e.getMessage(), e);
        }
        GradleRunState.runningProcess = process;
        int exit;
        try {
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(),
                            "UTF-8"));
            String line;
            boolean aapt2NoteShown = false;
            boolean systemInfoNoteShown = false;
            boolean toolchainNoteShown = false;
            boolean incompatibleNoteShown = false;
            String lastStep = "";
            long lastStepAt = 0;
            int unchangedTasks = 0;
            // Erros do compilador guardados a parte: log
            // verboso (--info) de build grande estoura o
            // teto do console e o corte pelo inicio
            // expulsava justamente o erro, sobrando so
            // "Compilation failed; see the compiler error
            // output". No fim eles voltam, uma vez.
            java.util.List<String> compilerErrors =
                    new java.util.ArrayList<String>();
            int compilerErrorCount = 0;
            while ((line = reader.readLine()) != null) {
                String shown = line.trim();
                // Ruido nosso, nao do projeto: a JVM anuncia
                // o JAVA_TOOL_OPTIONS que a propria IDE poe
                // (VFORK/user.home). So essa linha sai.
                if (shown.startsWith(
                        "Picked up JAVA_TOOL_OPTIONS:")) {
                    continue;
                }
                // O override do aapt2 ARM e intencional e
                // necessario; o AGP avisa que a opcao e
                // experimental a cada build. A propriedade
                // de supressao do AGP esconderia tambem
                // outros warnings de opcao, entao sai so
                // esta linha exata, virando nota curta uma
                // vez. Qualquer outro warning passa intacto.
                if (shown.startsWith("WARNING: The option "
                        + "setting 'android."
                        + "aapt2FromMavenOverride=")
                        && shown.endsWith(
                                "' is experimental.")) {
                    if (!aapt2NoteShown) {
                        log.onLog("aapt2 ARM da IDE");
                        aapt2NoteShown = true;
                    }
                    continue;
                }
                // SDK XML v4: e o nosso package.xml (namespaces
                // repository2/03 do manifesto oficial atual,
                // igual ao sdkmanager novo grava). AGP antigo
                // entende ate a v3 e avisa a cada build, mas
                // le o pacote e segue -- rebaixar o XML
                // arriscaria o AGP novo nao reconhecer a
                // platform (duplicada). Vira nota curta uma
                // vez por processo, sem ruido repetido.
                if (shown.startsWith("Warning: SDK processing."
                        + " This version only understands"
                        + " SDK XML versions up to")) {
                    if (!GradleRunState.sdkXmlNoteShown) {
                        GradleRunState.sdkXmlNoteShown = true;
                        log.onLog(EngineTexts.t("s_tx_eng_200", "  SDK: package.xml v4 (sem efeito)"));
                    }
                    continue;
                }
                // Barra de progresso viva: rotulo da fase
                // atual, indeterminado (total de tarefas nao
                // e conhecido no comeco; porcentagem seria
                // inventada). Dedupe + throttle de 80ms pra
                // nao inundar a UI em build grande.
                String step = GradleOutput.stepForLine(shown);
                if (step != null && !step.equals(lastStep)) {
                    long now = System.currentTimeMillis();
                    if (now - lastStepAt >= 80
                            || step.contains("configurando")
                            || step.contains("daemon")
                            || step.contains("depend")) {
                        log.onStep(step, -1f);
                        lastStep = step;
                        lastStepAt = now;
                    }
                }
                if (shown.startsWith("> Task ")) {
                    GradleRunState.lastTaskLines++;
                    // Tarefa sem mudanca nao vira linha:
                    // conta e resume uma vez. Tarefa que
                    // roda e erro passam intactos.
                    if (shown.endsWith(" UP-TO-DATE")
                            || shown.endsWith(" NO-SOURCE")
                            || shown.endsWith(" FROM-CACHE")
                            || shown.endsWith(" SKIPPED")) {
                        unchangedTasks++;
                        continue;
                    }
                }
                if (unchangedTasks > 0
                        && (shown.startsWith("FAILURE")
                                || shown.startsWith("BUILD "))) {
                    log.onLog(EngineTexts.t("s_tx_eng_37", "  {0} tarefa(s) sem mudanca",
                            unchangedTasks));
                    unchangedTasks = 0;
                }
                if (shown.contains(": error:")
                        || shown.startsWith("e: ")
                        && shown.contains(": ")) {
                    compilerErrorCount++;
                    if (compilerErrors.size() < 20) {
                        compilerErrors.add(shown);
                    }
                }
                if (GradleRunner.isOomLine(shown)) {
                    GradleRunState.lastRunOom = true;
                }
                if (GradleRunner.isNativeOutputMissingLine(
                        shown)) {
                    GradleRunState.lastNativeOutputMissing =
                            true;
                }
                if (GradleRunner.isResolutionNotFoundLine(shown)) {
                    GradleRunState.lastResolutionNotFound = true;
                }
                if (shown.contains("UnsatisfiedLinkError")
                        && (shown.contains("libc.so.6")
                        || shown.contains("libm.so.6")
                        || shown.contains("GLIBC"))) {
                    GradleRunState.lastNativeGlibc = true;
                } else if (GradleRunState.lastNativeAndroidFailure == null
                        && shown.contains("UnsatisfiedLinkError")
                        && shown.contains("dlopen failed")) {
                    // Causa real da .so Android: o loader do
                    // sqlite-jdbc tenta ela, falha, e cai
                    // silenciosamente pra extracao glibc do
                    // jar -- sem guardar esta linha, o erro
                    // final so mostra o glibc e esconde ela.
                    GradleRunState.lastNativeAndroidFailure = shown.length()
                            > 300 ? shown.substring(0, 300)
                            : shown;
                }
                if (shown.contains("Cannot locate tasks")
                        || shown.contains("not found in root")
                        || shown.contains("not found in project")) {
                    GradleRunState.lastTaskNotFound = true;
                }
                log.onLog(line);
                // Incompatibilidade Gradle x JDK: nomeia a
                // causa (matriz) em vez de deixar so o stack
                // cru do Groovy. Com a matriz aplicada nao
                // deve acontecer; se acontecer (wrapper
                // trocado, criterio forcado), o log diz o par.
                if (shown.contains(
                        "Unsupported class file major version")
                        || shown.contains(
                                "Unsupported Java version")
                        || shown.contains("requires Java")
                        && shown.contains("or higher")
                        && shown.contains("Gradle")) {
                    GradleRunState.lastIncompatibleJdk = true;
                    if (!incompatibleNoteShown) {
                        incompatibleNoteShown = true;
                        log.onLog(EngineTexts.t("s_tx_eng_39", "  causa: Gradle {0} no JDK {1} (aceita ate {2}); confira wrapper/criterio JVM",
                                GradleRunState.currentGradleVersion,
                                GradleRunState.currentJdkVersion,
                                GradleDetect.maxDaemonJdk(
                                        GradleRunState.currentGradleVersion)));
                    }
                }
                // Falha conhecida mascarada: baixar JDK/
                // toolchain (foojay) pede o servico nativo
                // SystemInfo, ausente no Android, e a causa
                // real some do erro. Traduz uma vez.
                if (!systemInfoNoteShown && shown.contains(
                        "Service 'SystemInfo' is not"
                                + " available")) {
                    systemInfoNoteShown = true;
                    log.onLog(EngineTexts.t("s_tx_eng_40", "  causa: Gradle tentou baixar JDK; a IDE so usa JDK 17/21 locais"));
                }
                if (!toolchainNoteShown && shown.contains(
                        "Cannot find a Java installation")) {
                    toolchainNoteShown = true;
                    log.onLog(EngineTexts.t("s_tx_eng_41", "  toolchain: ajuste o projeto p/ JDK 17 ou 21"));
                }
            }
            if (unchangedTasks > 0) {
                log.onLog(EngineTexts.t("s_tx_eng_38", "  {0} tarefa(s) sem mudanca",
                        unchangedTasks));
            }
            exit = process.waitFor();
            if (exit != 0
                    && !GradleRunState
                            .preparationWarningsShown) {
                java.util.List<String> warnings;
                synchronized (GradleRunState
                        .preparationWarnings) {
                    warnings = new java.util.ArrayList<String>(
                            GradleRunState
                                    .preparationWarnings);
                }
                if (!warnings.isEmpty()) {
                    GradleRunState
                            .preparationWarningsShown = true;
                    log.onLog(EngineTexts.t("s_tx_eng_224",
                            "  avisos da preparacao:"));
                    for (String warning : warnings) {
                        log.onLog("  " + warning);
                    }
                }
            }
            if (exit != 0 && compilerErrorCount > 0) {
                log.onLog(EngineTexts.t("s_tx_eng_216",
                        "  erros do compilador ({0}):",
                        compilerErrorCount));
                for (String error : compilerErrors) {
                    log.onLog("  " + error);
                }
                if (compilerErrorCount
                        > compilerErrors.size()) {
                    log.onLog(EngineTexts.t("s_tx_eng_217",
                            "  ... e mais {0}",
                            compilerErrorCount
                                    - compilerErrors.size()));
                }
            }
        } catch (java.io.IOException e) {
            // Cancelar mata o processo e fecha o stream no
            // meio da leitura ("read interrupted by close()"):
            // isso e cancelamento, nao erro de build.
            if (GradleRunState.cancelRequested || BuildEngine.isCancelled()) {
                throw new RuntimeException("Build cancelado");
            }
            throw e;
        } finally {
            if (GradleRunState.runningProcess == process) GradleRunState.runningProcess = null;
        }
        if (GradleRunState.cancelRequested || BuildEngine.isCancelled()) {
            throw new RuntimeException("Build cancelado");
        }
        return exit;
    }
}
