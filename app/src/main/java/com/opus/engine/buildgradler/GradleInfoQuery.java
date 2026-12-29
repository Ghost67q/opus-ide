package com.opus.engine.buildgradler;

import java.io.File;
import java.util.ArrayList;
import com.opus.engine.Files;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Leitura declarada do projeto Gradle (gradle_info e
 * dependencias declaradas): nada resolve nem baixa.
 */
final class GradleInfoQuery {

    private GradleInfoQuery() {}

    /**
     * Reads wrapper/AGP/compileSdk/JDK facts from the build
     * files under buildRoot (monorepo subproject root).
     * Declared values only; nothing is resolved or downloaded.
     */
    static GradleEngine.Info gradleInfo(File buildRoot) {
        GradleEngine.Info info = new GradleEngine.Info();
        info.gradleProject = isGradleProject(buildRoot);
        info.wrapperVersion = GradleDetect.wrapperVersion(buildRoot);
        info.agpVersion = GradleDetect.agpVersion(buildRoot);
        info.compileSdk = GradleDetect.compileSdk(buildRoot);
        info.compileSdkMinor =
                GradleDetect.compileSdkMinor(buildRoot);
        info.buildToolsVersion = GradleDetect.buildToolsVersion(
                buildRoot, info.compileSdk);
        info.agpMinGradle =
                GradleDetect.agpMinGradle(info.agpVersion);
        info.daemonCriteriaJdk =
                GradleDetect.daemonCriteriaJdk(buildRoot);
        info.minDaemonJdk = Math.max(
                GradleDetect.minDaemonJdk(info.wrapperVersion),
                GradleDetect.minAgpJdk(info.agpVersion == null
                        ? 0 : GradleDetect.parseVersion(
                                info.agpVersion)[0]));
        info.maxDaemonJdk =
                GradleDetect.maxDaemonJdk(info.wrapperVersion);
        info.chosenJdk = GradleDetect.chooseJdk(
                info.wrapperVersion,
                info.agpVersion == null ? 0
                        : GradleDetect.parseVersion(
                                info.agpVersion)[0],
                info.daemonCriteriaJdk,
                GradleDetect.declaredJavaLevel(buildRoot));
        info.running = GradleRunState.runningProcess != null;
        info.cancelRequested = GradleRunState.cancelRequested;
        return info;
    }

    /**
     * Dependencies declared in the Gradle build files and
     * version catalog under buildRoot, as
     * "configuration coordinate" lines (catalog entries as
     * "catalog name = group:artifact[:version]"). Declared
     * only: no resolution, no transitive expansion, version
     * variables/catalog refs stay as written.
     */
    static List<String> declaredDependencies(File buildRoot) {
        List<String> out = new ArrayList<String>();
        List<File> builds = new ArrayList<File>();
        GradleDetect.collectBuildFiles(buildRoot, builds, 0);
        Pattern dep = Pattern.compile(
                "^\\s*(implementation|api|compileOnly|runtimeOnly"
                + "|testImplementation|androidTestImplementation"
                + "|debugImplementation|releaseImplementation"
                + "|kapt|ksp|annotationProcessor|classpath)"
                + "\\s*\\(?\\s*[\"']([^\"']+)[\"']");
        Pattern catalog = Pattern.compile(
                "^\\s*([A-Za-z0-9_.-]+)\\s*=\\s*\\{[^}]*"
                + "(?:module|group)\\s*=\\s*[\"']([^\"']+)[\"']"
                + "[^}]*\\}");
        for (File build : builds) {
            String text;
            try {
                text = Files.readText(build);
            } catch (Exception e) {
                continue;
            }
            for (String line : text.split("\n")) {
                Matcher matcher = dep.matcher(line);
                if (matcher.find()) {
                    out.add(matcher.group(1) + " "
                            + matcher.group(2));
                    continue;
                }
                if (build.getName().endsWith(".toml")) {
                    Matcher entry = catalog.matcher(line);
                    if (entry.find()) {
                        out.add("catalog " + entry.group(1)
                                + " = " + entry.group(2));
                    }
                }
            }
        }
        return out;
    }

    static boolean isGradleProject(File dir) {
        return GradleDetect.isGradleProject(dir);
    }
}
