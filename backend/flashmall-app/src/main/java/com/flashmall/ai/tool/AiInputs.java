package com.flashmall.ai.tool;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class AiInputs {

    private AiInputs() {
    }

    public static String string(Map<String, Object> input, String key) {
        if (input == null || input.get(key) == null) {
            return null;
        }
        String value = String.valueOf(input.get(key)).trim();
        return value.isEmpty() ? null : value;
    }

    public static Long longValue(Map<String, Object> input, String key) {
        if (input == null || input.get(key) == null) {
            return null;
        }
        Object value = input.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public static Integer intValue(Map<String, Object> input, String key) {
        Long value = longValue(input, key);
        return value == null ? null : value.intValue();
    }

    public static Boolean boolValue(Map<String, Object> input, String key) {
        if (input == null || input.get(key) == null) {
            return null;
        }
        Object value = input.get(key);
        if (value instanceof Boolean bool) {
            return bool;
        }
        return Boolean.parseBoolean(String.valueOf(value).trim());
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> mapList(Map<String, Object> input, String key) {
        if (input == null || !(input.get(key) instanceof List<?> raw)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : raw) {
            if (item instanceof Map<?, ?> map) {
                result.add((Map<String, Object>) map);
            }
        }
        return result;
    }

    public static BigDecimal decimalValue(Map<String, Object> input, String key) {
        if (input == null || input.get(key) == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(input.get(key)).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
