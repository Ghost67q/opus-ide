package com.opus.engine;

import android.content.Context;
import com.opus.engine.process.ExecEnvironment;
import com.opus.engine.process.ExternalProcess;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Submodulo git vazio: clone por zip (GitHub) traz a
 * pasta do submodulo sem conteudo, e projeto que compila
 * fonte de dentro dele (composite build apontando
 * srcDirs pro submodulo) gera jar vazio e o javac morre
 * longe da causa ("package ... does not exist").
 * A recuperacao e generica: le o .gitmodules, e pra cada
 * caminho declarado vazio/ausente busca o conteudo com o
 * git da IDE (clone raso, recursivo), na fonte do
 * projeto -- e o conteudo que o repo declara, igual ao
 * "git submodule update --init". Sem .git local nao ha
 * commit fixado pra respeitar: branch declarado no
 * .gitmodules quando houver, senao o padrao do remoto.
 * Quem ja tem conteudo nao e tocado.
 */
public final class GitSubmodules {

    private GitSubmodules() {}

    /** Entrada do .gitmodules. */
    public static final class Entry {
        public String path = "";
        public String url = "";
        public String branch = "";
    }

    /** Le o .gitmodules da raiz; vazio se nao houver. */
    public static List<Entry> parse(File root) {
        List<Entry> entries = new ArrayList<Entry>();
        File file = new File(root, ".gitmodules");
        if (!file.isFile()) return entries;
        try {
            Entry current = null;
            String[] lines = Files.readText(file)
                    .split("\n");
            for (String raw : lines) {
                String line = raw.trim();
                if (line.startsWith("[submodule")) {
                    current = new Entry();
                    entries.add(current);
                    continue;
                }
                if (current == null) continue;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String key = line.substring(0, eq).trim();
                String value = line.substring(eq + 1).trim();
                if (key.equals("path")) {
                    current.path = value;
                } else if (key.equals("url")) {
                    current.url = value;
                } else if (key.equals("branch")) {
                    current.branch = value;
                }
            }
        } catch (Exception ignored) {
            // .gitmodules ilegivel: build segue e o erro
            // do compilador continua visivel no log.
        }
        List<Entry> valid = new ArrayList<Entry>();
        for (Entry entry : entries) {
            if (!entry.path.isEmpty()
                    && !entry.url.isEmpty()) {
                valid.add(entry);
            }
        }
        return valid;
    }

    /** Pasta ausente ou sem nenhum conteudo. */
    public static boolean isEmpty(File dir) {
        if (!dir.isDirectory()) return !dir.exists();
        String[] children = dir.list();
        return children == null || children.length == 0;
    }

    /**
     * Busca submodulos vazios declarados no .gitmodules
     * de root (e dos buscados, ate 3 niveis) com o git
     * da IDE. Falha vira aviso nomeado e o build segue:
     * o erro real continua aparecendo, sem esconder.
     */
    public static void fetchMissing(Context ctx, File tools,
            File git, File root, BuildEngine.Listener log) {
        fetchMissing(ctx, tools, git, root, log, 0);
    }

    private static void fetchMissing(Context ctx, File tools,
            File git, File root, BuildEngine.Listener log,
            int depth) {
        if (depth > 3 || root == null) return;
        for (Entry entry : parse(root)) {
            File target = targetInside(root, entry.path);
            if (target == null || !isEmpty(target)) {
                continue;
            }
            String url = resolveUrl(entry.url);
            if (url == null) {
                log.onLog(EngineTexts.t("s_tx_eng_220",
                        "  aviso: submodulo {0} sem URL"
                                + " utilizavel ({1})",
                        entry.path, entry.url));
                continue;
            }
            if (clone(ctx, tools, git, root, target,
                    url, entry, log)) {
                fetchMissing(ctx, tools, git, target,
                        log, depth + 1);
            }
        }
    }

