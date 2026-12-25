package com.coursebooking.controller;

import com.coursebooking.dto.SearchSuggestionDto;
import com.coursebooking.exception.AccessDeniedBusinessException;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.SearchSuggestionService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST API trả gợi ý tìm kiếm nhanh (autocomplete) cho Tài khoản, Đơn hàng và Audit Log.
 */
@RestController
@RequestMapping("/api/search")
public class SearchSuggestionController {

    private final SearchSuggestionService searchSuggestionService;

    public SearchSuggestionController(SearchSuggestionService searchSuggestionService) {
        this.searchSuggestionService = searchSuggestionService;
    }

    @GetMapping("/suggestions")
    public ResponseEntity<List<SearchSuggestionDto>> suggest(
            @RequestParam String type,
            @RequestParam("q") String query,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String tab,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        try {
            return ResponseEntity.ok(searchSuggestionService.suggest(currentUser, type, query, scope, tab));
        } catch (AccessDeniedBusinessException ex) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
    }
}
