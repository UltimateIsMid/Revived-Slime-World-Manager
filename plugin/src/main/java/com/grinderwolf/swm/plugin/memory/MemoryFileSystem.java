package com.grinderwolf.swm.plugin.memory;

import java.io.IOException;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AccessMode;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemAlreadyExistsException;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Files of a single world that only exist in memory. Servers which access their files through {@link Path}s
 * can't tell the difference, so nothing in here depends on the Minecraft version.
 */
public final class MemoryFileSystem extends FileSystem {

    static final String SCHEME = "rswm-memory";

    private final Provider provider = new Provider();
    /** All files by their path, and folders with a value of null. Guarded by this. */
    private final TreeMap<String, MemoryFile> entries = new TreeMap<>();
    private final AtomicLong version = new AtomicLong();

    /** The first thing the server tried to do that isn't possible, or null. */
    private volatile UnsupportedOperationException failure;

    public MemoryFileSystem() {
        entries.put("/", null);
    }

    public Path getRoot() {
        return getPath("/");
    }

    /**
     * Remembers that something went wrong, as the server might only write it to the log.
     */
    UnsupportedOperationException unsupported(String what) {
        UnsupportedOperationException ex = new UnsupportedOperationException("Worlds in memory don't support " + what);

        if (failure == null) {
            failure = ex;
        }

        return ex;
    }

    /**
     * Returns the first thing the server tried to do that isn't possible, or null.
     */
    UnsupportedOperationException getFailure() {
        return failure;
    }

    /**
     * Returns a number that changes every time something is written.
     */
    public long getVersion() {
        return version.get();
    }

