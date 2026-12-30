package com.grinderwolf.swm.api.world.properties;

import java.util.Map;
import java.util.function.Function;

/**
 * A property describing behavior of a slime world.
 */
public abstract class SlimeProperty<T> {

    private final String nbtName;
    private final T defaultValue;
    private final Function<T, Boolean> validator;

    protected SlimeProperty(String nbtName, T defaultValue) {
        this(nbtName, defaultValue, null);
    }

    protected SlimeProperty(String nbtName, T defaultValue, Function<T, Boolean> validator) {
        this.nbtName = nbtName;

        if (defaultValue != null && validator != null && !validator.apply(defaultValue)) {
            throw new IllegalArgumentException("Invalid default value for property " + nbtName + "! " + defaultValue);
        }

        this.defaultValue = defaultValue;
        this.validator = validator;
    }

    /**
     * Stores the value as a NBT-compatible object (a boxed number or a string).
     */
    protected abstract void writeValue(Map<String, Object> compound, T value);

    protected abstract T readValue(Object raw);

    public String getNbtName() {
        return nbtName;
    }

    public T getDefaultValue() {
        return defaultValue;
    }

    public Function<T, Boolean> getValidator() {
        return validator;
    }

    @Override
    public String toString() {
        return "SlimeProperty{nbtName='" + nbtName + "', defaultValue=" + defaultValue + '}';
    }
}
