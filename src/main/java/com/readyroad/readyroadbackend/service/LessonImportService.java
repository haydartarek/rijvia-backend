package com.readyroad.readyroadbackend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.readyroad.readyroadbackend.domain.entity.Lesson;
import com.readyroad.readyroadbackend.domain.entity.LessonPage;
import com.readyroad.readyroadbackend.domain.entity.LessonMediaAsset;
import com.readyroad.readyroadbackend.domain.enums.LessonMediaStorageProvider;
import com.readyroad.readyroadbackend.domain.repository.LessonMediaAssetRepository;
import com.readyroad.readyroadbackend.domain.entity.LessonVersion;
import com.readyroad.readyroadbackend.domain.repository.LessonRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonVersionRepository;
import com.readyroad.readyroadbackend.dto.response.LessonImportResult;
import com.readyroad.readyroadbackend.dto.response.LessonImportResult.LessonImportItem;
import com.readyroad.readyroadbackend.util.DrivingTextSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Service responsible for importing lessons from lessons_content.json into the
 * database.
 * <p>
 * Supports:
 * <ul>
 * <li>Validation of JSON structure</li>
 * <li>Preview / dry-run (no DB writes)</li>
 * <li>Execute (upsert into DB)</li>
 * <li>Idempotent re-imports</li>
 * </ul>
 */
@Service
public class LessonImportService {

    private static final Logger log = LoggerFactory.getLogger(LessonImportService.class);
    private static final String CANONICAL_LESSONS_RESOURCE = "data/lessons_content.json";

    private final LessonRepository lessonRepository;
    private final LessonVersionRepository versionRepository;
    private final ObjectMapper objectMapper;
    private final LessonMediaAssetRepository mediaRepository;

    public LessonImportService(
            LessonRepository lessonRepository,
            LessonVersionRepository versionRepository,
            ObjectMapper objectMapper, LessonMediaAssetRepository mediaRepository) {
        this.lessonRepository = lessonRepository;
        this.versionRepository = versionRepository;
        this.objectMapper = objectMapper;
        this.mediaRepository = mediaRepository;
    }

    // ═══════════════════════════════════════════════════════════
    // Public entry points
    // ═══════════════════════════════════════════════════════════

    /**
     * Preview import without writing to DB.
     */
    public LessonImportResult preview(InputStream jsonStream) {
        return doImport(jsonStream, ImportMode.PREVIEW, false);
    }

    /**
     * Execute the import: upsert all lessons into the DB.
     */
    @Transactional
    public LessonImportResult execute(InputStream jsonStream) {
        return doImport(jsonStream, ImportMode.UPSERT, false);
    }

    /**
     * Import from the single bundled canonical resource.
     */
    @Transactional
    public LessonImportResult importFromClasspath() {
        InputStream is = getClass().getClassLoader().getResourceAsStream(CANONICAL_LESSONS_RESOURCE);
        if (is == null) {
            return new LessonImportResult(false, 0, 0, 0, 0,
                    List.of(CANONICAL_LESSONS_RESOURCE + " not found on classpath"), List.of());
        }
        return doImport(is, ImportMode.UPSERT, true);
    }

    /** Startup-only path: seed missing lessons and inspect existing published content. */
    @Transactional
    public LessonImportResult bootstrapFromClasspath() {
        InputStream is = getClass().getClassLoader().getResourceAsStream(CANONICAL_LESSONS_RESOURCE);
        if (is == null) {
            return new LessonImportResult(false, 0, 0, 0, 0,
                    List.of(CANONICAL_LESSONS_RESOURCE + " not found on classpath"), List.of());
        }
        return doImport(is, ImportMode.BOOTSTRAP, true);
    }

    // ═══════════════════════════════════════════════════════════
    // Core import logic
    // ═══════════════════════════════════════════════════════════

