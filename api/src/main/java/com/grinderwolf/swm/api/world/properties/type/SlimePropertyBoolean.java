package com.grinderwolf.swm.api.world.properties.type;

import com.grinderwolf.swm.api.world.properties.SlimeProperty;

import java.util.Map;
import java.util.function.Function;

/**
 * A slime property of type boolean
 */
public class SlimePropertyBoolean extends SlimeProperty<Boolean> {

    public SlimePropertyBoolean(String nbtName, Boolean defaultValue) {
        super(nbtName, defaultValue);
    }

    public SlimePropertyBoolean(String nbtName, Boolean defaultValue, Function<Boolean, Boolean> validator) {
        super(nbtName, defaultValue, validator);
    }

    @Override
    protected void writeValue(Map<String, Object> compound, Boolean value) {
        compound.put(getNbtName(), (byte) (value ? 1 : 0));
    }

    @Override
    protected Boolean readValue(Object raw) {
        return raw instanceof Number ? (Boolean) (((Number) raw).byteValue() == 1) : getDefaultValue();
    }
}
