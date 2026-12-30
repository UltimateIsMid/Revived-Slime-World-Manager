package com.grinderwolf.swm.plugin.format;

import java.util.ArrayList;
import java.util.List;

/**
 * An NBT list, which remembers the type of its elements even if it's empty.
 */
public final class NbtList extends ArrayList<Object> {

    private final byte elementType;

    public NbtList(byte elementType) {
        this.elementType = elementType;
    }

    public NbtList(byte elementType, List<?> elements) {
        super(elements);
        this.elementType = elementType;
    }

    public byte getElementType() {
        return elementType;
    }
}
