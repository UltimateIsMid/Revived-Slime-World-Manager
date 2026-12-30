package com.grinderwolf.swm.api.world.properties.type;

import com.grinderwolf.swm.api.world.properties.SlimeProperty;

import java.util.Map;
import java.util.function.Function;

/**
 * A slime property of type string
 */
public class SlimePropertyString extends SlimeProperty<String> {

    public SlimePropertyString(String nbtName, String defaultValue) {
        super(nbtName, defaultValue);
    }

    public SlimePropertyString(String nbtName, String defaultValue, Function<String, Boolean> validator) {
        super(nbtName, defaultValue, validator);
    }

    @Override
    protected void writeValue(Map<String, Object> compound, String value) {
        compound.put(getNbtName(), value);
    }

    @Override
    protected String readValue(Object raw) {
        return raw instanceof String ? (String) raw : getDefaultValue();
    }
}
