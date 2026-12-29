package com.opus.engine.process;

import com.opus.engine.EngineTexts;
import java.io.File;
import java.util.Locale;

/**
 * Diagnostico nomeado de falha de execucao, generico pra
 * qualquer ferramenta externa: causa classificada a partir
 * da resolucao (arquivo, formato, arquitetura, permissao),
 * da excecao do start ou do exit + saida. Texto curto via
 * EngineTexts (chaves s_exec_*), com a causa na frente pra
 * log. Heuristica de saida e conservadora: so nomeia
 * biblioteca ausente em assinatura do linker dinamico.
 */
public final class ExecDiagnostic {

    public enum Cause {
        NOT_FOUND, NOT_EXECUTABLE, NO_ACCESS_DIR, NOEXEC_FS,
        MISSING_LIBRARY, WRONG_ARCH, BAD_FORMAT, MISSING_ENV,
        EXITED, TIMEOUT, UNKNOWN
    }

    private ExecDiagnostic() {}

    /** Preflight: causa estrutural, ou null se nada impede. */
    public static Cause cause(String program,
            ExecEnvironment env, File cwd) {
        if (program == null || program.trim().isEmpty()) {
            return Cause.NOT_FOUND;
        }
        if (program.indexOf('/') < 0 && env != null
                && env.pathValue().isEmpty()) {
            return Cause.MISSING_ENV;
        }
        ResolvedExecutable resolved =
                ExecutableResolver.resolve(program, env, cwd);
        return structuralCause(resolved, env);
    }

    public static Cause cause(String program,
            ExecEnvironment env, File cwd, Throwable error) {
        if (error == null) return cause(program, env, cwd);
        Cause structural = cause(program, env, cwd);
        String message = messageOf(error);
        if (contains(message, "timed out", "timeout")) {
            return Cause.TIMEOUT;
        }
        if (contains(message, "cannot link", "library",
                "cannot locate symbol", "dlopen")) {
            return Cause.MISSING_LIBRARY;
        }
        if (contains(message, "exec format")) {
            return structural == Cause.WRONG_ARCH
                    ? Cause.WRONG_ARCH : Cause.BAD_FORMAT;
        }
        if (contains(message, "permission denied", "eacces",
                "operation not permitted", "eperm")) {
            ResolvedExecutable resolved = ExecutableResolver
                    .resolve(program, env, cwd);
            if (structural == Cause.NO_ACCESS_DIR) {
                return Cause.NO_ACCESS_DIR;
            }
            return resolved.exists()
                    && ProcessCommand.isUnderExecRoot(
                            resolved.file(), env)
                    ? Cause.NOEXEC_FS
                    : Cause.NOT_EXECUTABLE;
        }
        if (contains(message, "no such file", "enoent",
                "not found")) {
            // Arquivo existe mas o exec diz que nao: quem
            // falta e interpretador/biblioteca do ELF.
            return structural == null
                    ? Cause.MISSING_LIBRARY : structural;
        }
        return structural != null ? structural : Cause.UNKNOWN;
    }

    public static Cause cause(String program,
            ExecEnvironment env, File cwd, int exitCode,
            String output) {
        if (exitCode == 0) return null;
        Cause structural = cause(program, env, cwd);
        if (structural != null) return structural;
        String text = output == null ? ""
                : output.toLowerCase(Locale.ROOT);
        if (contains(text, "cannot link executable",
                "library \"", "cannot locate symbol",
                "error while loading shared libraries")) {
            return Cause.MISSING_LIBRARY;
        }
        if (contains(text, "exec format error")) {
            return Cause.BAD_FORMAT;
        }
        if (contains(text, "permission denied")) {
            ResolvedExecutable resolved = ExecutableResolver
                    .resolve(program, env, cwd);
            return ProcessCommand.isUnderExecRoot(
                    resolved.file(), env)
                    ? Cause.NOEXEC_FS
                    : Cause.NOT_EXECUTABLE;
        }
        return Cause.EXITED;
    }

    public static String diagnose(String program,
            ExecEnvironment env, File cwd) {
        return text(program, cause(program, env, cwd), null);
    }

    public static String diagnose(String program,
            ExecEnvironment env, File cwd, Throwable error) {
        Cause cause = cause(program, env, cwd, error);
        String detail = error == null ? null
                : error.getMessage();
        return text(program, cause, detail);
    }

    public static String diagnose(String program,
            ExecEnvironment env, File cwd, int exitCode,
            String output) {
        Cause cause = cause(program, env, cwd, exitCode,
                output);
        return text(program, cause,
                cause == Cause.EXITED
                        ? String.valueOf(exitCode) : null);
    }

