package com.opus.engine.buildgradler;

import java.io.File;

/**
 * Repositorios de plugin: init script da IDE que
 * preenche o pluginManagement padrao (portal +
 * google + mavenCentral) em toda build -- raiz,
 * composite/included e buildSrc -- que nao declara
 * nenhum repositorio de plugin.
 *
 * Sem isto, build incluida sem pluginManagement no
 * settings dela (ex.: composite-builds/build-logic)
 * resolve plugin so no Gradle Plugin Portal, o
 * padrao do Gradle, mesmo com a raiz declarando o
 * trio: pluginManagement nao herda da build que
 * inclui. Se a consulta ao portal falha ou fica em
 * cache negativo, o plugin "nao existe" mesmo
 * existindo no mavenCentral/google.
 *
 * Quem declara repositorio nao e tocado: a lista do
 * projeto vale como esta, sem duplicar nem injetar
 * repo publico em build de repo privado. A IDE so
 * configura o padrao; quem resolve continua sendo
 * o Gradle.
 */
final class GradlePluginRepos {

    private GradlePluginRepos() {}

    /** Conteudo do init script (Groovy, Gradle 7.3+). */
    static String initScriptContent() {
        return "// Gerado pela Opus IDE: pluginManagement"
                + " padrao p/ build sem repositorio de"
                + " plugin declarado.\n"
                + "settingsEvaluated { settings ->\n"
                + "    if (settings.pluginManagement"
                + ".repositories.isEmpty()) {\n"
                + "        settings.pluginManagement {\n"
                + "            repositories {\n"
                + "                gradlePluginPortal()\n"
                + "                google()\n"
                + "                mavenCentral()\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
    }

    /**
     * Grava o init script em tools/ (fora da copia de
     * trabalho, sobrevive a sync, nao polui o projeto)
     * e devolve o arquivo. Caminho estavel entre
     * builds: trocar o conteudo nao troca o caminho,
     * daemon reaproveitado nao estranha.
     */
    static File writeInitScript(File tools) throws Exception {
        File script = new File(tools,
                "opus-plugin-repos.init.gradle");
        GradleWorkCopy.writeIfChanged(script,
                initScriptContent());
        return script;
    }
}
