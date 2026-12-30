package com.grinderwolf.swm.plugin.format;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;

/**
 * Decoder for the block stream written by lz4-java, which 1.20.5+ servers use
 * for region files if <code>region-file-compression</code> is set to <code>lz4</code>.
 */
final class Lz4Block {

    private static final long MAGIC = 0x4C5A34426C6F636BL; // "LZ4Block"

    private Lz4Block() {
    }

    static byte[] decompress(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length * 4);

        while (in.available() > 0) {
            if (in.readLong() != MAGIC) {
                throw new IOException("Invalid LZ4 block header");
            }

            int method = in.readUnsignedByte() & 0xF0;
            int compressedLength = Integer.reverseBytes(in.readInt());
            int length = Integer.reverseBytes(in.readInt());
            in.readInt(); // xxHash checksum

            if (length == 0) {
                break;
            }

            if (compressedLength < 0 || compressedLength > in.available() || length < 0 || length > 1 << 25) {
                throw new IOException("Invalid LZ4 block length");
            }

            byte[] block = new byte[compressedLength];
            in.readFully(block);
            out.write(method == 0x10 ? block : decompressBlock(block, length));
        }

        return out.toByteArray();
    }

    private static byte[] decompressBlock(byte[] in, int length) throws IOException {
        byte[] out = new byte[length];
        int i = 0;
        int o = 0;

        try {
            while (true) {
                int token = in[i++] & 0xFF;
                int literals = token >>> 4;

                if (literals == 15) {
                    int b;

                    do {
                        b = in[i++] & 0xFF;
                        literals += b;
                    } while (b == 255);
                }

                System.arraycopy(in, i, out, o, literals);
                i += literals;
                o += literals;

                if (i == in.length) {
                    break;
                }

                int offset = (in[i++] & 0xFF) | (in[i++] & 0xFF) << 8;
                int match = token & 0xF;

                if (match == 15) {
                    int b;

                    do {
                        b = in[i++] & 0xFF;
                        match += b;
                    } while (b == 255);
                }

                if (offset == 0) {
                    throw new IOException("Invalid LZ4 match offset");
                }

                for (int end = o + match + 4; o < end; o++) {
                    out[o] = out[o - offset];
                }
            }
        } catch (IndexOutOfBoundsException ex) {
            throw new IOException("Corrupted LZ4 block", ex);
        }

        if (o != length) {
            throw new IOException("Unexpected LZ4 block length");
        }

        return out;
    }
}
