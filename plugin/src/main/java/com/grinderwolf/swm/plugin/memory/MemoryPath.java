package com.grinderwolf.swm.plugin.memory;

import java.io.File;
import java.net.URI;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.ProviderMismatchException;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * A path inside a {@link MemoryFileSystem}.
 */
final class MemoryPath implements Path {

    private final MemoryFileSystem fileSystem;
    private final boolean absolute;
    private final List<String> names;

    MemoryPath(MemoryFileSystem fileSystem, boolean absolute, List<String> names) {
        this.fileSystem = fileSystem;
        this.absolute = absolute;
        this.names = names;
    }

    static MemoryPath parse(MemoryFileSystem fileSystem, String text) {
        List<String> names = new ArrayList<>();

        for (String name : text.split("[/\\\\]")) {
            if (!name.isEmpty()) {
                names.add(name);
            }
        }

        return new MemoryPath(fileSystem, text.startsWith("/"), names);
    }

    private MemoryPath create(boolean absolute, List<String> names) {
        return new MemoryPath(fileSystem, absolute, names);
    }

    private MemoryPath check(Path other) {
        if (!(other instanceof MemoryPath) || ((MemoryPath) other).fileSystem != fileSystem) {
            throw new ProviderMismatchException();
        }

        return (MemoryPath) other;
    }

    @Override
    public MemoryFileSystem getFileSystem() {
        return fileSystem;
    }

    @Override
    public boolean isAbsolute() {
        return absolute;
    }

    @Override
    public Path getRoot() {
        return absolute ? create(true, Collections.emptyList()) : null;
    }

    @Override
    public Path getFileName() {
        return names.isEmpty() ? null : getName(names.size() - 1);
    }

    @Override
    public MemoryPath getParent() {
        return names.isEmpty() || !absolute && names.size() == 1 ? null : create(absolute, names.subList(0, names.size() - 1));
    }

    @Override
    public int getNameCount() {
        return names.size();
    }

    @Override
    public Path getName(int index) {
        return create(false, Collections.singletonList(names.get(index)));
    }

    @Override
    public Path subpath(int beginIndex, int endIndex) {
        return create(false, names.subList(beginIndex, endIndex));
    }

    @Override
    public boolean startsWith(Path other) {
        if (!(other instanceof MemoryPath)) {
            return false;
        }

        MemoryPath path = (MemoryPath) other;
        return path.fileSystem == fileSystem && path.absolute == absolute && path.names.size() <= names.size()
                && names.subList(0, path.names.size()).equals(path.names);
    }

    @Override
    public boolean startsWith(String other) {
        return startsWith(parse(fileSystem, other));
    }

    @Override
    public boolean endsWith(Path other) {
        if (!(other instanceof MemoryPath)) {
            return false;
        }

        MemoryPath path = (MemoryPath) other;
        int start = names.size() - path.names.size();
        return path.fileSystem == fileSystem && start >= 0 && (!path.absolute || absolute && start == 0)
                && names.subList(start, names.size()).equals(path.names);
    }

    @Override
    public boolean endsWith(String other) {
        return endsWith(parse(fileSystem, other));
    }

    @Override
    public MemoryPath normalize() {
        List<String> result = new ArrayList<>();

        for (String name : names) {
            if (name.equals("..") && (absolute || !result.isEmpty() && !result.get(result.size() - 1).equals(".."))) {
                if (!result.isEmpty()) {
                    result.remove(result.size() - 1);
                }
            } else if (!name.equals(".")) {
                result.add(name);
            }
        }

        return create(absolute, result);
    }

    @Override
    public MemoryPath resolve(Path other) {
        MemoryPath path = check(other);

        if (path.absolute) {
            return path;
        }

        List<String> result = new ArrayList<>(names);
        result.addAll(path.names);
        return create(absolute, result);
    }

    @Override
    public MemoryPath resolve(String other) {
        return resolve(parse(fileSystem, other));
    }

    @Override
    public Path resolveSibling(Path other) {
        MemoryPath parent = getParent();
        return parent == null ? other : parent.resolve(other);
    }

    @Override
    public Path resolveSibling(String other) {
        return resolveSibling(parse(fileSystem, other));
    }

    @Override
    public Path relativize(Path other) {
        MemoryPath path = check(other);

        if (path.absolute != absolute) {
            throw new IllegalArgumentException("Different types of paths");
        }

        int common = 0;

        while (common < names.size() && common < path.names.size() && names.get(common).equals(path.names.get(common))) {
            common++;
        }

        List<String> result = new ArrayList<>(Collections.nCopies(names.size() - common, ".."));
        result.addAll(path.names.subList(common, path.names.size()));
        return create(false, result);
    }

    @Override
    public URI toUri() {
        return URI.create(MemoryFileSystem.SCHEME + ":///" + String.join("/", names).replace(" ", "%20"));
    }

    @Override
    public MemoryPath toAbsolutePath() {
        return absolute ? this : create(true, names);
    }

    @Override
    public Path toRealPath(LinkOption... options) {
        return toAbsolutePath().normalize();
    }

    @Override
    public File toFile() {
        // Some versions only want to know its name. It's inside a folder that never exists, so that using it can't go unnoticed
        return new File("rswm-memory-only" + toAbsolutePath());
    }

    @Override
    public WatchKey register(WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers) {
        throw fileSystem.unsupported("watching folders");
    }

    @Override
    public WatchKey register(WatchService watcher, WatchEvent.Kind<?>... events) {
        throw fileSystem.unsupported("watching folders");
    }

    @Override
    public Iterator<Path> iterator() {
        List<Path> result = new ArrayList<>();

        for (int i = 0; i < names.size(); i++) {
            result.add(getName(i));
        }

        return result.iterator();
    }

    @Override
    public int compareTo(Path other) {
        return toString().compareTo(other.toString());
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MemoryPath && ((MemoryPath) other).fileSystem == fileSystem
                && ((MemoryPath) other).absolute == absolute && ((MemoryPath) other).names.equals(names);
    }

    @Override
    public int hashCode() {
        return names.hashCode() * 2 + (absolute ? 1 : 0);
    }

    @Override
    public String toString() {
        return (absolute ? "/" : "") + String.join("/", names);
    }
}
