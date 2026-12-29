package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import android.content.Context;
import java.io.File;

/**
 * Copia de trabalho do projeto: caminho, limpeza,
 * criterio de JVM do daemon adaptado so na copia e
 * escrita de gradle.properties preservando o resto
 * (override do aapt2, toolchain local, sem proxy).
 */
final class GradleWorkCopy {

    private GradleWorkCopy() {}

    static File workDir(File tools, File projectDir) {
        return new File(tools, "work/"
                + Integer.toHexString(projectDir
                        .getAbsolutePath().hashCode()));
    }

    /**
     * Limpa a copia de trabalho do Gradle (build/ dos
     * modulos + .gradle do projeto), forcando rebuild
     * completo. Daemon e caches do gradle-home ficam:
     * sao compartilhados e caros de refazer.
     */
    static void cleanWork(Context ctx, File projectDir) {
        File tools = new File(ctx.getFilesDir(), "gradle-tools");
        File work = GradleWorkCopy.workDir(tools, projectDir);
        Files.deleteRecursive(new File(work, ".gradle"));
        Files.deleteRecursive(new File(work, "build"));
        deleteModuleBuilds(work, 0);
    }

    /**
     * Criterio de JVM do daemon (gradle/gradle-daemon-jvm
     * .properties) so na copia de trabalho; a fonte do
     * usuario nao e tocada. O criterio vence JAVA_HOME e
     * org.gradle.java.home: se pede vendor que a IDE nao
     * tem (ex.: JDK 21 JetBrains, o da IDE e Termux) ou
     * versao que ela nao tem, o Gradle tenta baixar o JDK
     * via foojay e morre mascarado no servico nativo
     * SystemInfo, ausente no Android. Versao igual a do
     * JDK escolhido pra este projeto (matriz
     * GradleDetect.chooseJdk, que ja respeitou o criterio
     * quando compativel): mantem a versao e tira
     * vendor/URLs da copia, o daemon sobe no JDK local.
     * Versao diferente: criterio insatisfazivel aqui ou
     * incompativel com o Gradle do projeto; a copia
     * recebe o criterio adaptado estavel
     * (toolchainVersion=<JDK escolhido>, sem vendor),
     * com aviso no log. Apagar fazia o arquivo
     * aparecer/sumir a cada build (sync recopiava da
     * fonte, adaptacao apagava de novo): entrada de
     * configuracao sempre mudada e daemon novo. O
     * sync reconhece a forma adaptada e nao recopia
     * por cima (GradleSyncTree); se a fonte mudar de
     * verdade, a escolha do JDK muda na preparacao e
     * a adaptacao regrava o criterio uma vez. Sem
     * criterio na fonte nao cria: projeto que nao
     * pede daemon JVM continua sem pedir.
     */
    static void adaptDaemonJvmCriteria(File work,
            int jdkVersion, BuildEngine.Listener log) {
        File criteria = new File(work,
                "gradle/gradle-daemon-jvm.properties");
        if (!criteria.isFile()) return;
        try {
            String criteriaText = Files.readText(criteria);
            String version = GradleProperties.value(
                    criteriaText, "toolchainVersion");
            String vendor = GradleProperties.value(
                    criteriaText, "toolchainVendor");
            int wanted = -1;
            try {
                wanted = Integer.parseInt(version);
            } catch (Exception ignored) {}
            if (wanted == jdkVersion
                    && (vendor == null || vendor.isEmpty())) {
                return;
            }
            GradleWorkCopy.writeIfChanged(criteria,
                    "toolchainVersion=" + jdkVersion + "\n");
            if (wanted == jdkVersion) {
                log.onLog(EngineTexts.t("s_tx_eng_42", "  daemon JVM: pede JDK {0} {1}; usando JDK {2} da IDE",
                        wanted, vendor, jdkVersion));
            } else {
                log.onLog(EngineTexts.t("s_tx_eng_43", "  daemon JVM: pede JDK {0}{1}; daemon no JDK {2}",
                        version == null ? "?" : version,
                        vendor == null || vendor.isEmpty()
                                ? "" : " " + vendor,
                        jdkVersion));
            }
        } catch (Exception e) {
            log.onLog(EngineTexts.t("s_tx_eng_44", "  aviso: criterio JVM do daemon nao adaptado ({0})", e.getMessage()));
        }
    }

