package com.grinderwolf.swm.api.world.properties.type;

import com.grinderwolf.swm.api.world.properties.SlimeProperty;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A slime property that assigns values to names, stored as <code>name=value;name=value</code>.
 * Neither names nor values can contain <code>=</code> or <code>;</code>.
 */
public class SlimePropertyStringMap extends SlimeProperty<Map<String, String>> {

    public SlimePropertyStringMap(String nbtName) {
        super(nbtName, Collections.emptyMap(), SlimePropertyStringMap::isValid);
    }

    private static boolean isValid(Map<String, String> values) {
        return values.entrySet().stream().allMatch(entry -> !entry.getKey().isEmpty() && isValid(entry.getKey()) && isValid(entry.getValue()));
    }

    private static boolean isValid(String text) {
        return text.indexOf('=') < 0 && text.indexOf(';') < 0;
    }

    @Override
    protected void writeValue(Map<String, Object> compound, Map<String, String> value) {
        StringBuilder text = new StringBuilder();

        for (Map.Entry<String, String> entry : value.entrySet()) {
            text.append(text.length() == 0 ? "" : ";").append(entry.getKey()).append('=').append(entry.getValue());
        }

        compound.put(getNbtName(), text.toString());
    }

    @Override
    protected Map<String, String> readValue(Object raw) {
        Map<String, String> values = new LinkedHashMap<>();

        if (raw instanceof String) {
            for (String entry : ((String) raw).split(";")) {
                int separator = entry.indexOf('=');

                if (separator > 0) {
                    values.put(entry.substring(0, separator), entry.substring(separator + 1));
                }
            }
        }

        return values;
    }
}
