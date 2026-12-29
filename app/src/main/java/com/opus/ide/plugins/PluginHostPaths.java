package com.opus.ide.plugins;

import com.opus.engine.Models;
import com.opus.engine.plugin.PluginPaths;

import org.json.JSONObject;

import java.io.File;

/**
 * Resolucao de caminho do plugin confinada a pasta do
 * projeto atual e protecao de escrita da raiz,
 * config.json e .opus/. Unico lugar que decide onde um
 * caminho de plugin pode apontar.
 */
final class PluginHostPaths {

    private final PluginHostSupport support;

    PluginHostPaths(PluginHostSupport support) {
        this.support = support;
    }

    /**
     * Resolve o caminho do plugin dentro do projeto com
     * PluginPaths.canonicalInside (canonico pos-symlink):
     * "..", absoluto fora e symlink pra fora sao erro.
     * Absoluto dentro do projeto e aceito (relativizado
     * antes), como o host antigo aceitava.
     */
    File resolveInProject(JSONObject p)
            throws Exception {
        return resolvePath(p.optString("path", ""));
    }

    File resolvePath(String rawPath)
            throws Exception {
        Models.ProjectInfo project = support.requireProject();
        String path = rawPath == null ? "" : rawPath.trim();
        File root = project.dir.getCanonicalFile();
        String rel = path;
        if (path.startsWith("/")) {
            File absolute = new File(path)
                    .getCanonicalFile();
            String rootPath = root.getPath();
            if (absolute.getPath().equals(rootPath)) {
                rel = ".";
            } else if (absolute.getPath().startsWith(
                    rootPath + File.separator)) {
                rel = absolute.getPath().substring(
                        rootPath.length() + 1);
            } else {
                throw new Exception(
                        "caminho fora do projeto: " + path);
            }
        }
        File target = PluginPaths.canonicalInside(root, rel);
        if (target == null) {
            throw new Exception(
                    "caminho fora do projeto: " + path);
        }
        return target;
    }

    String relativePath(File target) throws Exception {
        File root = support.requireProject().dir.getCanonicalFile();
        String rootPath = root.getPath();
        String targetPath = target.getCanonicalPath();
        if (targetPath.equals(rootPath)) return ".";
        return targetPath.substring(rootPath.length() + 1)
                .replace(File.separatorChar, '/');
    }

    /** Raiz, config.json e .opus/ nao se escreve/apaga. */
    void requireWritable(File target, String path)
            throws Exception {
        String rel = relativePath(target);
        if (rel.equals(".")) {
            throw new Exception(
                    "a raiz do projeto e protegida");
        }
        if (rel.equals("config.json")) {
            throw new Exception("config.json e protegido:"
                    + " use project.config.set");
        }
        if (rel.equals(".opus")
                || rel.startsWith(".opus/")) {
            throw new Exception(
                    ".opus/ e interno da IDE e protegido");
        }
        if (path == null) return;
    }
}