    /**
     * local.properties da copia gerado da FONTE com
     * sdk.dir, igual ao que o Android Studio grava ao
     * abrir o projeto. ANDROID_HOME ja vai no
     * ambiente, mas script de build que le
     * local.properties direto (padrao comum pra
     * sdk.dir/ndk.dir) achava arquivo ausente e
     * divergia do Studio. Outras chaves do usuario
     * da fonte ficam (ndk.dir e afins); so sdk.dir e
     * nosso. Gerar da fonte (e nao da copia) e o que
     * torna o conteudo deterministico: o sync nao
     * copia mais o da raiz (IDE-managed), edicao do
     * usuario na fonte propaga na build seguinte e
     * build sem mudanca nao reescreve (writeIfChanged,
     * mtime estavel). Fonte intacta.
     */
    static void writeLocalProperties(File sourceRoot,
            File work, File sdk) throws Exception {
        File props = new File(work, "local.properties");
        File source = new File(sourceRoot,
                "local.properties");
        String existing = source.isFile()
                ? Files.readText(source) : "";
        StringBuilder out = new StringBuilder();
        for (String line : GradleProperties
                .logicalLines(existing)) {
            if ("sdk.dir".equals(
                    GradleProperties.keyOf(line))) {
                continue;
            }
            if (!line.trim().isEmpty()) {
                out.append(line).append("\n");
            }
        }
        String path = sdk.getAbsolutePath()
                .replace("\\", "\\\\")
                .replace(":", "\\:");
        out.append("sdk.dir=").append(path).append("\n");
        writeIfChanged(props, out.toString());
    }

    /** Escreve so se o conteudo mudou (mtime estavel). */
    static void writeIfChanged(File file, String text)
            throws Exception {
        if (file.isFile()
                && text.equals(Files.readText(file))) {
            return;
        }
        if (file.getParentFile() != null) {
            file.getParentFile().mkdirs();
        }
        Files.writeText(file, text);
    }

    /**
     * Grava a linha do override preservando o resto do
     * gradle.properties existente (gradle-home;
     * stripProxy=false acrescenta daemon/cache/
     * idletimeout nossos). A copia de trabalho nao usa
     * esta forma: nasce da fonte em
     * writeWorkGradleProperties. Reescrever identico a
     * cada build mudava o mtime de um
     * arquivo que e entrada da configuracao: o daemon
     * rechecava/reconfigurava a toa. So grava se mudou.
     */
    static void writeOverride(File props, String prop,
            boolean stripProxy) throws Exception {
        String existing = props.isFile()
                ? Files.readText(props) : "";
        GradleWorkCopy.writeIfChanged(props,
                overrideContent(existing, prop, !stripProxy));
    }

    /**
     * Conteudo deterministico do gradle.properties
     * com o override da IDE por cima do texto base:
     * propriedades do usuario preservadas, override
     * aapt2/toolchain antigo e proxy fora, prop novo
     * ao fim. gradleHome=true acrescenta as linhas
     * nossas do gradle-home (daemon/cache/idletimeout);
     * na copia de trabalho elas nao entram (o projeto
     * decide, o home ja ligou). Funcao pura do texto
     * base: mesma fonte + mesmo override = mesmo
     * conteudo, build apos build.
     */
    static String overrideContent(String existing,
            String prop, boolean gradleHome) {
        StringBuilder clean = new StringBuilder();
        // Linha logica: propriedade multilinha sai ou
        // fica inteira, sem continuacao orfa na copia.
        for (String line : GradleProperties
                .logicalLines(existing)) {
            String key = GradleProperties.keyOf(line);
            if (line.contains("aapt2FromMavenOverride")) continue;
            if (key.startsWith(
                    "org.gradle.java.installations.")) continue;
            if (gradleHome && (key.equals("org.gradle.daemon")
                    || key.equals("org.gradle.vfs.watch")
                    || key.equals("org.gradle.caching")
                    || key.equals(
                            "org.gradle.daemon.idletimeout"))) {
                continue;
            }
            // Proxy sempre fora, copia e gradle-home:
            // versao antiga gravava systemProp.*.proxy*
            // no gradle-home e ele sobrevivia a todas as
            // atualizacoes (rede direta, sem proxy, e a
            // decisao vigente; proxy morto no home vira
            // plugin "nao encontrado" sem causa visivel).
            if (line.contains("proxyHost")
                    || line.contains("proxyPort")) continue;
            if (!line.trim().isEmpty()) {
                clean.append(line).append("\n");
            }
        }
        clean.append(prop);
        if (gradleHome) {
            // gradle-home (nosso): daemon sempre reutilizado
            // e build cache local. Sem vfs.watch: o ambiente
            // do app nao suporta ("Watching the file system
            // is not supported") e era so ruido no log.
            // Idle timeout longo (12h): o padrao de 3h
            // matava o daemon entre builds do mesmo dia e
            // a build seguinte pagava daemon frio sem
            // nada ter mudado. Projeto pode desligar no
            // gradle.properties dele (precedencia maior) e
            // flag do usuario (--no-daemon/--no-build-cache)
            // tambem vence.
            clean.append("org.gradle.daemon=true\n");
            clean.append("org.gradle.caching=true\n");
            clean.append("org.gradle.daemon.idletimeout"
                    + "=43200000\n");
        }
        return clean.toString();
    }

