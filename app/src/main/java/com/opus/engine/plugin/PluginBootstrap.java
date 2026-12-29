package com.opus.engine.plugin;

/**
 * Bootstrap JS embutido (engine nao tem assets): gravado
 * na home do guest e executado pelo qjs antes do main
 * do plugin. Expoe opus.* sincrono; ver docs/PLUGINS.md.
 * O JS gerado e a concatenacao, nesta ordem, de
 * transporte + API + runtime.
 */
final class PluginBootstrap {

    private PluginBootstrap() {}

    static String source() {
        StringBuilder sb = new StringBuilder(17041);
        PluginBootstrapTransport.append(sb);
        PluginBootstrapApi.append(sb);
        PluginBootstrapRuntime.append(sb);
        return sb.toString();
    }
}
