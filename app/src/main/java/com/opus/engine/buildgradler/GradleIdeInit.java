package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.KeyStore;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;

/**
 * Init script da IDE com o que o usuario configurou
 * nas Configuracoes de build e vale pros dois motores:
 * ABIs do APK Gradle e assinatura com a keystore
 * configurada (signMode custom, a mesma do motor
 * nativo). Sem selecao de ABI e sem keystore custom,
 * nada e aplicado: padrao do projeto intacto (debug
 * assinado pelo AGP com a debug.keystore garantida na
 * preparacao, release unsigned assinado pos-build).
 *
 * Nada edita build file do projeto: propriedade no
 * comando + init script em tools/. Senha nunca vai na
 * linha de comando nem no log: vai num arquivo de
 * propriedades privado em tools/, apagado ao fim do
 * build (GradleBuild), que o init script le.
 */
final class GradleIdeInit {

    private GradleIdeInit() {}

    static boolean customSigning(ProjectConfig cfg) {
        return "custom".equals(cfg.signMode)
                && cfg.keystorePath != null
                && !cfg.keystorePath.trim().isEmpty();
    }

    static boolean active(ProjectConfig cfg) {
        return !cfg.gradleAbiList().isEmpty()
                || customSigning(cfg);
    }

    /**
     * Aplica no comando; devolve o arquivo de
     * propriedades de assinatura pra apagar no fim,
     * ou null sem assinatura custom.
     */
    static File apply(GradleBuildPlan plan,
            List<String> command) throws Exception {
        ProjectConfig cfg = plan.project.config;
        if (!active(cfg)) return null;
        File script = new File(plan.tools,
                "opus-ide.init.gradle");
        GradleWorkCopy.writeIfChanged(script,
                initScriptContent());
        command.add("--init-script");
        command.add(script.getAbsolutePath());
        List<String> abis = cfg.gradleAbiList();
        if (!abis.isEmpty()) {
            StringBuilder joined = new StringBuilder();
            for (String abi : abis) {
                if (joined.length() > 0) joined.append(',');
                joined.append(abi);
            }
            command.add("-PopusAbis=" + joined);
            plan.log.onLog(EngineTexts.t("s_tx_eng_257",
                    "  ABIs do APK: {0}", joined.toString()));
        }
        if (!customSigning(cfg)) return null;
        File propsFile = writeSigningProps(plan, cfg);
        command.add("-PopusSignProps="
                + propsFile.getAbsolutePath());
        plan.log.onLog(EngineTexts.t("s_tx_eng_255",
                "  assinando com a keystore configurada"));
        return propsFile;
    }