    private LessonImportResult doImport(InputStream jsonStream, ImportMode mode, boolean bundled) {
        boolean dryRun = mode == ImportMode.PREVIEW;
        List<String> errors = new ArrayList<>();
        List<LessonImportItem> items = new ArrayList<>();
        Set<String> bootstrapCodes = new HashSet<>();
        int created = 0, updated = 0, skipped = 0;

        JsonNode root;
        try {
            root = objectMapper.readTree(jsonStream);
        } catch (Exception e) {
            log.error("Failed to parse lessons JSON", e);
            return new LessonImportResult(dryRun, 0, 0, 0, 0,
                    List.of("Invalid JSON: " + e.getMessage()), List.of());
        }

        JsonNode lessonsNode = root.path("lessons");
        if (!lessonsNode.isArray()) {
            return new LessonImportResult(dryRun, 0, 0, 0, 0,
                    List.of("JSON must contain a top-level \"lessons\" array"), List.of());
        }

        int totalInFile = lessonsNode.size();

        for (int i = 0; i < lessonsNode.size(); i++) {
            JsonNode node = lessonsNode.get(i);
            String lessonCode = textOr(node, "id", null);
            if (lessonCode == null || lessonCode.isBlank()) {
                errors.add("Lesson at index " + i + " has no 'id' field");
                items.add(new LessonImportItem("?", "?", "ERROR", "Missing 'id'"));
                continue;
            }

            String titleEn = textOr(node, "title_en", textOr(node, "title", ""));

            // Validate required fields
            List<String> fieldErrors = validateLesson(node, i);
            JsonNode textPolicy = node.get("textPolicy");
            boolean reviewedExact = bundled && textPolicy != null
                    && textPolicy.isTextual() && "REVIEWED_EXACT".equals(textPolicy.textValue());
            if (textPolicy != null && !reviewedExact) {
                fieldErrors.add("Lesson " + lessonCode
                        + ": textPolicy REVIEWED_EXACT is allowed only for the bundled canonical resource");
            }
            if (reviewedExact) {
                fieldErrors.addAll(validateReviewedText(node, lessonCode));
                if (mode != ImportMode.BOOTSTRAP) {
                    fieldErrors.addAll(validateBootstrapLesson(node, lessonCode));
                }
            }
            if (mode == ImportMode.BOOTSTRAP) {
                fieldErrors.addAll(validateBootstrapLesson(node, lessonCode));
                if (!bootstrapCodes.add(lessonCode)) {
                    fieldErrors.add("Duplicate bootstrap lesson code: " + lessonCode);
                }
            }
            fieldErrors.addAll(validateBootstrapMedia(node, lessonCode, reviewedExact));
            if (!fieldErrors.isEmpty()) {
                errors.addAll(fieldErrors);
                items.add(new LessonImportItem(lessonCode, titleEn, "ERROR",
                        String.join("; ", fieldErrors)));
                continue;
            }

            try {
                if (mode != ImportMode.BOOTSTRAP) {
                    Optional<Lesson> existing = lessonRepository.findByLessonCode(lessonCode);
                    if (existing.isPresent() && !matchesCanonicalLesson(
                            existing.get(), buildCanonicalLesson(node, lessonCode, i, reviewedExact))) {
                        String conflict = "Lesson " + lessonCode
                                + ": existing content changes require CMS publication; manual import is restricted";
                        errors.add(conflict);
                        items.add(new LessonImportItem(lessonCode, titleEn, "CONFLICT", conflict));
                        continue;
                    }
                }
                if (mode == ImportMode.BOOTSTRAP) {
                    Optional<Lesson> existing = lessonRepository.findByLessonCode(lessonCode);
                    if (existing.isEmpty()) {
                        upsertLesson(node, lessonCode, i, reviewedExact);
                        ensureBaselineVersion(lessonCode);
                        created++;
                        items.add(new LessonImportItem(lessonCode, titleEn, "CREATED", "Bootstrap"));
                    } else {
                        List<String> conflicts = inspectExistingLesson(existing.get(),
                                buildCanonicalLesson(node, lessonCode, i, reviewedExact));
                        if (conflicts.isEmpty()) {
                            skipped++;
                            items.add(new LessonImportItem(lessonCode, titleEn, "SKIPPED", "Published content matches bootstrap"));
                        } else {
                            errors.addAll(conflicts);
                            items.add(new LessonImportItem(lessonCode, titleEn, "CONFLICT", String.join("; ", conflicts)));
                        }
                    }
                } else if (dryRun) {
                    ImportAction action = previewAction(node, lessonCode, i, reviewedExact);
                    items.add(new LessonImportItem(lessonCode, titleEn, action.name(), "Preview"));
                    if (action == ImportAction.CREATED)
                        created++;
                    else if (action == ImportAction.UPDATED)
                        updated++;
                    else
                        skipped++;
                } else {
                    ImportAction action = upsertLesson(node, lessonCode, i, reviewedExact);
                    ensureBaselineVersion(lessonCode);
                    items.add(new LessonImportItem(lessonCode, titleEn, action.name(), "OK"));
                    if (action == ImportAction.CREATED)
                        created++;
                    else if (action == ImportAction.UPDATED)
                        updated++;
                    else
                        skipped++;
                }
            } catch (Exception e) {
                log.error("Error importing lesson {} at index {}", lessonCode, i, e);
                if (mode != ImportMode.PREVIEW) {
                    throw new IllegalStateException("Lesson " + lessonCode
                            + " import failed: " + e.getMessage(), e);
                }
                errors.add("Lesson " + lessonCode + ": " + e.getMessage());
                items.add(new LessonImportItem(lessonCode, titleEn, "ERROR", e.getMessage()));
            }
        }

        log.info("Lesson import {} complete: {} created, {} updated, {} skipped, {} errors (total in file: {})",
                mode, created, updated, skipped, errors.size(), totalInFile);

        return new LessonImportResult(dryRun, created, updated, skipped, totalInFile, errors, items);
    }