    /**
     * Adds a file without copying its content, which must not be changed anymore.
     */
    public synchronized void add(Path path, byte[] content) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();
        createParents(absolute);
        entries.put(absolute.toString(), new MemoryFile(content, version::incrementAndGet));
    }

    private void createParents(Path path) {
        for (Path parent = path.getParent(); parent != null; parent = parent.getParent()) {
            entries.putIfAbsent(parent.toString(), null);
        }
    }

    /**
     * Returns the files directly inside a folder, by their name. Their content must not be changed.
     */
    public synchronized Map<String, byte[]> getFiles(Path folder) {
        Map<String, byte[]> result = new HashMap<>();

        for (String child : getChildren(folder.toAbsolutePath().normalize().toString())) {
            MemoryFile file = entries.get(child);

            if (file != null) {
                result.put(child.substring(child.lastIndexOf('/') + 1), file.share());
            }
        }

        return result;
    }

    private List<String> getChildren(String folder) {
        String prefix = folder.equals("/") ? folder : folder + "/";
        List<String> result = new ArrayList<>();

        for (String path : entries.tailMap(prefix, false).keySet()) {
            if (!path.startsWith(prefix)) {
                break;
            }

            if (path.indexOf('/', prefix.length()) < 0) {
                result.add(path);
            }
        }

        return result;
    }

    private static String key(Path path) {
        return path.toAbsolutePath().normalize().toString();
    }

    private synchronized MemoryChannel open(Path path, Set<? extends OpenOption> options) throws IOException {
        String key = key(path);
        boolean append = options.contains(StandardOpenOption.APPEND);
        boolean write = append || options.contains(StandardOpenOption.WRITE);
        MemoryFile file = entries.get(key);

        if (file == null) {
            if (entries.containsKey(key)) {
                throw new IOException(key + " is a folder");
            }

            if (!write || !options.contains(StandardOpenOption.CREATE) && !options.contains(StandardOpenOption.CREATE_NEW)) {
                throw new NoSuchFileException(key);
            }

            Path parent = path.toAbsolutePath().normalize().getParent();

            if (!isFolder(key(parent))) {
                throw new NoSuchFileException(key);
            }

            file = new MemoryFile(new byte[0], version::incrementAndGet);
            entries.put(key, file);
        } else if (write && options.contains(StandardOpenOption.CREATE_NEW)) {
            throw new FileAlreadyExistsException(key);
        } else if (write && options.contains(StandardOpenOption.TRUNCATE_EXISTING)) {
            file.truncate(0);
        }

        return new MemoryChannel(this, file, !write || options.contains(StandardOpenOption.READ), write, append);
    }

    private boolean isFolder(String key) {
        return entries.containsKey(key) && entries.get(key) == null;
    }

    private synchronized void delete(Path path) throws IOException {
        String key = key(path);

        if (!entries.containsKey(key)) {
            throw new NoSuchFileException(key);
        }

        if (entries.get(key) == null && !getChildren(key).isEmpty()) {
            throw new DirectoryNotEmptyException(key);
        }

        entries.remove(key);
        version.incrementAndGet();
    }

    private synchronized void transfer(Path source, Path target, boolean move, CopyOption... options) throws IOException {
        String from = key(source), to = key(target);

        if (from.equals(to)) {
            return;
        }

        if (!entries.containsKey(from)) {
            throw new NoSuchFileException(from);
        }

        MemoryFile file = entries.get(from);

        if (move && file == null && !getChildren(from).isEmpty()) {
            throw new DirectoryNotEmptyException(from);
        }

        if (!isFolder(key(target.toAbsolutePath().normalize().getParent()))) {
            throw new NoSuchFileException(to);
        }

        if (entries.containsKey(to)) {
            List<CopyOption> list = Arrays.asList(options);

            if (!list.contains(StandardCopyOption.REPLACE_EXISTING) && !list.contains(StandardCopyOption.ATOMIC_MOVE)) {
                throw new FileAlreadyExistsException(to);
            }

            delete(target);
        }

        entries.put(to, file == null || move ? file : new MemoryFile(file.share(), version::incrementAndGet));

        if (move) {
            entries.remove(from);
        }

        version.incrementAndGet();
    }

    private synchronized BasicFileAttributes getAttributes(Path path) throws IOException {
        String key = key(path);

        if (!entries.containsKey(key)) {
            throw new NoSuchFileException(key);
        }

        MemoryFile file = entries.get(key);
        return new Attributes(key, file == null ? -1 : file.size());
    }

    @Override
    public FileSystemProvider provider() {
        return provider;
    }

    @Override
    public void close() {
        throw unsupported("something only real file systems have");
    }

    @Override
    public boolean isOpen() {
        return true;
    }

    @Override
    public boolean isReadOnly() {
        return false;
    }

    @Override
    public String getSeparator() {
        return "/";
    }

    @Override
    public Iterable<Path> getRootDirectories() {
        return Collections.singleton(getRoot());
    }

    @Override
    public Iterable<FileStore> getFileStores() {
        return Collections.emptyList();
    }

    @Override
    public Set<String> supportedFileAttributeViews() {
        return Collections.singleton("basic");
    }

    @Override
    public Path getPath(String first, String... more) {
        return MemoryPath.parse(this, more.length == 0 ? first : first + "/" + String.join("/", more));
    }

    @Override
    public PathMatcher getPathMatcher(String syntaxAndPattern) {
        if (!syntaxAndPattern.startsWith("regex:")) {
            throw unsupported("something only real file systems have");
        }

        Pattern pattern = Pattern.compile(syntaxAndPattern.substring("regex:".length()));
        return path -> pattern.matcher(path.toString()).matches();
    }

    @Override
    public UserPrincipalLookupService getUserPrincipalLookupService() {
        throw unsupported("something only real file systems have");
    }

    @Override
    public WatchService newWatchService() {
        throw unsupported("something only real file systems have");
    }

    private static final class Attributes implements BasicFileAttributes {

        private static final FileTime TIME = FileTime.fromMillis(0);

        private final String key;
        private final long size;

        /**
         * @param size the size, or -1 for folders.
         */
        private Attributes(String key, long size) {
            this.key = key;
            this.size = size;
        }

        @Override
        public FileTime lastModifiedTime() {
            return TIME;
        }

        @Override
        public FileTime lastAccessTime() {
            return TIME;
        }

        @Override
        public FileTime creationTime() {
            return TIME;
        }

        @Override
        public boolean isRegularFile() {
            return size >= 0;
        }

        @Override
        public boolean isDirectory() {
            return size < 0;
        }

        @Override
        public boolean isSymbolicLink() {
            return false;
        }

        @Override
        public boolean isOther() {
            return false;
        }

        @Override
        public long size() {
            return Math.max(0, size);
        }

        @Override
        public Object fileKey() {
            return key;
        }
    }

    private static final class Provider extends FileSystemProvider {

        private static MemoryFileSystem of(Path path) {
            return ((MemoryPath) path).getFileSystem();
        }

        @Override
        public String getScheme() {
            return SCHEME;
        }

        @Override
        public FileSystem newFileSystem(URI uri, Map<String, ?> env) {
            throw new FileSystemAlreadyExistsException();
        }

        @Override
        public FileSystem getFileSystem(URI uri) {
            throw new FileSystemNotFoundException();
        }

        @Override
        public Path getPath(URI uri) {
            throw new FileSystemNotFoundException();
        }

        @Override
        public FileChannel newFileChannel(Path path, Set<? extends OpenOption> options, FileAttribute<?>... attributes) throws IOException {
            return of(path).open(path, options);
        }

        @Override
        public SeekableByteChannel newByteChannel(Path path, Set<? extends OpenOption> options, FileAttribute<?>... attributes) throws IOException {
            return of(path).open(path, options);
        }

        @Override
        public DirectoryStream<Path> newDirectoryStream(Path folder, DirectoryStream.Filter<? super Path> filter) throws IOException {
            MemoryFileSystem fileSystem = of(folder);
            List<Path> result = new ArrayList<>();

            synchronized (fileSystem) {
                if (!fileSystem.isFolder(key(folder))) {
                    throw new NotDirectoryException(folder.toString());
                }

                for (String child : fileSystem.getChildren(key(folder))) {
                    Path path = folder.resolve(child.substring(child.lastIndexOf('/') + 1));

                    if (filter == null || filter.accept(path)) {
                        result.add(path);
                    }
                }
            }

            return new DirectoryStream<Path>() {
                @Override
                public Iterator<Path> iterator() {
                    return result.iterator();
                }

                @Override
                public void close() {
                }
            };
        }

        @Override
        public void createDirectory(Path folder, FileAttribute<?>... attributes) throws IOException {
            MemoryFileSystem fileSystem = of(folder);

            synchronized (fileSystem) {
                if (fileSystem.entries.containsKey(key(folder))) {
                    throw new FileAlreadyExistsException(folder.toString());
                }

                if (!fileSystem.isFolder(key(folder.toAbsolutePath().normalize().getParent()))) {
                    throw new NoSuchFileException(folder.toString());
                }

                fileSystem.entries.put(key(folder), null);
            }
        }

        @Override
        public void delete(Path path) throws IOException {
            of(path).delete(path);
        }

        @Override
        public void copy(Path source, Path target, CopyOption... options) throws IOException {
            of(source).transfer(source, target, false, options);
        }

        @Override
        public void move(Path source, Path target, CopyOption... options) throws IOException {
            of(source).transfer(source, target, true, options);
        }

        @Override
        public boolean isSameFile(Path first, Path second) {
            return first.toAbsolutePath().normalize().equals(second.toAbsolutePath().normalize());
        }

        @Override
        public boolean isHidden(Path path) {
            return false;
        }

        @Override
        public FileStore getFileStore(Path path) {
            throw of(path).unsupported("file stores");
        }

        @Override
        public void checkAccess(Path path, AccessMode... modes) throws IOException {
            of(path).getAttributes(path);
        }

        @Override
        public <V extends FileAttributeView> V getFileAttributeView(Path path, Class<V> type, LinkOption... options) {
            if (type != BasicFileAttributeView.class) {
                return null;
            }

            return type.cast(new BasicFileAttributeView() {
                @Override
                public String name() {
                    return "basic";
                }

                @Override
                public BasicFileAttributes readAttributes() throws IOException {
                    return of(path).getAttributes(path);
                }

                @Override
                public void setTimes(FileTime modified, FileTime accessed, FileTime created) {
                }
            });
        }

        @Override
        public <A extends BasicFileAttributes> A readAttributes(Path path, Class<A> type, LinkOption... options) throws IOException {
            if (type != BasicFileAttributes.class) {
                throw of(path).unsupported(type.getName());
            }

            return type.cast(of(path).getAttributes(path));
        }

        @Override
        public Map<String, Object> readAttributes(Path path, String attributes, LinkOption... options) {
            throw of(path).unsupported("attributes by name");
        }

        @Override
        public void setAttribute(Path path, String attribute, Object value, LinkOption... options) {
        }
    }
}
