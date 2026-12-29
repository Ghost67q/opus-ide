package opusx.nio;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AccessMode;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemAlreadyExistsException;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.ReadOnlyFileSystemException;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.FileTime;
import java.nio.file.spi.FileSystemProvider;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Provider NIO "jar" somente-leitura para o Android.
 *
 * O Android nao traz o provider zip/jar do JDK, e o ambiente
 * IntelliJ do kotlinc abre o modulo como FileSystem para ler
 * META-INF/extensions/compiler.xml — sem provider, morre com
 * ProviderNotFoundException. Este provider le o zip com
 * java.util.zip e expoe Path/FileSystem minimos de leitura.
 * Registrado via META-INF/services no APK.
 */
public class JarFileSystemProvider extends FileSystemProvider {

    private static final Map<String, JarFileSystem> OPEN =
            new ConcurrentHashMap<String, JarFileSystem>();

    @Override public String getScheme() { return "jar"; }

    @Override
    public FileSystem newFileSystem(URI uri, Map<String, ?> env)
            throws IOException {
        String spec = uri.toString();
        int bang = spec.indexOf("!/");
        String inner = bang >= 0 ? spec.substring(4, bang) : spec.substring(4);
        File file = new File(URI.create(inner));
        return open(file);
    }

    @Override
    public FileSystem newFileSystem(Path path, Map<String, ?> env)
            throws IOException {
        return open(path.toFile());
    }

    private FileSystem open(File file) throws IOException {
        String key = file.getCanonicalPath();
        JarFileSystem existing = OPEN.get(key);
        if (existing != null && existing.isOpen()) {
            throw new FileSystemAlreadyExistsException(key);
        }
        JarFileSystem fs = new JarFileSystem(this, file);
        OPEN.put(key, fs);
        return fs;
    }

    @Override
    public FileSystem getFileSystem(URI uri) {
        String spec = uri.toString();
        int bang = spec.indexOf("!/");
        String inner = bang >= 0 ? spec.substring(4, bang) : spec.substring(4);
        try {
            JarFileSystem fs = OPEN.get(
                    new File(URI.create(inner)).getCanonicalPath());
            if (fs == null) throw new FileSystemNotFoundException(spec);
            return fs;
        } catch (IOException e) {
            throw new FileSystemNotFoundException(spec);
        }
    }

    @Override
    public Path getPath(URI uri) {
        String spec = uri.toString();
        int bang = spec.indexOf("!/");
        String entry = bang >= 0 ? spec.substring(bang + 1) : "/";
        return getFileSystem(uri).getPath(entry);
    }

    @Override
    public SeekableByteChannel newByteChannel(Path path,
            Set<? extends OpenOption> options, FileAttribute<?>... attrs)
            throws IOException {
        JarPath p = (JarPath) path;
        byte[] data = p.fs.readEntry(p.entryName());
        if (data == null) {
            throw new java.nio.file.NoSuchFileException(path.toString());
        }
        return new BytesChannel(data);
    }

    @Override
    public DirectoryStream<Path> newDirectoryStream(Path dir,
            DirectoryStream.Filter<? super Path> filter) throws IOException {
        final List<Path> children = ((JarPath) dir).children();
        return new DirectoryStream<Path>() {
            @Override public Iterator<Path> iterator() {
                return children.iterator();
            }
            @Override public void close() {}
        };
    }

    @Override public void createDirectory(Path dir, FileAttribute<?>... a) {
        throw new ReadOnlyFileSystemException();
    }
    @Override public void delete(Path path) {
        throw new ReadOnlyFileSystemException();
    }
    @Override public void copy(Path s, Path t, CopyOption... o) {
        throw new ReadOnlyFileSystemException();
    }
    @Override public void move(Path s, Path t, CopyOption... o) {
        throw new ReadOnlyFileSystemException();
    }
    @Override public boolean isSameFile(Path a, Path b) {
        return a.equals(b);
    }
    @Override public boolean isHidden(Path path) { return false; }
    @Override public FileStore getFileStore(Path path) { return null; }