    // ═══════════════════════════════════════════════════════════
    // Upsert a single lesson + its pages
    // ═══════════════════════════════════════════════════════════

    private ImportAction previewAction(JsonNode node, String lessonCode, int index, boolean reviewedExact) {
        Optional<Lesson> existing = lessonRepository.findByLessonCode(lessonCode);
        if (existing.isEmpty()) {
            return ImportAction.CREATED;
        }
        return matchesCanonicalLesson(existing.get(), buildCanonicalLesson(node, lessonCode, index, reviewedExact))
                ? ImportAction.SKIPPED
                : ImportAction.UPDATED;
    }

    private ImportAction upsertLesson(JsonNode node, String lessonCode, int index, boolean reviewedExact) {
        Optional<Lesson> existing = lessonRepository.findByLessonCode(lessonCode);
        boolean isNew = existing.isEmpty();
        Lesson canonical = buildCanonicalLesson(node, lessonCode, index, reviewedExact);

        if (!isNew) {
            if (matchesCanonicalLesson(existing.get(), canonical)) {
                return ImportAction.SKIPPED;
            }
            throw new IllegalStateException("Existing lesson content cannot be replaced by import: " + lessonCode);
        }

        Lesson lesson = new Lesson();
        copyLessonFields(canonical, lesson);

        for (LessonPage canonicalPage : canonical.getPages()) {
            LessonPage copiedPage = copyPage(canonicalPage);
            lesson.addPage(copiedPage);
        }
        lesson = lessonRepository.saveAndFlush(lesson);
        if (reviewedExact && node.has("bootstrapMedia")) {
            seedReviewedMedia(lesson, node.path("bootstrapMedia"));
        }
        return ImportAction.CREATED;
    }

