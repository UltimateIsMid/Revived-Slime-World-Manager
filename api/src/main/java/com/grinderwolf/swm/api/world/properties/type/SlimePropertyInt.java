package com.grinderwolf.swm.api.world.properties.type;

import com.grinderwolf.swm.api.world.properties.SlimeProperty;

import java.util.Map;
import java.util.function.Function;

/**
 * A slime property of type integer
 */
public class SlimePropertyInt extends SlimeProperty<Integer> {

    public SlimePropertyInt(String nbtName, Integer defaultValue) {
        super(nbtName, defaultValue);
    }

    public SlimePropertyInt(String nbtName, Integer defaultValue, Function<Integer, Boolean> validator) {
        super(nbtName, defaultValue, validator);
    }

    @Override
    protected void writeValue(Map<String, Object> compound, Integer value) {
        compound.put(getNbtName(), value);
    }

    @Override
    protected Integer readValue(Object raw) {
        return raw instanceof Number ? (Integer) ((Number) raw).intValue() : getDefaultValue();
    }
}
