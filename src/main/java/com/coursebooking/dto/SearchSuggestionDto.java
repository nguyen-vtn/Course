package com.coursebooking.dto;

/**
 * Mục gợi ý tìm kiếm (autocomplete) an toàn chỉ chứa dữ liệu hiển thị cơ bản.
 */
public record SearchSuggestionDto(
        String label,
        String sublabel,
        String badge,
        String badgeTone,
        String value,
        String url) {
}
