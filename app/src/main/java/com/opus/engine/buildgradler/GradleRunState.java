package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import java.io.File;

/**
 * Estado volatil da execucao Gradle atual (build nao roda
 * concorrente): processo, cancelamento, heap/OOM, JDK,
 * correcao de nativo glibc e notas ja mostradas. Quem
 * escreve e quem le esta nomeado em cada modulo.
 */
final class GradleRunState {

    private GradleRunState() {}

    static volatile Process runningProcess;
    static volatile boolean cancelRequested;
    static volatile File gradleHomeDir;
    /** Linhas "> Task" da ultima execucao (contagem honesta). */
    static volatile int lastTaskLines;
    static volatile boolean lastTaskNotFound;
    /** Por que o preview enxuto nao montou (fallback honesto). */
    static volatile String lastPreviewLeanFailure;
    /** Ultima execucao morreu com OutOfMemoryError. */
    static volatile boolean lastRunOom;
    // Estado do heap da execucao atual (build nao roda
    // concorrente): heap efetivo, teto do aparelho, args
    // extras do projeto e onde lembrar o heap que
    // funcionou depois de um OOM.
    static volatile int currentHeapMb;
    static volatile int heapCapMb;
    static volatile String projectJvmExtra = "";
    static volatile File heapLearnedFile;
    static volatile File heapWorkDir;
    static volatile boolean oomRetried;
    /** Ultima execucao falhou resolvendo plugin/
     *  dependencia nao encontrado (offline sem cache
     *  ou cache negativo): retry unico online com
     *  refresh, sem tocar a config do projeto. */
    static volatile boolean lastResolutionNotFound;
    static volatile boolean resolutionRetried;
    /** Link nativo morreu abrindo a saida em obj/ que
     *  o make tinha criado (pasta some entre compilar
     *  e linkar no guest): retry unico, o make recria. */
    static volatile boolean lastNativeOutputMissing;
    static volatile boolean nativeOutputRetried;

    /**
     * Gradle/JDK da execucao atual (build nao roda
     * concorrente): nomeiam a causa quando a saida do
     * Gradle denuncia incompatibilidade, em vez de stack
     * cru. O JDK e escolhido por projeto pela matriz
     * GradleDetect.chooseJdk (17 ou 21, cache por versao).
     */
    static volatile String currentGradleVersion = "";
    static volatile int currentJdkVersion;
    static volatile boolean lastIncompatibleJdk;
    // Processador com nativo glibc (libc.so.6) no daemon:
    // deteccao pela falha real + retry uma vez com a
    // correcao ligada + marcador aprendido por projeto,
    // espelho do heap aprendido. Quem nunca bateu roda
    // com comando/env identicos aos de antes.
    static volatile boolean lastNativeGlibc;
    /** Primeira falha de dlopen nao-glibc da execucao (a
     *  causa real quando a .so Android falha e o loader
     *  cai pra .so glibc do jar). */
    static volatile String lastNativeAndroidFailure;
    static volatile boolean nativeFixRetried;
    static volatile boolean nativeFixApplied;
    static volatile File nativeFixMarkerFile;
    static volatile File nativeFixToolsDir;
    static volatile File nativeFixTmpDir;
    /** Nota do SDK XML v4 ja mostrada neste processo. */
    static volatile boolean sdkXmlNoteShown;
    /**
     * Avisos da preparacao/configuracao deste build.
     * Eles nascem no comeco do log e o teto do console
     * corta pelo inicio em build verboso: a causa
     * (submodulo nao buscado, por exemplo) sumia e
     * sobrava so o erro longe dela. Na falha o runner
     * reemite uma vez, igual aos erros do compilador.
     */
    static final java.util.List<String> preparationWarnings =
            new java.util.ArrayList<String>();
    static volatile boolean preparationWarningsShown;

    /** Cancelamento pedido (botao ou BuildEngine). */
    static boolean isCancelled() {
        return cancelRequested || BuildEngine.isCancelled();
    }

    /**
     * Para a preparacao quando o cancelamento chegou
     * antes do processo Gradle existir: sem isto, cancelar
     * durante download/sync/comando era ignorado e o build
     * rodava inteiro pra so entao dizer "cancelado".
     * Mesma excecao/mensagem do runner.
     */
    static void checkCancelled() {
        if (isCancelled()) {
            throw new RuntimeException("Build cancelado");
        }
    }
}