    /**
     * The admin lesson editor requires every lesson to have a CMS version.
     * Lessons created by this importer have none, which makes the admin lesson
     * list fail, so a baseline version 1 is stored when it is missing. Lessons
     * that already have a version (for example CMS-edited ones) are never touched.
     */
    private void ensureBaselineVersion(String lessonCode) {
        Optional<Lesson> saved = lessonRepository.findByLessonCode(lessonCode);

        if (saved.isEmpty() || saved.get().getId() == null) {
            return;
        }

        Lesson lesson = saved.get();

        if (versionRepository.findTopByLesson_IdOrderByVersionNumberDesc(lesson.getId()).isPresent()) {
            return;
        }

        versionRepository.saveAndFlush(
                LessonVersion.baseline(
                        lesson,
                        1,
                        LessonBaselineDocumentFactory.create(objectMapper, lesson),
                        "Imported lesson baseline"));

        log.info("Created baseline CMS version for imported lesson {}", lessonCode);
    }

    private Lesson buildCanonicalLesson(JsonNode node, String lessonCode, int index, boolean reviewedExact) {
        Lesson lesson = new Lesson();
        lesson.setLessonCode(lessonCode);
        lesson.setTitleNl(localizedText(node, "title_nl", "title", "NL", reviewedExact, false));
        lesson.setTitleEn(localizedText(node, "title_en", "title", "EN", reviewedExact, false));
        lesson.setTitleFr(localizedText(node, "title_fr", "title", "FR", reviewedExact, false));
        lesson.setTitleAr(localizedText(node, "title_ar", "title", "AR", reviewedExact, false));
        lesson.setDescriptionNl(localizedText(node, "description_nl", "description", "NL", reviewedExact, true));
        lesson.setDescriptionEn(localizedText(node, "description_en", "description", "EN", reviewedExact, true));
        lesson.setDescriptionFr(localizedText(node, "description_fr", "description", "FR", reviewedExact, true));
        lesson.setDescriptionAr(localizedText(node, "description_ar", "description", "AR", reviewedExact, true));
        lesson.setIcon(node.has("icon") && node.get("icon").isNull()
                ? null : textOr(node, "icon", "📖"));
        lesson.setDisplayOrder(index + 1);
        lesson.setIsActive(true);

        JsonNode pagesNode = node.path("pages");
        int pageCount = pagesNode.isArray() ? pagesNode.size() : 0;
        lesson.setEstimatedMinutes(intOr(node, "estimatedMinutes", Math.max(5, pageCount * 3)));
        if (pagesNode.isArray()) {
            for (int p = 0; p < pagesNode.size(); p++) {
                JsonNode pageNode = pagesNode.get(p);
                LessonPage page = new LessonPage();
                page.setPageNumber(intOr(pageNode, "pageNumber", p + 1));
                page.setTitleNl(localizedText(pageNode, "title_nl", "title", "NL", reviewedExact, false));
                page.setTitleEn(localizedText(pageNode, "title_en", "title", "EN", reviewedExact, false));
                page.setTitleFr(localizedText(pageNode, "title_fr", "title", "FR", reviewedExact, false));
                page.setTitleAr(localizedText(pageNode, "title_ar", "title", "AR", reviewedExact, false));
                page.setContentNl(localizedText(pageNode, "content_nl", "content", "NL", reviewedExact, true));
                page.setContentEn(localizedText(pageNode, "content_en", "content", "EN", reviewedExact, true));
                page.setContentFr(localizedText(pageNode, "content_fr", "content", "FR", reviewedExact, true));
                page.setContentAr(localizedText(pageNode, "content_ar", "content", "AR", reviewedExact, true));
                lesson.addPage(page);
            }
        }
        return lesson;
    }

    private void copyLessonFields(Lesson source, Lesson target) {
        target.setLessonCode(source.getLessonCode());
        target.setTitleNl(source.getTitleNl());
        target.setTitleEn(source.getTitleEn());
        target.setTitleFr(source.getTitleFr());
        target.setTitleAr(source.getTitleAr());
        target.setDescriptionNl(source.getDescriptionNl());
        target.setDescriptionEn(source.getDescriptionEn());
        target.setDescriptionFr(source.getDescriptionFr());
        target.setDescriptionAr(source.getDescriptionAr());
        target.setIcon(source.getIcon());
        target.setDisplayOrder(source.getDisplayOrder());
        target.setEstimatedMinutes(source.getEstimatedMinutes());
        target.setIsActive(source.getIsActive());
    }

