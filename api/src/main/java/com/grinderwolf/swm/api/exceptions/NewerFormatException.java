package com.grinderwolf.swm.api.exceptions;

/**
 * Exception thrown when a world was stored with a newer
 * format, or a newer Minecraft version, than the one supported.
 */
public class NewerFormatException extends SlimeException {

    public NewerFormatException(byte version) {
        super("v" + version);
    }

    public NewerFormatException(String message) {
        super(message);
    }
}
