package opusx.jdk;

import opusx.lang.RuntimeVersion;

/**
 * Substituto do Runtime.version() do JDK, ausente no Android.
 * Reporta Java 17: é o nível que o ECJ integrado suporta bem
 * para compilar os projetos (8/11/17/21 nas configurações).
 */
public final class Runtime {

    private Runtime() {
    }

    public static RuntimeVersion version() {
        return RuntimeVersion.parse("17");
    }
}