    private LessonPage copyPage(LessonPage source) {
        LessonPage target = new LessonPage();
        target.setPageNumber(source.getPageNumber());
        target.setTitleNl(source.getTitleNl());
        target.setTitleEn(source.getTitleEn());
        target.setTitleFr(source.getTitleFr());
        target.setTitleAr(source.getTitleAr());
        target.setContentNl(source.getContentNl());
        target.setContentEn(source.getContentEn());
        target.setContentFr(source.getContentFr());
        target.setContentAr(source.getContentAr());
        return target;
    }

    private boolean matchesCanonicalLesson(Lesson existing, Lesson canonical) {
        if (!Objects.equals(existing.getLessonCode(), canonical.getLessonCode())
                || !Objects.equals(existing.getTitleNl(), canonical.getTitleNl())
                || !Objects.equals(existing.getTitleEn(), canonical.getTitleEn())
                || !Objects.equals(existing.getTitleFr(), canonical.getTitleFr())
                || !Objects.equals(existing.getTitleAr(), canonical.getTitleAr())
                || !Objects.equals(existing.getDescriptionNl(), canonical.getDescriptionNl())
                || !Objects.equals(existing.getDescriptionEn(), canonical.getDescriptionEn())
                || !Objects.equals(existing.getDescriptionFr(), canonical.getDescriptionFr())
                || !Objects.equals(existing.getDescriptionAr(), canonical.getDescriptionAr())
                || !Objects.equals(existing.getIcon(), canonical.getIcon())
                || !Objects.equals(existing.getDisplayOrder(), canonical.getDisplayOrder())
                || !Objects.equals(existing.getEstimatedMinutes(), canonical.getEstimatedMinutes())
                || !Objects.equals(existing.getIsActive(), canonical.getIsActive())
                || existing.getPages().size() != canonical.getPages().size()) {
            return false;
        }

        for (int index = 0; index < existing.getPages().size(); index++) {
            if (!matchesCanonicalPage(existing.getPages().get(index), canonical.getPages().get(index))) {
                return false;
            }
        }
        return true;
    }

    private boolean matchesCanonicalPage(LessonPage existing, LessonPage canonical) {
        return Objects.equals(existing.getPageNumber(), canonical.getPageNumber())
                && Objects.equals(existing.getTitleNl(), canonical.getTitleNl())
                && Objects.equals(existing.getTitleEn(), canonical.getTitleEn())
                && Objects.equals(existing.getTitleFr(), canonical.getTitleFr())
                && Objects.equals(existing.getTitleAr(), canonical.getTitleAr())
                && Objects.equals(existing.getContentNl(), canonical.getContentNl())
                && Objects.equals(existing.getContentEn(), canonical.getContentEn())
                && Objects.equals(existing.getContentFr(), canonical.getContentFr())
                && Objects.equals(
                existing.getContentAr(),
                canonical.getContentAr());
    }

    private List<String> inspectExistingLesson(Lesson existing, Lesson canonical) {
        List<String> conflicts = new ArrayList<>();
        Optional<LessonVersion> latest = versionRepository
                .findTopByLesson_IdOrderByVersionNumberDesc(existing.getId());
        if (latest.isEmpty()) {
            conflicts.add("Lesson " + existing.getLessonCode() + ": published CMS version is missing");
            return conflicts;
        }

        for (LessonPage page : existing.getPages()) {
            if (page.getImageAsset() != null
                    && (page.getImageAsset().getId() == null
                    || page.getImageAsset().getLesson() == null
                    || !Objects.equals(page.getImageAsset().getLesson().getId(), existing.getId()))) {
                conflicts.add("Lesson " + existing.getLessonCode()
                        + ": page " + page.getPageNumber() + " has an invalid image association");
            }
        }

        JsonNode published = latest.get().getDocument();
        JsonNode current = LessonBaselineDocumentFactory.create(objectMapper, existing);
        JsonNode bootstrap = LessonBaselineDocumentFactory.create(objectMapper, canonical);
        if (!matchesPublishedContent(published, current, true)) {
            conflicts.add("Lesson " + existing.getLessonCode()
                    + ": public content differs from published CMS version "
                    + latest.get().getVersionNumber());
        }
        if (!matchesPublishedContent(published, bootstrap, false)) {
            conflicts.add("Lesson " + existing.getLessonCode()
                    + ": bootstrap JSON differs from published CMS version "
                    + latest.get().getVersionNumber());
        }
        return conflicts;
    }

