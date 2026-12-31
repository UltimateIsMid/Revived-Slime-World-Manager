package com.grinderwolf.swm.api.world.properties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A Property Map object. Can be used by several threads at once, because worlds are stored in the background.
 */
public class SlimePropertyMap {

    private final Map<String, Object> properties;

    public SlimePropertyMap() {
        this(new LinkedHashMap<>());
    }

    private SlimePropertyMap(Map<String, Object> properties) {
        this.properties = properties;
    }

    /**
     * Return the current value of the given property, or its default if it is not set.
     */
    public synchronized <T> T getValue(SlimeProperty<T> property) {
        Object raw = properties.get(property.getNbtName());
        return raw == null ? property.getDefaultValue() : property.readValue(raw);
    }

    /**
     * Update the value of the given property.
     *
     * @throws IllegalArgumentException if the value fails validation.
     */
    public synchronized <T> void setValue(SlimeProperty<T> property, T value) {
        if (property.getValidator() != null && !property.getValidator().apply(value)) {
            throw new IllegalArgumentException("'" + value + "' is not a valid property value.");
        }

        property.writeValue(properties, value);
    }

    /**
     * Copies all values from the specified {@link SlimePropertyMap}.
     * If the same property has different values on both maps, the one
     * on the providen map will be used.
     */
    public void merge(SlimePropertyMap propertyMap) {
        Map<String, Object> values = propertyMap.toMap();

        synchronized (this) {
            properties.putAll(values);
        }
    }

    /**
     * Returns an independent copy of this map.
     */
    public SlimePropertyMap copy() {
        return new SlimePropertyMap(toMap());
    }

    /**
     * Returns a copy of the raw values, keyed by {@link SlimeProperty#getNbtName()}.
     */
    public synchronized Map<String, Object> toMap() {
        return new LinkedHashMap<>(properties);
    }

    /**
     * Creates a property map from the raw values returned by {@link #toMap()}.
     */
    public static SlimePropertyMap fromMap(Map<String, Object> values) {
        return new SlimePropertyMap(new LinkedHashMap<>(values));
    }

    @Override
    public synchronized String toString() {
        return "SlimePropertyMap" + properties;
    }
}
