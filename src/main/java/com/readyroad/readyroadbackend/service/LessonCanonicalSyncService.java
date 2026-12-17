package com.readyroad.readyroadbackend.service;

import com.readyroad.readyroadbackend.dto.response.LessonImportResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Seeds missing lessons and reports drift without replacing published content.
 */
@Service
@ConditionalOnProperty(name = "app.lessons.sync-on-startup", havingValue = "true", matchIfMissing = true)
public class LessonCanonicalSyncService {

    private static final Logger log = LoggerFactory.getLogger(LessonCanonicalSyncService.class);

    private final LessonImportService lessonImportService;

    public LessonCanonicalSyncService(LessonImportService lessonImportService) {
        this.lessonImportService = lessonImportService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void syncLessonsFromCanonicalJson() {
        try {
            LessonImportResult result = lessonImportService.bootstrapFromClasspath();
            if (result.errors() == null || result.errors().isEmpty()) {
                log.info("Lesson bootstrap completed: {} created, {} existing, {} total",
                        result.created(), result.skipped(), result.totalInFile());
            } else {
                log.warn("Lesson bootstrap detected unresolved content conflicts: {}", result.errors());
            }
        } catch (Exception ex) {
            log.error("Canonical lessons sync failed", ex);
        }
    }
}