    private boolean matchesPublishedContent(JsonNode published, JsonNode expected, boolean compareImages) {
        if (published == null || !published.isObject()
                || !published.path("lesson").isObject()
                || !published.path("pages").isArray()) {
            return false;
        }
        for (String field : List.of("lessonCode", "title", "description", "icon",
                "displayOrder", "estimatedMinutes", "isActive")) {
            if (!sameJsonValue(published.path("lesson").path(field), expected.path("lesson").path(field))) {
                return false;
            }
        }
        JsonNode publishedPages = published.path("pages");
        JsonNode expectedPages = expected.path("pages");
        if (publishedPages.size() != expectedPages.size()) {
            return false;
        }
        Map<Integer, JsonNode> publishedByNumber = new HashMap<>();
        for (JsonNode page : publishedPages) {
            if (!page.path("pageNumber").isIntegralNumber()
                    || publishedByNumber.put(page.path("pageNumber").asInt(), page) != null) {
                return false;
            }
        }
        for (JsonNode page : expectedPages) {
            JsonNode saved = publishedByNumber.get(page.path("pageNumber").asInt());
            if (saved == null
                    || !sameJsonValue(saved.path("title"), page.path("title"))
                    || !sameJsonValue(saved.path("content"), page.path("content"))
                    || (compareImages && saved.hasNonNull("pageId")
                    && (!saved.path("pageId").isIntegralNumber()
                    || !sameJsonValue(saved.path("pageId"), page.path("pageId"))))
                    || (compareImages && !sameJsonValue(LessonBaselineDocumentFactory.imageAssetId(saved),
                    LessonBaselineDocumentFactory.imageAssetId(page)))) {
                return false;
            }
        }
        return true;
    }

    private boolean sameJsonValue(JsonNode left, JsonNode right) {
        if (left.isNumber() && right.isNumber()) {
            return left.decimalValue().compareTo(right.decimalValue()) == 0;
        }
        return Objects.equals(left, right);
    }

    private List<String> validateBootstrapLesson(JsonNode node, String code) {
        List<String> errors = new ArrayList<>();
        for (String language : List.of("nl", "en", "fr", "ar")) {
            if (!hasText(node, "title_" + language) || !hasText(node, "description_" + language)) {
                errors.add("Lesson " + code + ": missing " + language + " bootstrap title or description");
            }
        }
        JsonNode pages = node.path("pages");
        if (!pages.isArray() || pages.isEmpty()) {
            errors.add("Lesson " + code + ": bootstrap pages must be a non-empty array");
            return errors;
        }
        Set<Integer> pageNumbers = new HashSet<>();
        for (JsonNode page : pages) {
            JsonNode pageNumber = page.path("pageNumber");
            if (!pageNumber.isIntegralNumber() || pageNumber.asInt() < 1
                    || !pageNumbers.add(pageNumber.asInt())) {
                errors.add("Lesson " + code + ": invalid or duplicate bootstrap page number");
            }
            for (String language : List.of("nl", "en", "fr", "ar")) {
                if (!hasText(page, "title_" + language) || !hasText(page, "content_" + language)) {
                    errors.add("Lesson " + code + ": missing " + language + " bootstrap page content");
                }
            }
            for (String imageField : List.of("imageUrl", "image_url", "imageAssetId", "image_asset_id")) {
                if (page.hasNonNull(imageField)) {
                    errors.add("Lesson " + code + ": unsupported bootstrap image reference " + imageField);
                }
            }
        }
        return errors;
    }


