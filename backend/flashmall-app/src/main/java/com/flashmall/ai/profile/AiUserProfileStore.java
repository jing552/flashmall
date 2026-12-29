package com.flashmall.ai.profile;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class AiUserProfileStore {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public AiUserProfileStore(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    private final RowMapper<AiUserProfile> mapper = (rs, rowNum) -> new AiUserProfile(
            rs.getLong("user_id"),
            parseList(rs.getString("preferred_categories")),
            rs.getBigDecimal("budget_min"),
            rs.getBigDecimal("budget_max"),
            parseList(rs.getString("preferred_brands")),
            rs.getString("preferred_specs"),
            rs.getString("communication_style"),
            rs.getString("after_sales_preference"),
            rs.getObject("preferred_address_id", Long.class),
            toLocal(rs.getTimestamp("updated_at")));

    public Optional<AiUserProfile> findByUserId(long userId) {
        List<AiUserProfile> rows = jdbcTemplate.query(
                "SELECT * FROM ai_user_profiles WHERE user_id = ?", mapper, userId);
        return rows.stream().findFirst();
    }

    public void upsert(AiUserProfile profile) {
        jdbcTemplate.update("INSERT INTO ai_user_profiles (user_id, preferred_categories, budget_min, budget_max, "
                        + "preferred_brands, preferred_specs, communication_style, after_sales_preference, "
                        + "preferred_address_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON DUPLICATE KEY UPDATE preferred_categories = VALUES(preferred_categories), "
                        + "budget_min = VALUES(budget_min), budget_max = VALUES(budget_max), "
                        + "preferred_brands = VALUES(preferred_brands), preferred_specs = VALUES(preferred_specs), "
                        + "communication_style = VALUES(communication_style), "
                        + "after_sales_preference = VALUES(after_sales_preference), "
                        + "preferred_address_id = VALUES(preferred_address_id)",
                profile.userId(), toJson(profile.preferredCategories()), profile.budgetMin(), profile.budgetMax(),
                toJson(profile.preferredBrands()), profile.preferredSpecs(), profile.communicationStyle(),
                profile.afterSalesPreference(), profile.preferredAddressId());
    }

    public void deleteByUserId(long userId) {
        jdbcTemplate.update("DELETE FROM ai_user_profiles WHERE user_id = ?", userId);
    }

    private List<String> parseList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> value = objectMapper.readValue(json, STRING_LIST);
            return value == null ? List.of() : value;
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private String toJson(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? List.of() : values);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize profile list", ex);
        }
    }

    private static LocalDateTime toLocal(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}
