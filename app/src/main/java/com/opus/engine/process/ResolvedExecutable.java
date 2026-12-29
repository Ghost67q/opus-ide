package com.opus.engine.process;

import java.io.File;

/**
 * Resultado da resolucao de um programa: arquivo achado
 * (ou o caminho tentado, quando absoluto/relativo e
 * ausente), tipo e, pra script, o interpretador do #!.
 * Arquivo existente que nao e ELF nem script entra como
 * ELF com formatKnown() false: quem diagnostica nomeia
 * BAD_FORMAT em vez de fingir que nao existe.
 */
public final class ResolvedExecutable {

    public enum Kind { ELF, SCRIPT, SYSTEM, MISSING }

    private final String program;
    private final File file;
    private final Kind kind;
    private final boolean exists;
    private final boolean formatKnown;
    private final int elfClass;
    private final int elfMachine;
    private final int elfType;
    private final String elfInterpreter;
    private final boolean foreignElf;
    private final String interpreter;
    private final String interpreterArg;

    ResolvedExecutable(String program, File file, Kind kind,
            boolean exists, boolean formatKnown, int elfClass,
            int elfMachine, String interpreter,
            String interpreterArg) {
        this(program, file, kind, exists, formatKnown,
                elfClass, elfMachine, interpreter,
                interpreterArg, -1, null, false);
    }

    ResolvedExecutable(String program, File file, Kind kind,
            boolean exists, boolean formatKnown, int elfClass,
            int elfMachine, String interpreter,
            String interpreterArg, int elfType,
            String elfInterpreter, boolean foreignElf) {
        this.program = program;
        this.file = file;
        this.kind = kind;
        this.exists = exists;
        this.formatKnown = formatKnown;
        this.elfClass = elfClass;
        this.elfMachine = elfMachine;
        this.interpreter = interpreter;
        this.interpreterArg = interpreterArg;
        this.elfType = elfType;
        this.elfInterpreter = elfInterpreter;
        this.foreignElf = foreignElf;
    }

    /** Nome como pedido ("git", "./gradlew", "/abs/x"). */
    public String program() {
        return program;
    }

    /** Arquivo resolvido; null se nome solto nao achado. */
    public File file() {
        return file;
    }

    public Kind kind() {
        return kind;
    }

    public boolean exists() {
        return exists;
    }

    /** ELF ou script reconhecido (false = formato estranho). */
    public boolean formatKnown() {
        return formatKnown;
    }

    /** Classe ELF: 1 = 32 bits, 2 = 64 bits, -1 = nao ELF. */
    public int elfClass() {
        return elfClass;
    }

    /** e_machine do ELF (183 aarch64, 40 ARM, 62 x86-64,
     *  3 x86); -1 = nao ELF. */
    public int elfMachine() {
        return elfMachine;
    }

    /** e_type do ELF (2 EXEC, 3 DYN); -1 = nao ELF. */
    public int elfType() {
        return elfType;
    }

    /** PT_INTERP do ELF; null se estatico/nao ELF. */
    public String elfInterpreter() {
        return elfInterpreter;
    }

    /**
     * ELF estrangeiro (glibc/musl): ET_EXEC, PT_INTERP que
     * nao e o linker bionic, ou PIE estatico GNU. Linker64
     * recusa e kernel/seccomp mata; executa via guest
     * (proot) quando configurado.
     */
    public boolean foreignElf() {
        return foreignElf;
    }

    /** Interpretador do #! como escrito; null se nao script. */
    public String interpreter() {
        return interpreter;
    }

    /** Argumento unico do #! (kernel passa um so); ou null. */
    public String interpreterArg() {
        return interpreterArg;
    }

    public boolean readable() {
        return exists && file != null && file.canRead();
    }

    public boolean executable() {
        return exists && file != null && file.canExecute();
    }

    @Override public String toString() {
        return kind + " " + program + " -> " + file;
    }
}