    /** Bundled, reviewed public-media metadata only. Never accept it from uploaded JSON. */
    private List<String> validateBootstrapMedia(JsonNode node, String code, boolean reviewedExact) {
        List<String> errors = new ArrayList<>();
        JsonNode entries = node.get("bootstrapMedia");
        if (entries == null) {
            return errors;
        }
        if (!reviewedExact || !entries.isArray() || entries.isEmpty()) {
            errors.add("Lesson " + code + ": bootstrapMedia is allowed only for bundled reviewed content");
            return errors;
        }
        Set<Integer> pageNumbers = new HashSet<>();
        for (JsonNode page : node.path("pages")) {
            if (page.path("pageNumber").isIntegralNumber() && page.path("pageNumber").canConvertToInt()) {
                pageNumbers.add(page.path("pageNumber").intValue());
            }
        }
        Set<Integer> seenPages = new HashSet<>();
        Set<String> seenKeys = new HashSet<>();
        for (JsonNode entry : entries) {
            JsonNode number = entry.path("pageNumber");
            JsonNode size = entry.path("sizeBytes");
            String key = entry.path("storageKey").asText("");
            String mime = entry.path("mimeType").asText("");
            String prefix = "lessons/" + code + "/";
            boolean valid = entry.isObject() && entry.size() == 6
                    && code.matches("les-[0-9]+")
                    && number.isIntegralNumber() && number.canConvertToInt()
                    && pageNumbers.contains(number.intValue()) && seenPages.add(number.intValue())
                    && entry.path("storageKey").isTextual() && key.length() <= 512
                    && key.startsWith(prefix)
                    && key.substring(prefix.length()).matches("[A-Za-z0-9][A-Za-z0-9._-]*\\.(png|jpg|jpeg)")
                    && seenKeys.add(key)
                    && entry.path("originalFilename").isTextual()
                    && !entry.path("originalFilename").textValue().isBlank()
                    && !entry.path("originalFilename").textValue().chars().anyMatch(c -> c < 32 || c == 127)
                    && entry.path("mimeType").isTextual()
                    && (("image/png".equals(mime) && key.endsWith(".png"))
                        || ("image/jpeg".equals(mime) && (key.endsWith(".jpg") || key.endsWith(".jpeg"))))
                    && size.isIntegralNumber() && size.canConvertToLong() && size.longValue() > 0
                    && entry.path("sha256").isTextual()
                    && entry.path("sha256").textValue().matches("[0-9a-f]{64}");
            if (!valid) {
                errors.add("Lesson " + code + ": invalid or duplicate bootstrap media reference");
            }
        }
        return errors;
    }

    /** Called only for a newly persisted lesson, before its immutable baseline is created. */
    private void seedReviewedMedia(Lesson lesson, JsonNode entries) {
        if (entries.isMissingNode()) {
            return;
        }
        for (JsonNode entry : entries) {
            String key = entry.path("storageKey").textValue();
            if (mediaRepository.existsByStorageKey(key)) {
                throw new IllegalStateException("Bootstrap media key is already owned: " + key);
            }
            int number = entry.path("pageNumber").intValue();
            LessonPage page = lesson.getPages().stream()
                    .filter(candidate -> candidate.getPageNumber() == number)
                    .findFirst().orElseThrow(() -> new IllegalStateException("Missing bootstrap page: " + number));
            LessonMediaAsset asset = new LessonMediaAsset(lesson, key,
                    LessonMediaStorageProvider.OBJECT_STORAGE,
                    entry.path("originalFilename").textValue(), entry.path("mimeType").textValue(),
                    entry.path("sizeBytes").longValue(), null, null,
                    entry.path("sha256").textValue(), null);
            page.setImageAsset(mediaRepository.saveAndFlush(asset));
        }
        lessonRepository.flush();
    }