    /** Texto nomeado de uma causa ja classificada. */
    public static String text(String program, Cause cause,
            String detail) {
        String name = program == null ? "?" : program;
        if (cause == null) {
            return EngineTexts.t("s_exec_ok",
                    "exec: {0} ok", name);
        }
        String suffix = detail == null || detail.isEmpty()
                ? "" : " (" + detail + ")";
        switch (cause) {
            case NOT_FOUND:
                return named(cause, EngineTexts.t(
                        "s_exec_not_found",
                        "{0} não encontrado", name)) + suffix;
            case NOT_EXECUTABLE:
                return named(cause, EngineTexts.t(
                        "s_exec_not_executable",
                        "{0} sem permissão de execução",
                        name)) + suffix;
            case NO_ACCESS_DIR:
                return named(cause, EngineTexts.t(
                        "s_exec_no_access_dir",
                        "sem acesso à pasta de {0}", name))
                        + suffix;
            case NOEXEC_FS:
                return named(cause, EngineTexts.t(
                        "s_exec_noexec_fs",
                        "{0} em área sem execução direta (W^X)",
                        name)) + suffix;
            case MISSING_LIBRARY:
                return named(cause, EngineTexts.t(
                        "s_exec_missing_library",
                        "biblioteca/interpretador ausente pra {0}",
                        name)) + suffix;
            case WRONG_ARCH:
                return named(cause, EngineTexts.t(
                        "s_exec_wrong_arch",
                        "{0} de outra arquitetura", name))
                        + suffix;
            case BAD_FORMAT:
                return named(cause, EngineTexts.t(
                        "s_exec_bad_format",
                        "{0} não é executável válido", name))
                        + suffix;
            case MISSING_ENV:
                return named(cause, EngineTexts.t(
                        "s_exec_missing_env",
                        "ambiente sem PATH pra achar {0}", name))
                        + suffix;
            case EXITED:
                return named(cause, EngineTexts.t(
                        "s_exec_exited",
                        "{0} saiu com erro", name)) + suffix;
            case TIMEOUT:
                return named(cause, EngineTexts.t(
                        "s_exec_timeout",
                        "{0} excedeu o tempo limite", name))
                        + suffix;
            default:
                return named(cause, EngineTexts.t(
                        "s_exec_unknown",
                        "falha ao executar {0}", name)) + suffix;
        }
    }

    private static String named(Cause cause, String text) {
        return "exec [" + cause.name() + "]: " + text;
    }

    private static Cause structuralCause(
            ResolvedExecutable resolved, ExecEnvironment env) {
        if (!resolved.exists()) {
            return blockedByDirectory(resolved.file())
                    ? Cause.NO_ACCESS_DIR : Cause.NOT_FOUND;
        }
        if (blockedByDirectory(resolved.file())) {
            return Cause.NO_ACCESS_DIR;
        }
        if (resolved.kind() == ResolvedExecutable.Kind.SCRIPT) {
            String interpreter = resolved.interpreter();
            if (interpreter == null || interpreter.isEmpty()) {
                return Cause.BAD_FORMAT;
            }
            String arg = resolved.interpreterArg();
            boolean envProgram = "env".equals(
                    new File(interpreter).getName())
                    && arg != null && !arg.startsWith("-")
                    && arg.indexOf(' ') < 0;
            String needed = envProgram ? arg
                    : new File(interpreter).getName();
            boolean found = new File(interpreter).isFile()
                    || ExecutableResolver.resolve(needed, env,
                            null).exists()
                    || new File("/system/bin", needed).isFile();
            if (!found) return Cause.NOT_FOUND;
            return resolved.readable() ? null
                    : Cause.NOT_EXECUTABLE;
        }
        if (!resolved.formatKnown()) return Cause.BAD_FORMAT;
        if (resolved.elfMachine() > 0
                && !machineCompatible(resolved.elfMachine())) {
            return Cause.WRONG_ARCH;
        }
        if (!resolved.readable()) return Cause.NOT_EXECUTABLE;
        // ELF sob raiz roda via linker64 (le o arquivo, nao
        // exige +x); direto/sistema exige permissao de exec.
        boolean viaLinker = ProcessCommand.isUnderExecRoot(
                resolved.file(), env);
        if (!viaLinker && !resolved.executable()) {
            return Cause.NOT_EXECUTABLE;
        }
        return null;
    }

    /** Ancestral existente sem busca (+x) bloqueia o caminho. */
    private static boolean blockedByDirectory(File file) {
        if (file == null) return false;
        File dir = file.getAbsoluteFile().getParentFile();
        while (dir != null) {
            if (dir.exists()) {
                return !dir.canExecute();
            }
            dir = dir.getParentFile();
        }
        return false;
    }

    private static boolean machineCompatible(int machine) {
        String arch = System.getProperty("os.arch", "")
                .toLowerCase(Locale.ROOT);
        if (arch.contains("aarch64") || arch.contains("arm64")) {
            return machine == 183 || machine == 40;
        }
        if (arch.startsWith("arm")) return machine == 40;
        if (arch.contains("x86_64") || arch.contains("amd64")) {
            return machine == 62 || machine == 3;
        }
        if (arch.contains("x86") || arch.contains("i386")
                || arch.contains("i686")) {
            return machine == 3;
        }
        if (arch.contains("riscv")) return machine == 243;
        return true;
    }

    private static String messageOf(Throwable error) {
        StringBuilder out = new StringBuilder();
        Throwable current = error;
        while (current != null) {
            if (current.getMessage() != null) {
                out.append(current.getMessage()).append(' ');
            }
            out.append(current.getClass().getSimpleName())
                    .append(' ');
            current = current.getCause();
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }

    private static boolean contains(String text,
            String... needles) {
        for (String needle : needles) {
            if (text.contains(needle)) return true;
        }
        return false;
    }
}
