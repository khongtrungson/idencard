package com.sso.storage.sqlite;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Collections;
import java.util.Map;

/**
 * Shared JSON serializer/deserializer for flexible attribute and metadata maps stored in SQLite.
 */
final class JsonMapCodec {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    JsonMapCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    String toJson(Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize map to JSON", ex);
        }
    }

    Map<String, Object> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json, MAP_TYPE);
            return parsed != null ? Collections.unmodifiableMap(parsed) : Map.of();
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize JSON to map", ex);
        }
    }
}
