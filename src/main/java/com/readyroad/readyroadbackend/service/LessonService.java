package com.readyroad.readyroadbackend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.readyroad.readyroadbackend.domain.entity.Lesson;
import com.readyroad.readyroadbackend.domain.repository.LessonRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonVersionRepository;
import com.readyroad.readyroadbackend.dto.response.LessonDetailResponse;
import com.readyroad.readyroadbackend.dto.response.LessonResponse;
import com.readyroad.readyroadbackend.mapper.LessonMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class LessonService {

    private static final Logger log = LoggerFactory.getLogger(LessonService.class);

    private final LessonRepository lessonRepository;
    private final LessonMapper lessonMapper;
    private final LessonVersionRepository versionRepository;
    private final ObjectMapper objectMapper;

    public LessonService(LessonRepository lessonRepository, LessonMapper lessonMapper,
            LessonVersionRepository versionRepository, ObjectMapper objectMapper) {
        this.lessonRepository = lessonRepository;
        this.lessonMapper = lessonMapper;
        this.versionRepository = versionRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * All active lessons ordered by displayOrder (summary only, no pages).
     */
    public List<LessonResponse> getAllActiveLessons() {
        return lessonRepository.findAllByIsActiveTrueOrderByDisplayOrderAsc()
                .stream()
                .map(lessonMapper::toResponse)
                .collect(Collectors.toList());
    }

    /**
     * Single lesson with all pages.
     *
     * @param idOrCode numeric DB id as string OR lessonCode like "les-0"
     */
    public LessonDetailResponse getLessonByIdOrCode(String idOrCode) {
        Lesson lesson;

        try {
            Long id = Long.parseLong(idOrCode);

            lesson = lessonRepository.findById(id)
                    .filter(candidate ->
                            Boolean.TRUE.equals(candidate.getIsActive()))
                    .orElseThrow(() ->
                            new ResponseStatusException(
                                    HttpStatus.NOT_FOUND,
                                    "Lesson not found: " + idOrCode));

        } catch (NumberFormatException e) {

            lesson = lessonRepository.findByLessonCode(idOrCode)
                    .filter(candidate ->
                            Boolean.TRUE.equals(candidate.getIsActive()))
                    .orElseThrow(() ->
                            new ResponseStatusException(
                                    HttpStatus.NOT_FOUND,
                                    "Lesson not found: " + idOrCode));
        }

        return lessonMapper.toDetailResponse(lesson, resolvePublishedSeo(lesson));
    }

    private Map<String, Map<String, String>> resolvePublishedSeo(Lesson lesson) {
        var latest = versionRepository.findTopByLesson_IdOrderByVersionNumberDesc(lesson.getId());
        if (latest.isEmpty()) {
            log.warn("Lesson {} has no published CMS version; public SEO falls back", lesson.getLessonCode());
            return Map.of();
        }
        JsonNode published = latest.get().getDocument();
        if (!LessonBaselineDocumentFactory.matchesPublishedContent(objectMapper, lesson, published)) {
            log.warn("Lesson {} public content differs from published version {}; public SEO falls back",
                    lesson.getLessonCode(), latest.get().getVersionNumber());
            return Map.of();
        }

        JsonNode seo = published.path("seo");
        if (!seo.isObject()) {
            return Map.of();
        }
        Map<String, Map<String, String>> localized = new LinkedHashMap<>();
        for (String language : List.of("ar", "nl", "fr", "en")) {
            JsonNode fields = seo.path(language);
            if (!fields.isObject()) {
                continue;
            }
            Map<String, String> valid = new LinkedHashMap<>();
            if (LessonBaselineDocumentFactory.isValidSeoText(fields.get("title"),
                    LessonBaselineDocumentFactory.SEO_TITLE_MAX_LENGTH)) {
                valid.put("title", fields.get("title").textValue());
            }
            if (LessonBaselineDocumentFactory.isValidSeoText(fields.get("description"),
                    LessonBaselineDocumentFactory.SEO_DESCRIPTION_MAX_LENGTH)) {
                valid.put("description", fields.get("description").textValue());
            }
            if (!valid.isEmpty()) {
                localized.put(language, Map.copyOf(valid));
            }
        }
        return Map.copyOf(localized);
    }

    /**
     * Search active lessons by query string.
     */
    public List<LessonResponse> searchLessons(String query) {
        if (query == null || query.trim().isEmpty()) {
            return getAllActiveLessons();
        }
        return lessonRepository.searchLessons(query.trim())
                .stream()
                .map(lessonMapper::toResponse)
                .collect(Collectors.toList());
    }

    /**
     * Total number of active lessons.
     */
    public long countActiveLessons() {
        return lessonRepository.countByIsActiveTrue();
    }
}