    /** Caminho do submodulo confinado a raiz. */
    public static File targetInside(File root, String path) {
        try {
            File target = new File(root, path)
                    .getCanonicalFile();
            String base = root.getCanonicalPath();
            if (!target.getPath().startsWith(
                    base + File.separator)) {
                return null;
            }
            return target;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * URL utilizavel sem origem conhecida: esquema de
     * rede comum ou scp-like. Relativa (../) depende do
     * remoto do repo pai, que o clone por zip nao guarda;
     * ext::/file: fora, sem executar comando do repo.
     */
    static String resolveUrl(String url) {
        String value = url == null ? "" : url.trim();
        if (value.startsWith("https://")
                || value.startsWith("http://")
                || value.startsWith("git://")
                || value.startsWith("ssh://")) {
            return value;
        }
        int colon = value.indexOf(':');
        int at = value.indexOf('@');
        if (at > 0 && colon > at
                && !value.contains(" ")) {
            return value;
        }
        return null;
    }

    private static boolean clone(Context ctx, File tools,
            File git, File root, File target, String url,
            Entry entry, BuildEngine.Listener log) {
        File parent = target.getParentFile();
        File tmp = new File(parent,
                ".opus-submodule-"
                        + target.getName() + "-tmp");
        try {
            Files.deleteRecursive(tmp);
            if (parent != null) parent.mkdirs();
            List<String> args = new ArrayList<String>();
            args.add("clone");
            args.add("--depth");
            args.add("1");
            args.add("--recurse-submodules");
            args.add("--shallow-submodules");
            if (!entry.branch.isEmpty()
                    && !entry.branch.equals(".")) {
                args.add("--branch");
                args.add(entry.branch);
            }
            args.add(url);
            args.add(tmp.getAbsolutePath());
            ExternalProcess.Result result =
                    ExternalProcess.builder()
                            .program(new File(git,
                                    "bin/git")
                                    .getAbsolutePath())
                            .args(args)
                            .environment(environment(
                                    ctx, tools, git))
                            .cwd(root)
                            .timeoutMs(10 * 60 * 1000L)
                            .redirectErrorStream(true)
                            .run();
            if (!result.success() || isEmpty(tmp)) {
                log.onLog(EngineTexts.t("s_tx_eng_219",
                        "  aviso: submodulo {0} nao buscado"
                                + " ({1})",
                        entry.path, lastLine(result)));
                Files.deleteRecursive(tmp);
                return false;
            }
            // .git do clone raso nao entra na fonte: o
            // projeto segue sem repo, como veio do zip, e
            // a sincronizacao nao copia .git aninhado.
            Files.deleteRecursive(new File(tmp, ".git"));
            Files.deleteRecursive(target);
            if (!tmp.renameTo(target)) {
                throw new IllegalStateException(
                        "rename " + tmp + " -> " + target);
            }
            log.onLog(EngineTexts.t("s_tx_eng_218",
                    "  submodulo buscado: {0}",
                    entry.path));
            return true;
        } catch (Exception e) {
            log.onLog(EngineTexts.t("s_tx_eng_219",
                    "  aviso: submodulo {0} nao buscado"
                            + " ({1})",
                    entry.path, e.getMessage()));
            Files.deleteRecursive(tmp);
            return false;
        }
    }

    private static String lastLine(
            ExternalProcess.Result result) {
        String output = result == null
                ? "" : result.output();
        String[] lines = output.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (!line.isEmpty()) {
                return line.length() > 160
                        ? line.substring(0, 160) : line;
            }
        }
        return result == null ? "sem saida"
                : "exit " + result.exitCode();
    }

    /**
     * Ambiente git completo, igual ao que o sistema
     * daria no Android Studio: helpers/templates dentro
     * da IDE, bundle CA proprio pro HTTPS (o caminho
     * compilado aponta pro prefixo do Termux, ilegivel
     * de outro uid -- clone de submodulo morria no TLS),
     * sem config de sistema vazando, sem prompt de
     * credencial e safe.directory aberto (aparelho de
     * um usuario so; fonte em storage compartilhado tem
     * dono diferente e o git recusaria o repo).
     * Vale pro daemon e pro clone de submodulo.
     */
    public static void applyGitEnv(ExecEnvironment env,
            File tools, File git) {
        env.env("GIT_EXEC_PATH",
                new File(git, "libexec/git-core")
                        .getAbsolutePath());
        env.env("GIT_TEMPLATE_DIR",
                new File(git, "share/git-core/templates")
                        .getAbsolutePath());
        env.env("GIT_CONFIG_NOSYSTEM", "1");
        env.env("GIT_TERMINAL_PROMPT", "0");
        env.env("GIT_CONFIG_COUNT", "1");
        env.env("GIT_CONFIG_KEY_0", "safe.directory");
        env.env("GIT_CONFIG_VALUE_0", "*");
        File cert = new File(git, "etc/tls/cert.pem");
        if (cert.isFile()) {
            String path = cert.getAbsolutePath();
            env.env("GIT_SSL_CAINFO", path);
            env.env("SSL_CERT_FILE", path);
            env.env("CURL_CA_BUNDLE", path);
        }
        File opensslConf = new File(git,
                "etc/tls/openssl.cnf");
        if (opensslConf.isFile()) {
            env.env("OPENSSL_CONF",
                    opensslConf.getAbsolutePath());
        }
    }

    /** Mesmo ambiente git do daemon (GradleEnvironment). */
    private static ExecEnvironment environment(
            Context ctx, File tools, File git) {
        ExecEnvironment env = ExecEnvironment.inherited();
        String[] inherited = {"http_proxy", "https_proxy",
                "all_proxy", "HTTP_PROXY", "HTTPS_PROXY",
                "ALL_PROXY"};
        for (String name : inherited) {
            env.remove(name);
        }
        env.home(tools);
        env.tmpDir(ctx.getCacheDir());
        env.exactPath()
                .pathDir(new File(git, "bin"))
                .pathDir(new File("/system/bin"));
        env.execRoot(tools)
                .execRoot(Toolchain.toolchainDir(ctx))
                .execRoot(ctx.getFilesDir());
        applyGitEnv(env, tools, git);
        env.env("MALLOC_TAGGED_POINTERS", "0");
        env.exactLibraryPath()
                .libraryPathDir(new File(tools, "lib"));
        try {
            env.shim(Toolchain.execShim(ctx));
        } catch (Exception ignored) {
            // Sem shim o exec direto pode bater no W^X;
            // o erro sai nomeado no aviso do submodulo.
        }
        File resolv = new File(tools, "resolv.conf");
        if (resolv.isFile()) {
            env.env("OPUS_RESOLV",
                    resolv.getAbsolutePath());
        }
        // Hook/ferramenta estrangeira glibc/musl chamada
        // pelo git executa via guest/proot.
        com.opus.engine.linux.GuestExec.configure(env, ctx);
        return env;
    }
}