    /**
     * Valida a keystore configurada antes do build
     * (arquivo, senha, alias -- mesmo criterio do
     * SignStage do motor nativo) e grava as
     * propriedades que o init script le. Erro nomeado
     * aqui, nao criptico do AGP no meio do build.
     */
    private static File writeSigningProps(
            GradleBuildPlan plan, ProjectConfig cfg)
            throws Exception {
        File keystore = new File(cfg.keystorePath.trim());
        if (!keystore.isFile()) {
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_256",
                    "Keystore de assinatura nao encontrada: {0}",
                    keystore.getAbsolutePath()));
        }
        String projectKey = String.valueOf(
                plan.project.dir.getAbsolutePath().hashCode());
        String storePassword = Prefs.signStorePassword(
                plan.ctx, projectKey);
        String keyPassword = Prefs.signKeyPassword(
                plan.ctx, projectKey);
        if (keyPassword.isEmpty()) keyPassword = storePassword;
        String alias = cfg.keyAlias != null
                && !cfg.keyAlias.trim().isEmpty()
                ? cfg.keyAlias.trim() : null;
        try {
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            InputStream in = new FileInputStream(keystore);
            try {
                keyStore.load(in, storePassword.toCharArray());
            } finally {
                in.close();
            }
            if (alias == null) {
                Enumeration<String> aliases = keyStore.aliases();
                while (aliases.hasMoreElements()) {
                    String candidate = aliases.nextElement();
                    if (keyStore.isKeyEntry(candidate)) {
                        alias = candidate;
                        break;
                    }
                }
            }
            if (alias == null || keyStore.getKey(alias,
                    keyPassword.toCharArray()) == null) {
                throw new IllegalStateException(EngineTexts.t(
                        "s_tx_eng_258",
                        "Keystore de assinatura sem chave utilizavel: {0}",
                        keystore.getAbsolutePath()));
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_259",
                    "Keystore de assinatura nao abriu ({0}); confira a senha nas Configuracoes de build",
                    String.valueOf(e.getMessage())));
        }
        Properties props = new Properties();
        props.setProperty("storeFile",
                keystore.getAbsolutePath());
        props.setProperty("storePassword", storePassword);
        props.setProperty("keyAlias", alias);
        props.setProperty("keyPassword", keyPassword);
        File propsFile = new File(plan.tools,
                "opus-sign-" + projectKey + ".properties");
        OutputStream out = new FileOutputStream(propsFile);
        try {
            props.store(out, "Opus IDE");
        } finally {
            out.close();
        }
        return propsFile;
    }

    /** Conteudo do init script (Groovy, Gradle 7.3+). */
    static String initScriptContent() {
        return "// Gerado pela Opus IDE: ABIs e assinatura\n"
                + "// configuradas nas Configuracoes de build.\n"
                + "def opusAbis = gradle.startParameter"
                + ".projectProperties['opusAbis']\n"
                + "def opusSignProps = gradle.startParameter"
                + ".projectProperties['opusSignProps']\n"
                // Roda em afterEvaluate registrado antes da
                // avaliacao do projeto (allprojects do init
                // script), ou seja depois do build script
                // configurar splits/abiFilters e antes do
                // afterEvaluate do AGP criar as variantes.
                // Com splits.abi do projeto, so splits muda:
                // abiFilters + splits e conflito no AGP.
                + "def opusApplyAbis = { project ->\n"
                + "    if (!opusAbis) return\n"
                + "    def abis = opusAbis.split(',')"
                + ".collect { it.trim() }.findAll { it }\n"
                + "    def android = project.extensions"
                + ".findByName('android')\n"
                + "    if (android == null) return\n"
                + "    def splitsAbi = null\n"
                + "    def splitsOn = false\n"
                + "    try {\n"
                + "        if (android.hasProperty('splits')) {\n"
                + "            splitsAbi = android.splits.abi\n"
                + "            splitsOn = splitsAbi != null"
                + " && splitsAbi.enable\n"
                + "        }\n"
                + "    } catch (ignored) { splitsOn = false }\n"
                + "    if (splitsOn) {\n"
                + "        splitsAbi.reset()\n"
                + "        splitsAbi.include(*abis)\n"
                + "        try { splitsAbi.universalApk = false }"
                + " catch (ignored) {}\n"
                + "        android.defaultConfig.ndk"
                + ".abiFilters.clear()\n"
                + "    } else {\n"
                + "        android.defaultConfig.ndk"
                + ".abiFilters.clear()\n"
                + "        android.defaultConfig.ndk"
                + ".abiFilters.addAll(abis)\n"
                + "    }\n"
                + "}\n"
                + "gradle.allprojects { project ->\n"
                + "    project.afterEvaluate {\n"
                + "        if (project.plugins.hasPlugin("
                + "'com.android.application')"
                + " || project.plugins.hasPlugin("
                + "'com.android.dynamic-feature')) {\n"
                + "            opusApplyAbis(project)\n"
                + "            if (opusSignProps) {\n"
                + "                def props = new Properties()\n"
                + "                new File(opusSignProps)"
                + ".withInputStream { props.load(it) }\n"
                + "                def android = project.extensions"
                + ".getByName('android')\n"
                + "                def sc = android.signingConfigs"
                + ".maybeCreate('opusIde')\n"
                + "                sc.storeFile = project.file("
                + "props.getProperty('storeFile'))\n"
                + "                sc.storePassword = props"
                + ".getProperty('storePassword')\n"
                + "                sc.keyAlias = props"
                + ".getProperty('keyAlias')\n"
                + "                sc.keyPassword = props"
                + ".getProperty('keyPassword')\n"
                + "                android.buildTypes"
                + ".getByName('debug').signingConfig = sc\n"
                + "                android.buildTypes"
                + ".getByName('release').signingConfig = sc\n"
                + "            }\n"
                + "        } else if (project.plugins"
                + ".hasPlugin('com.android.library')) {\n"
                + "            opusApplyAbis(project)\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
    }
}
