package com.grinderwolf.swm.plugin.format;

import com.github.luben.zstd.ZstdInputStream;
import com.github.luben.zstd.ZstdOutputStream;
import com.grinderwolf.swm.api.exceptions.CorruptedWorldException;
import com.grinderwolf.swm.api.exceptions.NewerFormatException;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.SortedMap;

/**
 * Reads and writes worlds. See FORMAT.md for the layout.
 */
public final class SnapshotCodec {

    private static final int MAGIC = 0x5253574D; // "RSWM"
    private static final byte VERSION = 1;

    private SnapshotCodec() {
    }

    public static byte[] encode(WorldSnapshot snapshot, int compressionLevel) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
        DataOutputStream header = new DataOutputStream(bytes);
        header.writeInt(MAGIC);
        header.writeByte(VERSION);
        header.writeInt(snapshot.getDataVersion());

        ZstdOutputStream zstd = new ZstdOutputStream(bytes, compressionLevel);
        zstd.setChecksum(true);

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(zstd, 64 * 1024))) {
            writeBytes(out, Nbt.write(snapshot.getExtra()));
            out.writeByte(WorldSnapshot.FOLDERS.length);

            for (String folder : WorldSnapshot.FOLDERS) {
                SortedMap<Long, byte[]> chunks = snapshot.getChunks(folder);
                out.writeUTF(folder);
                out.writeInt(chunks.size());

                for (Map.Entry<Long, byte[]> chunk : chunks.entrySet()) {
                    out.writeInt(WorldSnapshot.keyX(chunk.getKey()));
                    out.writeInt(WorldSnapshot.keyZ(chunk.getKey()));
                    writeBytes(out, chunk.getValue());
                }
            }
        }

        return bytes.toByteArray();
    }

    public static WorldSnapshot decode(String worldName, byte[] data) throws CorruptedWorldException, NewerFormatException {
        try {
            if (LegacySlimeReader.isLegacy(data)) {
                return LegacySlimeReader.read(data);
            }

            DataInputStream header = new DataInputStream(new ByteArrayInputStream(data));

            if (header.readInt() != MAGIC) {
                throw new IOException("Not a slime world");
            }

            byte version = header.readByte();

            if (version > VERSION) {
                throw new NewerFormatException(version);
            }

            int dataVersion = header.readInt();

            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new ZstdInputStream(header), 64 * 1024))) {
                WorldSnapshot snapshot = new WorldSnapshot(dataVersion, Nbt.read(readBytes(in)));
                int folders = in.readByte();

                for (int i = 0; i < folders; i++) {
                    String folder = in.readUTF();
                    SortedMap<Long, byte[]> chunks = snapshot.getChunks(folder);

                    if (chunks == null) {
                        throw new IOException("Unknown folder " + folder);
                    }

                    int count = in.readInt();

                    for (int j = 0; j < count; j++) {
                        int x = in.readInt();
                        int z = in.readInt();
                        chunks.put(WorldSnapshot.key(x, z), readBytes(in));
                    }
                }

                // Reach the end of the frame, so its checksum is verified
                if (in.read() != -1) {
                    throw new IOException("Unexpected trailing data");
                }

                return snapshot;
            }
        } catch (IOException | RuntimeException ex) {
            throw new CorruptedWorldException(worldName, ex);
        }
    }

    private static void writeBytes(DataOutputStream out, byte[] bytes) throws IOException {
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static byte[] readBytes(DataInputStream in) throws IOException {
        int length = in.readInt();

        if (length < 0) {
            throw new IOException("Negative length");
        }

        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return bytes;
    }
}
