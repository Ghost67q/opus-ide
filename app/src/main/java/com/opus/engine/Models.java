package com.opus.engine;

import java.io.File;

/** Modelos locais da IDE: projeto, arquivo e resultado de build. */
public final class Models {

    private Models() {}

    public static final class ProjectInfo {
        public final File dir;
        public final ProjectConfig config;
        public final boolean external;
        public final int files;
        public final long sizeBytes;
        public final long modifiedAt;

        public ProjectInfo(File dir, ProjectConfig config, boolean external) {
            this.dir = dir;
            this.config = config;
            this.external = external;
            // Estatisticas leves: so fontes/recursos, sem
            // varrer libs/build/cache a cada listagem. Num
            // monorepo Gradle, a base e o subprojeto
            // escolhido, nao o repo inteiro.
            File src = new File(appDir(), "src");
            File base = src.isDirectory() ? src : buildRoot();
            long[] stats = Files.countAndSizeRecursiveSkipping(
                    base, "build");
            this.files = (int) stats[0];
            this.sizeBytes = stats[1];
            this.modifiedAt = dir.lastModified();
        }

        public String folder() {
            return dir.getName();
        }

        /**
         * Raiz de build efetiva: a pasta do projeto, ou a
         * subpasta do subprojeto escolhido num monorepo
         * Gradle (config.gradleRoot). Manifest, icone,
         * tema e compilacao leem daqui, nao da raiz do repo.
         */
        public File buildRoot() {
            return config != null && config.gradle
                    ? config.gradleRootDir(dir) : dir;
        }

        public File appDir() {
            File root = buildRoot();
            if (config != null && config.gradle
                    && config.gradleModule != null
                    && !config.gradleModule.isEmpty()) {
                File module = config.gradleModuleDir(dir);
                if (module.isDirectory()) return module;
            }
            File app = new File(root, "app");
            return app.isDirectory() ? app : root;
        }

        public File srcMain() {
            return new File(appDir(), "src/main");
        }
    }

    public static final class FileEntry {
        public final File file;
        public final String relativePath;
        public final boolean directory;
        public final long size;

        public FileEntry(File file, String relativePath) {
            this.file = file;
            this.relativePath = relativePath;
            this.directory = file.isDirectory();
            this.size = directory ? 0 : file.length();
        }

        public String name() {
            return file.getName();
        }
    }

    public static final class BuildResult {
        public final File apk;
        public final long size;
        public final long durationMs;
        public final String projectName;
        public final String packageName;

        public BuildResult(File apk, long durationMs, String projectName, String packageName) {
            this.apk = apk;
            this.size = apk == null ? 0 : apk.length();
            this.durationMs = durationMs;
            this.projectName = projectName;
            this.packageName = packageName;
        }
    }

    public static String humanSize(long bytes) {
        return Files.humanSize(bytes);
    }
}