    @Override
    public void checkAccess(Path path, AccessMode... modes)
            throws IOException {
        if (!((JarPath) path).exists()) {
            throw new java.nio.file.NoSuchFileException(path.toString());
        }
        for (AccessMode mode : modes) {
            if (mode == AccessMode.WRITE) {
                throw new java.nio.file.AccessDeniedException(
                        path.toString());
            }
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <V extends FileAttributeView> V getFileAttributeView(
            Path path, Class<V> type, LinkOption... options) {
        return null;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <A extends BasicFileAttributes> A readAttributes(
            Path path, Class<A> type, LinkOption... options)
            throws IOException {
        JarPath p = (JarPath) path;
        if (!p.exists()) {
            throw new java.nio.file.NoSuchFileException(path.toString());
        }
        return (A) p.attributes();
    }

    @Override
    public Map<String, Object> readAttributes(Path path, String attributes,
            LinkOption... options) throws IOException {
        BasicFileAttributes a = readAttributes(
                path, BasicFileAttributes.class, options);
        Map<String, Object> map =
                new java.util.HashMap<String, Object>();
        map.put("size", a.size());
        map.put("isDirectory", a.isDirectory());
        map.put("isRegularFile", a.isRegularFile());
        map.put("lastModifiedTime", a.lastModifiedTime());
        return map;
    }

    @Override
    public void setAttribute(Path path, String attribute, Object value,
            LinkOption... options) {
        throw new ReadOnlyFileSystemException();
    }

    public static final class JarFileSystem extends FileSystem {
        final JarFileSystemProvider provider;
        final File file;
        private ZipFile zip;
        private volatile boolean open = true;

        JarFileSystem(JarFileSystemProvider provider, File file)
                throws IOException {
            this.provider = provider;
            this.file = file;
            this.zip = new ZipFile(file);
        }

        synchronized byte[] readEntry(String name) throws IOException {
            ZipEntry entry = zip.getEntry(name);
            if (entry == null || entry.isDirectory()) return null;
            InputStream in = zip.getInputStream(entry);
            try {
                java.io.ByteArrayOutputStream out =
                        new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
                return out.toByteArray();
            } finally {
                in.close();
            }
        }

        synchronized ZipEntry entry(String name) {
            return zip.getEntry(name);
        }

        synchronized List<String> names() {
            List<String> names = new ArrayList<String>();
            java.util.Enumeration<? extends ZipEntry> entries =
                    zip.entries();
            while (entries.hasMoreElements()) {
                names.add(entries.nextElement().getName());
            }
            return names;
        }

        @Override public FileSystemProvider provider() { return provider; }
        @Override public void close() throws IOException {
            open = false;
            OPEN.remove(file.getCanonicalPath());
            synchronized (this) { zip.close(); }
        }
        @Override public boolean isOpen() { return open; }
        @Override public boolean isReadOnly() { return true; }
        @Override public String getSeparator() { return "/"; }
        @Override public Iterable<Path> getRootDirectories() {
            return Collections.<Path>singletonList(getPath("/"));
        }
        @Override public Iterable<FileStore> getFileStores() {
            return Collections.emptyList();
        }
        @Override public Set<String> supportedFileAttributeViews() {
            return Collections.singleton("basic");
        }
        @Override public Path getPath(String first, String... more) {
            StringBuilder sb = new StringBuilder(first);
            for (String part : more) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '/') {
                    sb.append('/');
                }
                sb.append(part);
            }
            return new JarPath(this, sb.toString());
        }
        @Override public PathMatcher getPathMatcher(String syntax) {
            throw new UnsupportedOperationException(syntax);
        }
        @Override public java.nio.file.attribute.UserPrincipalLookupService
                getUserPrincipalLookupService() {
            throw new UnsupportedOperationException();
        }
        @Override public WatchService newWatchService() {
            throw new UnsupportedOperationException();
        }
    }

    public static final class JarPath implements Path {
        final JarFileSystem fs;
        final String path;

        JarPath(JarFileSystem fs, String path) {
            this.fs = fs;
            String p = path == null || path.isEmpty() ? "/" : path;
            if (!p.startsWith("/")) p = "/" + p;
            while (p.length() > 1 && p.endsWith("/")) {
                p = p.substring(0, p.length() - 1);
            }
            this.path = p;
        }

        String entryName() {
            return path.startsWith("/") ? path.substring(1) : path;
        }

        boolean exists() {
            if (path.equals("/")) return true;
            if (fs.entry(entryName()) != null) return true;
            String prefix = entryName() + "/";
            for (String name : fs.names()) {
                if (name.startsWith(prefix)) return true;
            }
            return false;
        }

        boolean isDirectory() {
            if (path.equals("/")) return true;
            ZipEntry e = fs.entry(entryName());
            if (e != null) return e.isDirectory();
            return exists();
        }

        List<Path> children() {
            String prefix = path.equals("/") ? "" : entryName() + "/";
            java.util.TreeSet<String> names =
                    new java.util.TreeSet<String>();
            for (String name : fs.names()) {
                if (!name.startsWith(prefix)) continue;
                String rest = name.substring(prefix.length());
                if (rest.isEmpty()) continue;
                int slash = rest.indexOf('/');
                names.add(slash >= 0 ? rest.substring(0, slash) : rest);
            }
            List<Path> out = new ArrayList<Path>();
            for (String name : names) out.add(resolve(name));
            return out;
        }

        BasicFileAttributes attributes() {
            final ZipEntry e = fs.entry(entryName());
            final boolean dir = isDirectory();
            return new BasicFileAttributes() {
                @Override public FileTime lastModifiedTime() {
                    long t = e == null ? 0 : e.getTime();
                    return FileTime.fromMillis(Math.max(0, t));
                }
                @Override public FileTime lastAccessTime() {
                    return lastModifiedTime();
                }
                @Override public FileTime creationTime() {
                    return lastModifiedTime();
                }
                @Override public boolean isRegularFile() { return !dir; }
                @Override public boolean isDirectory() { return dir; }
                @Override public boolean isSymbolicLink() { return false; }
                @Override public boolean isOther() { return false; }
                @Override public long size() {
                    return e == null ? 0 : Math.max(0, e.getSize());
                }
                @Override public Object fileKey() { return path; }
            };
        }

        @Override public FileSystem getFileSystem() { return fs; }
        @Override public boolean isAbsolute() { return true; }
        @Override public Path getRoot() { return new JarPath(fs, "/"); }
        @Override public Path getFileName() {
            if (path.equals("/")) return null;
            return new JarPath(fs,
                    path.substring(path.lastIndexOf('/') + 1));
        }
        @Override public Path getParent() {
            if (path.equals("/")) return null;
            int slash = path.lastIndexOf('/');
            return new JarPath(fs, slash <= 0 ? "/"
                    : path.substring(0, slash));
        }
        @Override public int getNameCount() {
            return path.equals("/") ? 0
                    : path.substring(1).split("/").length;
        }
        @Override public Path getName(int index) {
            return new JarPath(fs,
                    path.substring(1).split("/")[index]);
        }
        @Override public Path subpath(int begin, int end) {
            String[] parts = path.substring(1).split("/");
            StringBuilder sb = new StringBuilder();
            for (int i = begin; i < end; i++) {
                if (sb.length() > 0) sb.append('/');
                sb.append(parts[i]);
            }
            return new JarPath(fs, sb.toString());
        }
        @Override public boolean startsWith(Path other) {
            return path.startsWith(other.toString());
        }
        @Override public boolean startsWith(String other) {
            return path.startsWith(other);
        }
        @Override public boolean endsWith(Path other) {
            return path.endsWith(other.toString());
        }
        @Override public boolean endsWith(String other) {
            return path.endsWith(other);
        }
        @Override public Path normalize() { return this; }
        @Override public Path resolve(Path other) {
            String o = other.toString();
            if (o.startsWith("/")) return new JarPath(fs, o);
            return new JarPath(fs,
                    path.equals("/") ? "/" + o : path + "/" + o);
        }
        @Override public Path resolve(String other) {
            if (other.startsWith("/")) return new JarPath(fs, other);
            return new JarPath(fs,
                    path.equals("/") ? "/" + other : path + "/" + other);
        }
        @Override public Path resolveSibling(Path other) {
            Path parent = getParent();
            return parent == null ? other : parent.resolve(other);
        }
        @Override public Path resolveSibling(String other) {
            Path parent = getParent();
            return parent == null ? new JarPath(fs, other)
                    : parent.resolve(other);
        }
        @Override public Path relativize(Path other) {
            throw new UnsupportedOperationException();
        }
        @Override public URI toUri() {
            return URI.create("jar:" + fs.file.toURI() + "!" + path);
        }
        @Override public Path toAbsolutePath() { return this; }
        @Override public Path toRealPath(LinkOption... options) {
            return this;
        }
        @Override public File toFile() {
            throw new UnsupportedOperationException();
        }
        @Override public WatchKey register(WatchService watcher,
                WatchEvent.Kind<?>[] events, WatchEvent.Modifier... m) {
            throw new UnsupportedOperationException();
        }
        @Override public WatchKey register(WatchService watcher,
                WatchEvent.Kind<?>... events) {
            throw new UnsupportedOperationException();
        }
        @Override public Iterator<Path> iterator() {
            List<Path> parts = new ArrayList<Path>();
            if (!path.equals("/")) {
                for (String part : path.substring(1).split("/")) {
                    parts.add(new JarPath(fs, part));
                }
            }
            return parts.iterator();
        }
        @Override public int compareTo(Path other) {
            return path.compareTo(other.toString());
        }
        @Override public boolean equals(Object other) {
            return other instanceof JarPath
                    && ((JarPath) other).fs == fs
                    && ((JarPath) other).path.equals(path);
        }
        @Override public int hashCode() { return path.hashCode(); }
        @Override public String toString() { return path; }
    }

    public static final class BytesChannel implements SeekableByteChannel {
        private final byte[] data;
        private long position;
        private boolean open = true;

        BytesChannel(byte[] data) { this.data = data; }

        @Override public int read(java.nio.ByteBuffer dst) {
            if (position >= data.length) return -1;
            int count = Math.min(dst.remaining(),
                    data.length - (int) position);
            dst.put(data, (int) position, count);
            position += count;
            return count;
        }
        @Override public int write(java.nio.ByteBuffer src) {
            throw new ReadOnlyFileSystemException();
        }
        @Override public long position() { return position; }
        @Override public SeekableByteChannel position(long p) {
            position = p;
            return this;
        }
        @Override public long size() { return data.length; }
        @Override public SeekableByteChannel truncate(long size) {
            throw new ReadOnlyFileSystemException();
        }
        @Override public boolean isOpen() { return open; }
        @Override public void close() { open = false; }
    }
}
