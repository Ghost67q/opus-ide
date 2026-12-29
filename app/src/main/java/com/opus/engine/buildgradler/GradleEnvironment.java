package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.GitSubmodules;
import com.opus.engine.Files;
import com.opus.engine.NativeBin;
import com.opus.engine.linux.GuestExec;
import com.opus.engine.Toolchain;
import com.opus.engine.process.ExecEnvironment;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Ambiente do processo Gradle: JAVA_HOME/SDK/gradle-
 * home da IDE, git da IDE no PATH, JAVA_TOOL_OPTIONS
 * so VFORK/user.home (+ correcao nativa), shim de exec,
 * resolv.conf e LD_LIBRARY_PATH sem lib-sombra.
 * Montado via ExecEnvironment (process/): PATH exato e
 * estavel entre builds (daemon reaproveitado mantem o
 * ambiente de quem o subiu), OPUS_EXEC_ROOTS cobrindo
 * tools/toolchain/filesDir pro shim resolver ferramenta
 * chamada pelo nome (git solto do daemon batia no W^X).
 */
final class GradleEnvironment {

    private GradleEnvironment() {}

    static void apply(GradleBuildPlan plan,
            String nativeFixProps) {
        // Ambiente herdado nao decide rede nem JVM:
        // proxy de fora furava o "sem proxy" (git le
        // *_proxy do ambiente) e _JAVA_OPTIONS/
        // JDK_JAVA_OPTIONS injetaria opcao em cliente,
        // daemon e worker fora do nosso controle.
        // JAVA_TOOL_OPTIONS e nosso, gravado abaixo.
        // O resto do herdado fica (comportamento atual);
        // PATH/LD_LIBRARY_PATH/raizes sao exatos, sem
        // mistura com o ambiente de quem subiu a IDE.
        ExecEnvironment env = ExecEnvironment.inherited();
        String[] inherited = {"http_proxy", "https_proxy",
                "all_proxy", "HTTP_PROXY", "HTTPS_PROXY",
                "ALL_PROXY", "JDK_JAVA_OPTIONS",
                "_JAVA_OPTIONS"};
        for (String name : inherited) {
            env.remove(name);
        }
        plan.builder.directory(plan.work);
        plan.builder.redirectErrorStream(true);
        env.env("JAVA_HOME", plan.jdk.getAbsolutePath());
        env.env("ANDROID_HOME", plan.sdk.getAbsolutePath());
        env.env("ANDROID_SDK_ROOT",
                plan.sdk.getAbsolutePath());
        env.env("GRADLE_USER_HOME",
                new File(plan.tools, "gradle-home")
                        .getAbsolutePath());
        env.home(plan.tools);
        // AGP grava metricas em ANDROID_USER_HOME (ou
        // ~/.android); sem isso ele caia no home do Termux
        // embutido no JDK e avisava que nao era gravavel.
        File androidUserHome = new File(plan.tools, ".android");
        androidUserHome.mkdirs();
        env.env("ANDROID_USER_HOME",
                androidUserHome.getAbsolutePath());
        env.env("ANDROID_PREFS_ROOT",
                plan.tools.getAbsolutePath());
        env.tmpDir(plan.ctx.getCacheDir());
        // PATH estavel entre builds: git da IDE primeiro,
        // depois as ferramentas que o build chama pelo
        // nome (java do JDK, binarios nativos baixados,
        // adb do SDK) quando existem, interpretadores
        // host (bash + uname linux-x86_64: script com
        // shebang padrao e deteccao de host do NDK) antes
        // do sistema, sistema por ultimo.
        env.exactPath()
                .pathDir(new File(plan.git, "bin"))
                .pathDirIfExists(new File(plan.jdk, "bin"))
                .pathDirIfExists(NativeBin.binDir(plan.ctx))
                .pathDirIfExists(
                        new File(plan.sdk, "platform-tools"))
                .pathDirIfExists(HostInterpretersInstall
                        .binDir(plan.tools))
                .pathDir(new File("/system/bin"));
        // Raizes de execucao pro shim: ferramenta da IDE
        // chamada pelo nome resolve pelo PATH e executa
        // via linker64 mesmo sob W^X. Especifica antes
        // da geral (tools e toolchain moram em filesDir).
        env.execRoot(plan.tools)
                .execRoot(Toolchain.toolchainDir(plan.ctx))
                .execRoot(plan.ctx.getFilesDir());
        // Git completo como no Android Studio: helpers,
        // templates, bundle CA pro HTTPS e safe.directory
        // (GitSubmodules.applyGitEnv, mesmo do clone de
        // submodulo). Build que chama git de rede ou le
        // repo da fonte nao morre no TLS nem no dono.
        GitSubmodules.applyGitEnv(env, plan.tools,
                plan.git);
        env.env("MALLOC_TAGGED_POINTERS", "0");
        // JAVA_TOOL_OPTIONS chega em toda JVM (cliente,
        // daemon, worker). So VFORK e user.home: o override
        // do aapt2 como -D era ignorado pelo AGP.
        env.env("JAVA_TOOL_OPTIONS",
                "-Djdk.lang.Process.launchMechanism=VFORK"
                        + " -Duser.home=" + plan.tools.getAbsolutePath()
                        + (nativeFixProps.isEmpty() ? ""
                                : " " + nativeFixProps));
        // Shim: exec do java do JDK vira linker64 + java.
        // Mesmo arquivo versionado/sincronizado/atômico do motor
        // nativo — escrever direto no destino aqui truncava o
        // shim que outro processo podia estar carregando.
        try {
            env.shim(Toolchain.execShim(plan.ctx));
        } catch (Exception e) {
            plan.log.onLog("  aviso: shim de exec nao"
                    + " aplicado (" + e.getMessage()
                    + "); daemon/worker pode nao subir");
        }
        // Guest Linux pronto no ambiente: binario estrangeiro
        // glibc/musl que um plugin baixar no build (protoc
        // estatico, ferramenta ld-linux) executa via proot
        // pelo shim, sem excecao por ferramenta. Sem rootfs,
        // estatico roda com root vazio e dinamico pede o
        // Linux da preparacao (aviso nomeado, build segue).
        int guest = GuestExec.configure(env, plan.ctx);
        // Host x86_64 (SDK/NDK/plugin) executa emulado:
        // qemu + sysroot garantidos na preparacao.
        if (X86ExecInstall.x86Ok(plan.tools)) {
            env.qemuX86(X86ExecInstall.qemuBin(plan.tools),
                    X86ExecInstall.sysroot(plan.tools));
        }
        if (guest == GuestExec.EMPTY_ROOT) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_225",
                    "  aviso: Linux nao instalado; binario"
                    + " Linux dinamico pode falhar"
                    + " (preparacao da IDE)"));
        }
        File resolv = new File(plan.tools, "resolv.conf");
        try {
            GradleWorkCopy.writeIfChanged(resolv,
                    "nameserver 1.1.1.1\nnameserver 8.8.8.8\n");
        } catch (Exception e) {
            plan.log.onLog("  aviso: resolv.conf nao"
                    + " gravado (" + e.getMessage() + ")");
        }
        env.env("OPUS_RESOLV", resolv.getAbsolutePath());
        // Inclui as libs do aapt2 ARM: o daemon do AAPT2
        // spawna o binario da native-bin via shim (linker64)
        // e ele precisa das .so vizinhas no caminho.
        // Nome-sombra de lib do sistema fora do caminho:
        // liblzma.so/libz.so do Termux (SONAME versionado)
        // venciam a lib do sistema no LD_LIBRARY_PATH e
        // quebravam dlopen de .so Android (libunwindstack
        // pede liblzma.so do sistema, simbolo Xzs_*).
        // Poda nas duas pastas, instalacao antiga incluida;
        // consumidor Termux pede o SONAME versionado.
        List<String> shadowRemoved = new ArrayList<String>();
        shadowRemoved.addAll(NativeBin.pruneSystemShadowLibs(
                new File(plan.tools, "lib")));
        shadowRemoved.addAll(NativeBin.pruneSystemShadowLibs(
                NativeBin.libDir(plan.ctx)));
        if (!shadowRemoved.isEmpty()) {
            plan.log.onLog(EngineTexts.t("s_tx_eng_11", "  libs-sombra removidas: {0}", shadowRemoved));
        }
        env.exactLibraryPath()
                .libraryPathDir(new File(plan.jdk, "lib"))
                .libraryPathDir(new File(plan.tools, "lib"))
                .libraryPathDir(NativeBin.libDir(plan.ctx));
        // Daemon reaproveitado mantem shim/ambiente de quem o
        // subiu: shim ou guest novos so valem em daemon novo.
        // Marcador com os dois; mudou (ou nao existia, daemon
        // de versao anterior), encerra uma vez. Shim entra
        // pelo nome (hash do conteudo, Toolchain.execShim)
        // + tamanho, nunca mtime: reextrair o mesmo shim
        // (atualizacao da IDE sem shim novo) nao mata o
        // daemon; shim que mudou de verdade muda o nome e
        // reinicia uma vez.
        try {
            File shimFile = env.shimFile();
            String stamp = String.valueOf(env.get("LD_PRELOAD"))
                    + "@" + (shimFile == null ? "-"
                            : shimFile.getName() + ":"
                                    + shimFile.length())
                    + "|" + String.valueOf(
                            env.get("OPUS_GUEST_PROOT"))
                    + "|" + String.valueOf(
                            env.get("OPUS_GUEST_ROOT"))
                    + "|" + String.valueOf(
                            env.get("OPUS_QEMU_X86_64"))
                    + "|" + HostInterpretersInstall
                            .interpretersOk(plan.tools)
                    + "|" + X86ExecInstall.x86Ok(plan.tools);
            File marker = new File(plan.tools,
                    ".daemon-exec-env");
            String last = marker.isFile()
                    ? Files.readText(marker).trim() : "";
            if (!stamp.equals(last)) {
                GradleProcessControl.killDaemons();
                GradleWorkCopy.writeIfChanged(marker, stamp);
                plan.log.onLog(EngineTexts.t("s_tx_eng_226",
                        "  daemon reinicia: ambiente de"
                        + " execucao novo"));
            }
        } catch (Exception ignored) {
            // Sem marcador o daemon pode ser o antigo; o
            // build segue e o erro, se houver, sai nomeado.
        }
        env.applyTo(plan.builder);
        plan.log.onLog(plan.previewLean
                ? "gradle preview enxuto · compileSdk "
                        + plan.compileSdk
                : "gradle " + plan.task + " · compileSdk "
                        + plan.compileSdk);
    }
}
