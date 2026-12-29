package opusx.nio;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Provider NIO "jrt" vazio para o Android.
 *
 * O apt do ECJ pede FileSystems.getFileSystem("jrt:/")
 * (modulos do JDK 9+), que o Android nao tem: sem provider
 * o annotation processing morre com Provider "jrt" not
 * found. Aqui o jrt e um zip vazio so com /modules: nenhum
 * modulo do sistema, e as classes vem do bootclasspath
 * (android.jar) como num projeto nativo.
 */
public final class JrtFileSystemProvider
        extends JarFileSystemProvider {

    private static JarFileSystem shared;

    @Override public String getScheme() { return "jrt"; }

    /** Chamado pelo ECJ relocado (JRTUtil.getJrtFileSystem). */
    public static FileSystem emptyFileSystem() throws IOException {
        return new JrtFileSystemProvider().empty();
    }

    private synchronized FileSystem empty() throws IOException {
        if (shared != null && shared.isOpen()) return shared;
        File zip = new File(System.getProperty("java.io.tmpdir"),
                "opus-jrt-empty.zip");
        ZipOutputStream out = new ZipOutputStream(
                new FileOutputStream(zip));
        out.putNextEntry(new ZipEntry("modules/"));
        out.closeEntry();
        out.close();
        shared = new JarFileSystem(this, zip);
        return shared;
    }

    @Override
    public FileSystem newFileSystem(URI uri, Map<String, ?> env)
            throws IOException {
        return empty();
    }

    @Override
    public FileSystem getFileSystem(URI uri) {
        try {
            return empty();
        } catch (IOException e) {
            throw new java.nio.file.FileSystemNotFoundException(
                    uri.toString());
        }
    }

    @Override
    public Path getPath(URI uri) {
        String path = uri.getPath();
        return getFileSystem(uri).getPath(
                path == null || path.isEmpty() ? "/" : path);
    }
}
