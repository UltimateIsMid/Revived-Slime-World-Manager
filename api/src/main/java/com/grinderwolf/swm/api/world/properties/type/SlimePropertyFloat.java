package com.grinderwolf.swm.api.world.properties.type;

import com.grinderwolf.swm.api.world.properties.SlimeProperty;

import java.util.Map;
import java.util.function.Function;

/**
 * A slime property of type float
 */
public class SlimePropertyFloat extends SlimeProperty<Float> {

    public SlimePropertyFloat(String nbtName, Float defaultValue) {
        super(nbtName, defaultValue);
    }

    public SlimePropertyFloat(String nbtName, Float defaultValue, Function<Float, Boolean> validator) {
        super(nbtName, defaultValue, validator);
    }

    @Override
    protected void writeValue(Map<String, Object> compound, Float value) {
        compound.put(getNbtName(), value);
    }

    @Override
    protected Float readValue(Object raw) {
        return raw instanceof Number ? (Float) ((Number) raw).floatValue() : getDefaultValue();
    }
}