    /**
     * gradle.properties da copia gerado da FONTE numa
     * escrita so: propriedades do usuario da fonte,
     * override aapt2/toolchain e jvmargs efetivo por
     * cima, proxy fora. Antes o sync recopiava o da
     * raiz (tamanho/mtime diferiam do gerado) e o
     * comando reescrevia por cima: conteudo final
     * igual, mtime novo a cada build, entrada de
     * configuracao sempre "mudada" e daemon
     * reconfigurando. Agora o sync nao copia o da
     * raiz (IDE-managed) e esta geracao deterministica
     * com writeIfChanged so grava quando a fonte, o
     * override ou o jvmargs mudam de verdade. Edicao
     * do usuario na fonte propaga na build seguinte;
     * a fonte nao e tocada.
     */
    static void writeWorkGradleProperties(File sourceRoot,
            File work, String prop, String jvmArgsLine)
            throws Exception {
        File source = new File(sourceRoot,
                "gradle.properties");
        String base = source.isFile()
                ? Files.readText(source) : "";
        String content = replacePropertyContent(
                overrideContent(base, prop, false),
                jvmArgsLine);
        GradleWorkCopy.writeIfChanged(
                new File(work, "gradle.properties"), content);
    }

    /**
     * Rede de seguranca da preparacao: se a copia
     * ainda nao tem gradle.properties e a fonte tem,
     * copia a base da fonte uma vez. O comando gera
     * a forma final da fonte (writeWorkGradleProperties);
     * se essa geracao falhar, a copia ao menos tem as
     * propriedades do usuario, como tinha quando o
     * sync copiava a raiz. Existindo, nao toca:
     * tocar aqui e o comando gerar depois era o
     * churn de mtime a cada build.
     */
    static void ensureWorkGradleProperties(
            File sourceRoot, File work) throws Exception {
        File target = new File(work, "gradle.properties");
        File source = new File(sourceRoot,
                "gradle.properties");
        if (!target.isFile() && source.isFile()) {
            Files.copy(source, target);
        }
    }

    /**
     * build/ de cada modulo, tambem aninhado (:a:b): so
     * desce em pasta com build.gradle(.kts) proprio ou
     * nos primeiros niveis, e nunca entra em build/ nem
     * .gradle. Pasta chamada build sem modulo ao redor
     * (asset do usuario) nao e apagada.
     */
    private static void deleteModuleBuilds(File dir,
            int depth) {
        File[] children = dir.listFiles();
        if (children == null || depth > 6) return;
        for (File child : children) {
            if (!child.isDirectory()) continue;
            String name = child.getName();
            if (name.equals("build")
                    || name.equals(".gradle")
                    || name.equals(".git")) {
                continue;
            }
            boolean module = new File(child,
                    "build.gradle").isFile()
                    || new File(child,
                            "build.gradle.kts").isFile();
            if (module) {
                Files.deleteRecursive(
                        new File(child, "build"));
            }
            if (module || depth < 2) {
                deleteModuleBuilds(child, depth + 1);
            }
        }
    }

    /**
     * Troca uma propriedade chave=valor preservando o
     * resto. A antiga sai como linha logica inteira:
     * jvmargs multilinha nao deixa as continuacoes
     * orfas na copia de trabalho.
     */
    static void replacePropertyLine(File props,
            String line) throws Exception {
        String existing = props.isFile()
                ? Files.readText(props) : "";
        GradleWorkCopy.writeIfChanged(props,
                replacePropertyContent(existing, line));
    }

    /** Texto com a propriedade trocada, resto intacto. */
    static String replacePropertyContent(String existing,
            String line) {
        String key = GradleProperties.keyOf(line);
        StringBuilder out = new StringBuilder();
        for (String old : GradleProperties
                .logicalLines(existing)) {
            if (!key.isEmpty()
                    && key.equals(
                            GradleProperties.keyOf(old))) {
                continue;
            }
            if (!old.trim().isEmpty()) {
                out.append(old).append("\n");
            }
        }
        out.append(line).append("\n");
        return out.toString();
    }
}