    private enum ImportAction {
        CREATED,
        UPDATED,
        SKIPPED
    }

    private enum ImportMode {
        PREVIEW,
        UPSERT,
        BOOTSTRAP
    }

    // ═══════════════════════════════════════════════════════════
    // Validation
    // ═══════════════════════════════════════════════════════════

    private List<String> validateLesson(JsonNode node, int index) {
        List<String> errs = new ArrayList<>();
        String code = textOr(node, "id", null);

        JsonNode estimatedMinutes = node.get("estimatedMinutes");
        if (estimatedMinutes != null && (!estimatedMinutes.isIntegralNumber()
                || !estimatedMinutes.canConvertToInt() || estimatedMinutes.asInt() < 1)) {
            errs.add("Lesson " + code + ": estimatedMinutes must be a positive integer");
        }

        // Must have at least one title
        boolean hasTitle = hasText(node, "title_nl") || hasText(node, "title_en")
                || hasText(node, "title_fr") || hasText(node, "title_ar")
                || hasText(node, "title");
        if (!hasTitle) {
            errs.add("Lesson " + code + " (index " + index + "): no title in any language");
        }

        // Pages must be an array if present
        JsonNode pages = node.path("pages");
        if (pages.isContainerNode() && !pages.isArray()) {
            errs.add("Lesson " + code + " (index " + index + "): 'pages' must be an array");
        }

        return errs;
    }

    // ═══════════════════════════════════════════════════════════
    // JSON helpers
    // ═══════════════════════════════════════════════════════════


    /**
     * Reviewed bundled content is an editorial release, not legacy import copy.
     * Keep its exact text. Uploaded JSON cannot select this policy.
     */
    private String localizedText(JsonNode node, String field, String fallbackField,
            String language, boolean reviewedExact, boolean normalizeTerminology) {
        if (reviewedExact) {
            return node.get(field).textValue();
        }
        String value = textOr(node, field, textOr(node, fallbackField, ""));
        return normalizeTerminology ? sanitize(language, value) : value;
    }

    private List<String> validateReviewedText(JsonNode node, String code) {
        List<String> errors = new ArrayList<>();
        validateReviewedFields(node, code, List.of("title", "description"), errors);
        for (JsonNode page : node.path("pages")) {
            validateReviewedFields(page, code, List.of("title", "content"), errors);
        }
        return errors;
    }

    private void validateReviewedFields(JsonNode node, String code,
            List<String> fields, List<String> errors) {
        for (String field : fields) {
            for (String lang : List.of("nl", "en", "fr", "ar")) {
                String key = field + "_" + lang;
                JsonNode value = node.get(key);
                if (value == null || !value.isTextual() || value.textValue().isBlank()
                        || value.textValue().chars().anyMatch(c ->
                                c < 32 && c != 10 && c != 13 && c != 9)) {
                    errors.add("Lesson " + code + ": invalid reviewed text " + key);
                }
            }
        }
    }

    private String textOr(JsonNode node, String field, String fallback) {
        JsonNode child = node.path(field);
        if (child.isMissingNode() || child.isNull())
            return fallback;
        return normalizeText(child.asText(fallback));
    }

    private int intOr(JsonNode node, String field, int fallback) {
        JsonNode child = node.path(field);
        if (child.isMissingNode() || child.isNull())
            return fallback;
        return child.asInt(fallback);
    }

    private boolean hasText(JsonNode node, String field) {
        JsonNode child = node.path(field);
        return !child.isMissingNode() && !child.isNull() && !child.asText("").isBlank();
    }

    private String normalizeText(String value) {
        if (value == null) {
            return null;
        }

        return value
                .replace("\uFEFF", "")
                .replace("\u200B", "")
                .replace("\u200C", "")
                .replace("\u200D", "")
                .replace('\u00A0', ' ')
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .replaceAll(" {2,}", " ")
                .trim();
    }

    private String sanitize(String languageCode, String value) {
        return DrivingTextSanitizer.sanitize(languageCode, value);
    }
}
