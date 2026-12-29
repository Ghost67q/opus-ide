package com.opus.engine.linux;

/**
 * Distro pinada do Console Linux: Debian trixie-slim arm64,
 * rootfs oficial do projeto docker-debian (debuerreotype),
 * commit fixo. URL, tamanho e sha256 sao constantes: download
 * so e aceito se os tres conferirem, e rootfs novo so entra
 * trocando estas constantes numa rodada propria (nunca
 * "latest" silencioso).
 */
public final class LinuxDistro {

    public static final String ID = "debian-trixie-slim-arm64";
    public static final String NAME = "Debian trixie (slim)";
    public static final String ARCH = "arm64";
    public static final String RELEASE = "trixie";

    public static final String ROOTFS_URL =
            "https://raw.githubusercontent.com/debuerreotype/"
            + "docker-debian-artifacts/"
            + "c6456e3451089a15330de6fa33c75d47fa1ef247"
            + "/trixie/slim/oci/blobs/rootfs.tar.gz";
    public static final long ROOTFS_SIZE = 30284291L;
    public static final String ROOTFS_SHA256 =
            "9ecb652be573c707bd41b8b97f2597c2edd52a5ca421b966f5c8fc8a118ba6ed";

    /**
     * Estimativa do rootfs extraido (o tar.gz tem ~29 MB; o
     * slim extraido mediu 109 MB em disco (101 MB de
     * arquivos, 3268 entradas) e as listas do apt apos o
     * update somam ~21 MB so com main (medido no
     * aparelho); com contrib/non-free passa disso. Usado so na
     * checagem de espaco antes de baixar/extrair, com folga
     * pro cache do apt; nao e promessa de tamanho exato.
     */
    public static final long ESTIMATED_INSTALLED_BYTES =
            230L * 1024 * 1024;

    /** Espaco livre pedido numa instalacao do zero. */
    public static final long REQUIRED_FREE_BYTES =
            ROOTFS_SIZE + ESTIMATED_INSTALLED_BYTES;

    private LinuxDistro() {}

    /** Conteudo do marcador gravado apos instalacao completa. */
    public static String markerContent(long installedAtMs) {
        return "id=" + ID + "\n"
                + "name=" + NAME + "\n"
                + "arch=" + ARCH + "\n"
                + "release=" + RELEASE + "\n"
                + "rootfsSize=" + ROOTFS_SIZE + "\n"
                + "rootfsSha256=" + ROOTFS_SHA256 + "\n"
                + "installedAtMs=" + installedAtMs + "\n";
    }
}
