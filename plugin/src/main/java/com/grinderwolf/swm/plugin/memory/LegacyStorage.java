package com.grinderwolf.swm.plugin.memory;

import com.grinderwolf.swm.plugin.format.WorldSnapshot;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.AbstractMap;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/**
 * For servers from before 1.13, which open region files by themselves. Their chunk loader has a map with the chunks that are
 * waiting to be written, and always looks there first. So it gets a map that contains all chunks of the world, but claims to
 * be empty, and nothing is ever written. Since 1.9 there's also a queue of these chunks, which stays empty, too.
 * In addition, the check whether a chunk exists is overridden, and chunks that don't exist are never looked for, as this
 * would create empty region files.
 */
public final class LegacyStorage implements MemoryStorage {

    private static final Map<Class<?>, Class<?>> LOADERS = new ConcurrentHashMap<>();

    /** The uncompressed chunks. The arrays are shared with other copies of the same template, and never changed. */
    private final Map<Long, byte[]> chunks;
    private final AtomicLong version = new AtomicLong();
    private final File regionFolder;
    private volatile Throwable failure;

    /**
     * Must be called before the server reads any chunks of the world.
     */
    public LegacyStorage(Object handle, File dimensionFolder, SortedMap<Long, byte[]> chunks) throws UnsupportedServerException {
        this.chunks = new ConcurrentHashMap<>(chunks);
        this.regionFolder = new File(dimensionFolder, WorldSnapshot.REGION);

        try {
            Object provider = find(handle, "ChunkProviderServer", null);
            Field[] loaderField = new Field[1];
            Object loader = find(provider, "ChunkRegionLoader", loaderField);
            Class<?> type = loader.getClass();
            Object replacement = create(type, loader);
            Field waiting = null;

            for (Field field : type.getDeclaredFields()) {
                if (field.getType() == ConcurrentLinkedQueue.class && !Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true);
                    field.set(replacement, new IgnoringQueue());
                }

                if (field.getType() == Map.class && !Modifier.isStatic(field.getModifiers())) {
                    if (waiting != null) {
                        throw new UnsupportedServerException("The chunk loader has several maps");
                    }

                    waiting = field;
                }
            }

            if (waiting == null) {
                throw new UnsupportedServerException("The chunk loader has no map");
            }

            waiting.setAccessible(true);
            waiting.set(replacement, new Chunks(type, replacement, waiting.getGenericType().getTypeName().contains("Supplier")));
            loaderField[0].set(provider, replacement);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            throw new UnsupportedServerException(ex);
        }
    }

    private static Object find(Object owner, String className, Field[] result) throws IllegalAccessException, UnsupportedServerException {
        for (Class<?> type = owner.getClass(); type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!field.getType().isPrimitive() && !Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true);
                    Object value = field.get(owner);

                    if (value != null && value.getClass().getSimpleName().equals(className)) {
                        if (result != null) {
                            result[0] = field;
                        }

                        return value;
                    }
                }
            }
        }

        throw new UnsupportedServerException("The server has no " + className);
    }

    /**
     * Creates a copy of a chunk loader that asks this class whether a chunk exists.
     */
    private Object create(Class<?> type, Object original) throws ReflectiveOperationException, UnsupportedServerException {
        Constructor<?> parent = type.getConstructors()[0];
        Class<?>[] types = parent.getParameterTypes();
        Object[] arguments = new Object[types.length + 1];

        for (int i = 0; i < types.length; i++) {
            for (Field field : type.getDeclaredFields()) {
                if (field.getType() == types[i] && !Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true);
                    arguments[i] = field.get(original);
                }
            }

            if (arguments[i] == null) {
                throw new UnsupportedServerException("Unknown chunk loader");
            }
        }

        arguments[types.length] = (BiPredicate<Integer, Integer>) (x, z) -> chunks.containsKey(WorldSnapshot.key(x, z));
        Class<?> generated = LOADERS.get(type);

        if (generated == null) {
            generated = generate(type, parent);
            LOADERS.put(type, generated);
        }

        return generated.getConstructors()[0].newInstance(arguments);
    }

    private static Class<?> generate(Class<?> type, Constructor<?> parent) throws UnsupportedServerException {
        Method exists = null, load = null;

        for (Method method : type.getMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            int count = parameters.length;

            // Until 1.10 there's also the world, and its name differs in 1.11. Nothing else only takes two numbers
            if (method.getReturnType() == boolean.class && !Modifier.isStatic(method.getModifiers())
                    && (count == 2 || count == 3 && method.getName().equals("chunkExists"))
                    && parameters[count - 2] == int.class && parameters[count - 1] == int.class) {
                exists = method;
            }

            if (method.getName().equals("loadChunk") && count == 3 && parameters[1] == int.class && parameters[2] == int.class
                    && !method.getReturnType().isPrimitive()) {
                load = method;
            }
        }

        if (exists == null || load == null) {
            throw new UnsupportedServerException("Unknown methods of the chunk loader");
        }

        String name = "com/grinderwolf/swm/generated/MemoryChunkLoader", superName = Type.getInternalName(type);
        String predicate = Type.getDescriptor(BiPredicate.class);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_5, // Needs no stack maps
                 Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, name, null, superName, null);
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "exists", predicate, null, null).visitEnd();

        String descriptor = Type.getConstructorDescriptor(parent);
        MethodVisitor code = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", descriptor.replace(")", predicate + ")"), null, null);
        int count = parent.getParameterTypes().length;
        code.visitCode();
        code.visitVarInsn(Opcodes.ALOAD, 0);

        for (int i = 1; i <= count; i++) { // All of them are objects
            code.visitVarInsn(Opcodes.ALOAD, i);
        }

        code.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", descriptor, false);
        code.visitVarInsn(Opcodes.ALOAD, 0);
        code.visitVarInsn(Opcodes.ALOAD, count + 1);
        code.visitFieldInsn(Opcodes.PUTFIELD, name, "exists", predicate);
        code.visitInsn(Opcodes.RETURN);
        code.visitMaxs(0, 0);
        code.visitEnd();

        code = writer.visitMethod(Opcodes.ACC_PUBLIC, exists.getName(), Type.getMethodDescriptor(exists), null, null);
        code.visitCode();
        callExists(code, name, exists.getParameterTypes().length - 1);
        code.visitInsn(Opcodes.IRETURN);
        code.visitMaxs(0, 0);
        code.visitEnd();

        code = writer.visitMethod(Opcodes.ACC_PUBLIC, load.getName(), Type.getMethodDescriptor(load), null, null);
        Label missing = new Label();
        code.visitCode();
        callExists(code, name, 2);
        code.visitJumpInsn(Opcodes.IFEQ, missing);
        code.visitVarInsn(Opcodes.ALOAD, 0);
        code.visitVarInsn(Opcodes.ALOAD, 1);
        code.visitVarInsn(Opcodes.ILOAD, 2);
        code.visitVarInsn(Opcodes.ILOAD, 3);
        code.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, load.getName(), Type.getMethodDescriptor(load), false);
        code.visitInsn(Opcodes.ARETURN);
        code.visitLabel(missing);
        code.visitInsn(Opcodes.ACONST_NULL);
        code.visitInsn(Opcodes.ARETURN);
        code.visitMaxs(0, 0);
        code.visitEnd();
        writer.visitEnd();
        byte[] bytes = writer.toByteArray();

        return new ClassLoader(type.getClassLoader()) {
            private Class<?> define() {
                return defineClass(name.replace('/', '.'), bytes, 0, bytes.length);
            }
        }.define();
    }

    /**
     * @param first the local variable with the first coordinate, followed by the second one.
     */
    private static void callExists(MethodVisitor code, String owner, int first) {
        String integer = Type.getInternalName(Integer.class);
        code.visitVarInsn(Opcodes.ALOAD, 0);
        code.visitFieldInsn(Opcodes.GETFIELD, owner, "exists", Type.getDescriptor(BiPredicate.class));

        for (int i = first; i <= first + 1; i++) {
            code.visitVarInsn(Opcodes.ILOAD, i);
            code.visitMethodInsn(Opcodes.INVOKESTATIC, integer, "valueOf", "(I)L" + integer + ";", false);
        }

        code.visitMethodInsn(Opcodes.INVOKEINTERFACE, Type.getInternalName(BiPredicate.class), "test", "(Ljava/lang/Object;Ljava/lang/Object;)Z", true);
    }

    /** Would otherwise be written to region files. */
    private static final class IgnoringQueue extends ConcurrentLinkedQueue<Object> {

        @Override
        public boolean add(Object chunk) {
            return true;
        }
    }

    /** What the chunk loader believes to be the chunks that still have to be written. */
    private final class Chunks extends AbstractMap<Object, Object> {

        private final Class<?> position;
        private final Field x, z;
        private final Method read, write;
        /** Whether the values of the map can be created later, as in 1.12. */
        private final boolean suppliers;
        /** Updates chunks from older versions, which 1.9 and newer only do after reading them from the disk. */
        private Object converter, chunkType;
        private Method convert;

        private Chunks(Class<?> loader, Object instance, boolean suppliers) throws ReflectiveOperationException, UnsupportedServerException {
            this.suppliers = suppliers;
            String packageName = loader.getName().substring(0, loader.getName().lastIndexOf('.') + 1);
            position = Class.forName(packageName + "ChunkCoordIntPair", false, loader.getClassLoader());
            x = position.getField("x");
            z = position.getField("z");
            Method read = null, write = null;

            for (Method method : Class.forName(packageName + "NBTCompressedStreamTools", false, loader.getClassLoader()).getMethods()) {
                Class<?>[] parameters = method.getParameterTypes();

                if (parameters.length == 1 && parameters[0] == DataInputStream.class) {
                    read = method;
                } else if (parameters.length == 2 && parameters[1] == DataOutput.class && parameters[0].getSimpleName().equals("NBTTagCompound")) {
                    write = method;
                }
            }

            if (read == null || write == null) {
                throw new UnsupportedServerException("Unknown NBT methods");
            }

            this.read = read;
            this.write = write;

            for (Field field : loader.getDeclaredFields()) {
                if (field.getType().getSimpleName().equals("DataConverterManager")) {
                    field.setAccessible(true);
                    converter = field.get(instance);
                    chunkType = Class.forName(packageName + "DataConverterTypes", true, loader.getClassLoader()).getField("CHUNK").get(null);

                    for (Method method : field.getType().getMethods()) {
                        Class<?>[] parameters = method.getParameterTypes();

                        if (parameters.length == 2 && parameters[0].isInstance(chunkType) && parameters[1] == method.getReturnType()) {
                            convert = method;
                        }
                    }

                    if (convert == null) {
                        throw new UnsupportedServerException("Unknown data converter");
                    }
                }
            }
        }

        private long key(Object key) {
            try {
                return WorldSnapshot.key(x.getInt(key), z.getInt(key));
            } catch (IllegalAccessException ex) {
                throw new IllegalStateException(ex);
            }
        }

        @Override
        public Object get(Object key) {
            byte[] chunk = position.isInstance(key) ? chunks.get(key(key)) : null;

            try {
                if (chunk == null) {
                    return null;
                }

                Object tag = read.invoke(null, new DataInputStream(new ByteArrayInputStream(chunk)));
                Object converted = convert == null ? tag : convert.invoke(converter, chunkType, tag);
                return suppliers ? (Supplier<Object>) () -> converted : converted;
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Failed to read chunk " + key, ex instanceof InvocationTargetException ? ex.getCause() : ex);
            }
        }

        @Override
        public boolean containsKey(Object key) {
            return position.isInstance(key) && chunks.containsKey(key(key));
        }

        /**
         * The chunk can share some of its data with the loaded one, so it's converted right away.
         */
        @Override
        public Object put(Object key, Object value) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 15);

            try (DataOutputStream data = new DataOutputStream(out)) {
                write.invoke(null, suppliers ? ((Supplier<?>) value).get() : value, data);
            } catch (ReflectiveOperationException | IOException ex) {
                failure = ex instanceof InvocationTargetException ? ex.getCause() : ex;
                throw new IllegalStateException("Failed to store chunk " + key, failure);
            }

            chunks.put(key(key), out.toByteArray());
            version.incrementAndGet();
            return null;
        }

        @Override
        public boolean isEmpty() {
            return true;
        }

        @Override
        public Set<Entry<Object, Object>> entrySet() {
            return Collections.emptySet();
        }
    }

    @Override
    public void verify() throws IOException {
        if (failure != null) {
            throw new IOException("Some chunks could not be kept in memory", failure);
        }

        File[] files = regionFolder.listFiles(file -> file.length() > 8192); // Anything below that is empty

        if (files != null && files.length > 0) {
            throw new IOException("The server has written chunks to " + regionFolder + " instead of keeping them in memory");
        }
    }

    @Override
    public long getVersion() {
        return version.get();
    }

    @Override
    public Map<String, Map<String, byte[]>> getFiles() {
        return null;
    }

    @Override
    public SortedMap<Long, byte[]> getChunks() {
        return new TreeMap<>(chunks);
    }
}
