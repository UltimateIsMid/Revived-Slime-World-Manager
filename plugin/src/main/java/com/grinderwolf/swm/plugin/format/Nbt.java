package com.grinderwolf.swm.plugin.format;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal NBT reader and writer. Compounds are {@link Map}s, lists are {@link NbtList}s, and every other
 * tag is the matching Java type. Not depending on the server's own NBT classes keeps this version independent.
 */
public final class Nbt {

    public static final byte END = 0, BYTE = 1, SHORT = 2, INT = 3, LONG = 4, FLOAT = 5, DOUBLE = 6,
            BYTE_ARRAY = 7, STRING = 8, LIST = 9, COMPOUND = 10, INT_ARRAY = 11, LONG_ARRAY = 12;

    private static final int MAX_DEPTH = 512;

    private Nbt() {
    }

    public static Map<String, Object> read(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        byte type = in.readByte();

        if (type != COMPOUND) {
            throw new IOException("Root tag is not a compound, but of type " + type);
        }

        in.readUTF();

        try {
            return readCompound(in, 0);
        } catch (NegativeArraySizeException | IllegalArgumentException ex) {
            throw new IOException("Malformed NBT", ex);
        }
    }

    public static byte[] write(Map<String, Object> compound) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(4096);
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(COMPOUND);
        out.writeUTF("");
        writePayload(out, COMPOUND, compound);
        return bytes.toByteArray();
    }

    private static Map<String, Object> readCompound(DataInputStream in, int depth) throws IOException {
        Map<String, Object> compound = new LinkedHashMap<>();
        byte type;

        while ((type = in.readByte()) != END) {
            String name = in.readUTF();
            compound.put(name, readPayload(in, type, depth + 1));
        }

        return compound;
    }

    private static int readLength(DataInputStream in, int elementSize) throws IOException {
        int length = in.readInt();

        // The input is always an in-memory array, so available() is exact
        if (length < 0 || (long) length * elementSize > in.available()) {
            throw new IOException("Invalid array length " + length);
        }

        return length;
    }

    private static Object readPayload(DataInputStream in, byte type, int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new IOException("NBT is nested too deeply");
        }

        switch (type) {
            case BYTE:
                return in.readByte();
            case SHORT:
                return in.readShort();
            case INT:
                return in.readInt();
            case LONG:
                return in.readLong();
            case FLOAT:
                return in.readFloat();
            case DOUBLE:
                return in.readDouble();
            case BYTE_ARRAY: {
                byte[] array = new byte[readLength(in, 1)];
                in.readFully(array);
                return array;
            }
            case STRING:
                return in.readUTF();
            case LIST: {
                byte elementType = in.readByte();
                int size = in.readInt();
                NbtList list = new NbtList(elementType);

                if (size > 0 && elementType == END) {
                    throw new IOException("List without an element type");
                }

                for (int i = 0; i < size; i++) {
                    list.add(readPayload(in, elementType, depth + 1));
                }

                return list;
            }
            case COMPOUND:
                return readCompound(in, depth);
            case INT_ARRAY: {
                int[] array = new int[readLength(in, 4)];

                for (int i = 0; i < array.length; i++) {
                    array[i] = in.readInt();
                }

                return array;
            }
            case LONG_ARRAY: {
                long[] array = new long[readLength(in, 8)];

                for (int i = 0; i < array.length; i++) {
                    array[i] = in.readLong();
                }

                return array;
            }
            default:
                throw new IOException("Unknown NBT tag type " + type);
        }
    }

    private static byte typeOf(Object value) {
        if (value instanceof Byte) return BYTE;
        if (value instanceof Short) return SHORT;
        if (value instanceof Integer) return INT;
        if (value instanceof Long) return LONG;
        if (value instanceof Float) return FLOAT;
        if (value instanceof Double) return DOUBLE;
        if (value instanceof byte[]) return BYTE_ARRAY;
        if (value instanceof String) return STRING;
        if (value instanceof NbtList) return LIST;
        if (value instanceof Map) return COMPOUND;
        if (value instanceof int[]) return INT_ARRAY;
        if (value instanceof long[]) return LONG_ARRAY;

        throw new IllegalArgumentException("Not a NBT value: " + value);
    }

    private static void writePayload(DataOutput out, byte type, Object value) throws IOException {
        switch (type) {
            case BYTE:
                out.writeByte((Byte) value);
                break;
            case SHORT:
                out.writeShort((Short) value);
                break;
            case INT:
                out.writeInt((Integer) value);
                break;
            case LONG:
                out.writeLong((Long) value);
                break;
            case FLOAT:
                out.writeFloat((Float) value);
                break;
            case DOUBLE:
                out.writeDouble((Double) value);
                break;
            case BYTE_ARRAY:
                out.writeInt(((byte[]) value).length);
                out.write((byte[]) value);
                break;
            case STRING:
                out.writeUTF((String) value);
                break;
            case LIST: {
                NbtList list = (NbtList) value;
                out.writeByte(list.getElementType());
                out.writeInt(list.size());

                for (Object element : list) {
                    writePayload(out, list.getElementType(), element);
                }

                break;
            }
            case COMPOUND:
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                    byte entryType = typeOf(entry.getValue());
                    out.writeByte(entryType);
                    out.writeUTF((String) entry.getKey());
                    writePayload(out, entryType, entry.getValue());
                }

                out.writeByte(END);
                break;
            case INT_ARRAY:
                out.writeInt(((int[]) value).length);

                for (int element : (int[]) value) {
                    out.writeInt(element);
                }

                break;
            case LONG_ARRAY:
                out.writeInt(((long[]) value).length);

                for (long element : (long[]) value) {
                    out.writeLong(element);
                }

                break;
            default:
                throw new IOException("Unknown NBT tag type " + type);
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> compound(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    /**
     * Returns the first of the given keys which contains a list, or <code>null</code>.
     */
    public static NbtList list(Map<String, Object> compound, String... keys) {
        for (String key : keys) {
            Object value = compound.get(key);

            if (value instanceof NbtList) {
                return (NbtList) value;
            }
        }

        return null;
    }
}
