package com.readyroad.readyroadbackend.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.readyroad.readyroadbackend.domain.entity.Category;
import com.readyroad.readyroadbackend.domain.entity.Lesson;
import com.readyroad.readyroadbackend.domain.entity.LessonCategory;
import com.readyroad.readyroadbackend.domain.entity.LessonDraft;
import com.readyroad.readyroadbackend.domain.entity.LessonMediaAsset;
import com.readyroad.readyroadbackend.domain.entity.LessonPage;
import com.readyroad.readyroadbackend.domain.entity.LessonVersion;
import com.readyroad.readyroadbackend.domain.enums.CategoryContentScope;
import com.readyroad.readyroadbackend.domain.enums.LessonMediaStatus;
import com.readyroad.readyroadbackend.domain.enums.LessonMediaStorageProvider;
import com.readyroad.readyroadbackend.domain.enums.LessonVersionSource;
import com.readyroad.readyroadbackend.domain.repository.CategoryRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonCategoryRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonDraftRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonMediaAssetRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonVersionRepository;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.CategoryLinkResponse;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.CreateLessonRequest;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.LessonDetail;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.LessonSummary;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.MediaAssetResponse;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.DraftResponse;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.TheoryCategoryResponse;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.VersionSummary;
import com.readyroad.readyroadbackend.storage.MediaStorageProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminLessonService {

    private static final Set<CategoryContentScope> LESSON_CATEGORY_SCOPES =
            Set.of(CategoryContentScope.THEORETICAL_EXAM);

    private final LessonRepository lessonRepository;
    private final LessonDraftRepository draftRepository;
    private final LessonVersionRepository versionRepository;
    private final LessonCategoryRepository lessonCategoryRepository;
    private final LessonMediaAssetRepository mediaRepository;
    private final CategoryRepository categoryRepository;
    private final ObjectMapper objectMapper;
    private final FileUploadService fileUploadService;
    private final JdbcTemplate jdbcTemplate;
    private final MediaStorageProperties mediaStorageProperties;

    public List<LessonSummary> listLessons() {

        Sort sort = Sort.by(
                Sort.Order.asc("displayOrder"),
                Sort.Order.asc("id"));

        return lessonRepository.findAll(sort)
                .stream()
                .map(this::toSummary)
                .toList();
    }

    @Transactional
    public LessonDetail createLesson(
            CreateLessonRequest request,
            Long actorUserId) {

        requireActor(actorUserId);

        String lessonCode = request.lessonCode().trim();

        if (lessonRepository.existsByLessonCode(lessonCode)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Lesson code already exists: " + lessonCode);
        }

        Lesson lesson = new Lesson();
        lesson.setLessonCode(lessonCode);
        lesson.setIsActive(false);

        JsonNode document = createInitialDocument(request, lessonCode);
        validateDraftDocument(lesson, document);
        validateCorePublishScope(document);
        applyPublishedLessonFields(lesson, requireObject(document, "lesson"));
        applyPublishedPages(lesson, requireArray(document, "pages"));

        Lesson savedLesson = lessonRepository.saveAndFlush(lesson);
        assignPersistedPageIds(document, savedLesson);

        versionRepository.saveAndFlush(
                LessonVersion.cms(
                        savedLesson,
                        1,
                        document,
                        "Initial lesson creation",
                        actorUserId));

        return getLesson(lessonCode);
    }

    public LessonDetail getLesson(String idOrCode) {

        Lesson lesson = resolveLesson(idOrCode);

        LessonVersion latestVersion =
                requireLatestVersion(lesson.getId());

        LessonDraft draft =
                draftRepository.findById(lesson.getId())
                        .orElse(null);

        List<CategoryLinkResponse> categories =
                lessonCategoryRepository
                        .findAllByLesson_IdOrderByDisplayOrderAsc(lesson.getId())
                        .stream()
                        .map(this::toCategoryResponse)
                        .toList();

        List<MediaAssetResponse> media =
                mediaRepository
                        .findAllByLesson_IdOrderByIdDesc(lesson.getId())
                        .stream()
                        .map(this::toMediaResponse)
                        .toList();

        List<VersionSummary> versions =
                versionRepository
                        .findAllByLesson_IdOrderByVersionNumberDesc(lesson.getId())
                        .stream()
                        .map(this::toVersionSummary)
                        .toList();

        return new LessonDetail(
                lesson.getId(),
                lesson.getLessonCode(),
                lesson.getTitleAr(),
                lesson.getTitleNl(),
                lesson.getTitleFr(),
                lesson.getTitleEn(),
                Boolean.TRUE.equals(lesson.getIsActive()),
                lesson.getDisplayOrder(),
                lesson.getEstimatedMinutes(),
                lesson.getPages().size(),
                latestVersion.getVersionNumber(),
                toHttpDocument(latestVersion.getDocument()),
                draft != null ? toDraftResponse(draft) : null,
                categories,
                media,
                versions,
                LessonBaselineDocumentFactory.matchesPublishedContent(
                        objectMapper, lesson, latestVersion.getDocument()));
    }

    public List<VersionSummary> getVersionHistory(String idOrCode) {

        Lesson lesson = resolveLesson(idOrCode);

        return versionRepository
                .findAllByLesson_IdOrderByVersionNumberDesc(lesson.getId())
                .stream()
                .map(this::toVersionSummary)
                .toList();
    }

    public List<TheoryCategoryResponse> getTheoryCategories() {

        return categoryRepository
                .findAllByIsActiveTrueAndContentScopeInOrderByDisplayOrderAsc(
                        LESSON_CATEGORY_SCOPES)
                .stream()
                .filter(category ->
                        category.getCode() != null
                                && category.getCode().matches("^TH[0-9]{2}$"))
                .map(category -> new TheoryCategoryResponse(
                        category.getId(),
                        category.getCode(),
                        category.getNameAr(),
                        category.getNameNl(),
                        category.getNameFr(),
                        category.getNameEn(),
                        category.getDisplayOrder()))
                .toList();
    }

    @Transactional
    public DraftResponse getOrCreateDraft(
            String idOrCode,
            Long actorUserId) {

        requireActor(actorUserId);

        Lesson lesson = lockLesson(idOrCode);

        LessonVersion latest =
                requireLatestVersion(lesson.getId());

        LessonDraft existing =
                draftRepository.findById(lesson.getId())
                        .orElse(null);

        if (existing != null) {
            if (existing.getBaseVersionNumber() != latest.getVersionNumber()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Lesson draft is based on an older published version.");
            }
            JsonNode prepared = prepareEditableDocument(lesson, existing.getDocument(), latest);
            if (!prepared.equals(existing.getDocument())) {
                existing.updateDocument(prepared, actorUserId);
                existing = draftRepository.saveAndFlush(existing);
            }
            return toDraftResponse(existing);
        }

        LessonDraft draft = new LessonDraft(
                lesson,
                latest.getVersionNumber(),
                prepareEditableDocument(lesson, latest.getDocument(), latest),
                actorUserId);

        LessonDraft saved =
                draftRepository.saveAndFlush(draft);

        return toDraftResponse(saved);
    }

    /**
     * Throws away an open draft (its text, not published history or uploaded files).
     * Without this a draft based on an older version would lock the lesson for good.
     */
    @Transactional
    public void discardDraft(String idOrCode, long expectedRevision) {
        Lesson lesson = lockLesson(idOrCode);
        LessonDraft draft = draftRepository.findById(lesson.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Lesson draft does not exist"));
        if (draft.getRevision() != expectedRevision) {
            throw new ObjectOptimisticLockingFailureException(LessonDraft.class, lesson.getId());
        }
        draftRepository.delete(draft);
        draftRepository.flush();
    }

    @Transactional
    public DraftResponse saveDraft(
            String idOrCode,
            long expectedRevision,
            Map<String, Object> document,
            Long actorUserId) {

        requireActor(actorUserId);

        if (expectedRevision < 0) {
            throw new IllegalArgumentException(
                    "Draft revision cannot be negative");
        }

        Lesson lesson = lockLesson(idOrCode);

        LessonDraft draft =
                draftRepository.findById(lesson.getId())
                        .orElseThrow(() ->
                                new ResponseStatusException(
                                        HttpStatus.CONFLICT,
                                        "Lesson draft does not exist. Load the draft first."));

        if (draft.getRevision() != expectedRevision) {

            throw new ObjectOptimisticLockingFailureException(
                    LessonDraft.class,
                    lesson.getId());
        }

        LessonVersion latest = requireLatestVersion(lesson.getId());
        if (draft.getBaseVersionNumber() != latest.getVersionNumber()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Lesson draft is based on an older published version.");
        }

        JsonNode internalDocument = prepareEditableDocument(
                lesson, toInternalDocument(document), latest);

        validateDraftDocument(
                lesson,
                internalDocument);

        draft.updateDocument(
                copyJson(internalDocument),
                actorUserId);

        LessonDraft saved =
                draftRepository.saveAndFlush(draft);

        return toDraftResponse(saved);
    }

    @Transactional
    public MediaAssetResponse uploadMedia(
            String idOrCode,
            MultipartFile file,
            String requestedBaseName,
            Long actorUserId) {

        requireActor(actorUserId);

        Lesson lesson =
                resolveLesson(idOrCode);

        String imageUrl =
                fileUploadService
                        .uploadLessonImage(
                                file,
                                lesson.getLessonCode(),
                                requestedBaseName);

        String storageKey =
                imageUrl.startsWith("/images/")
                        ? imageUrl.substring(
                                "/images/".length())
                        : imageUrl;

        String originalFilename =
                file.getOriginalFilename();

        if (originalFilename == null
                || originalFilename.isBlank()) {
            originalFilename = "image";
        }

        LessonMediaAsset asset =
                new LessonMediaAsset(
                        lesson,
                        storageKey,
                        currentStorageProvider(),
                        originalFilename,
                        file.getContentType(),
                        file.getSize(),
                        null,
                        null,
                        null,
                        actorUserId);

        return toMediaResponse(
                mediaRepository.saveAndFlush(
                        asset));
    }

    private LessonMediaStorageProvider currentStorageProvider() {
        return "s3".equalsIgnoreCase(mediaStorageProperties.getProvider())
                ? LessonMediaStorageProvider.OBJECT_STORAGE
                : LessonMediaStorageProvider.LOCAL;
    }

    /**
     * Permanently purges a lesson image. This is intentionally separate from
     * normal draft editing so the historical-version immutability rule is not
     * weakened for any other operation.
     */
    @Transactional
    public DraftResponse purgeMedia(Long assetId) {
        if (assetId == null || assetId <= 0) {
            throw new IllegalArgumentException("Media asset id must be positive");
        }

        LessonMediaAsset asset = mediaRepository.findById(assetId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Lesson media asset not found: " + assetId));

        jdbcTemplate.update(
                "SET LOCAL readyroad.media_purge = 'on'");

        String storageKey = asset.getStorageKey();

        // Clear the live relational references before deleting the asset row.
        for (Lesson lesson : lessonRepository.findAll()) {
            for (LessonPage page : lesson.getPages()) {
                LessonMediaAsset pageAsset = page.getImageAsset();
                if (pageAsset != null
                        && Objects.equals(pageAsset.getId(), assetId)) {
                    page.setImageAsset(null);
                }
            }
        }

        // Purge every historical JSON reference, including nested references
        // added by future document fields.
        for (LessonDraft draft : draftRepository.findAll()) {
            JsonNode cleaned = removeImageAssetReferences(
                    draft.getDocument(), assetId);
            if (!Objects.equals(cleaned, draft.getDocument())) {
                draft.updateDocument(cleaned, draft.getUpdatedByUserId());
                draftRepository.save(draft);
            }
        }

        for (LessonVersion version : versionRepository.findAll()) {
            JsonNode cleaned = removeImageAssetReferences(
                    version.getDocument(), assetId);
            if (!Objects.equals(cleaned, version.getDocument())) {
                // Version documents are immutable during normal CMS workflows;
                // this privileged purge is the one explicit override.
                jdbcTemplate.update(
                        "UPDATE lesson_versions SET document = CAST(? AS jsonb) WHERE id = ?",
                        cleaned.toString(),
                        version.getId());
            }
        }

        lessonRepository.flush();
        draftRepository.flush();
        versionRepository.flush();

        if (asset.getStorageProvider() != LessonMediaStorageProvider.LOCAL) {
            throw new IllegalStateException(
                    "Cannot purge lesson media from unsupported storage provider: "
                            + asset.getStorageProvider());
        }

        mediaRepository.delete(asset);
        mediaRepository.flush();
        fileUploadService.deleteLessonImage(storageKey);

        return draftRepository.findById(asset.getLesson().getId())
                .map(this::toDraftResponse)
                .orElse(null);
    }

    @Transactional
    public VersionSummary publishDraft(
            String idOrCode,
            long expectedRevision,
            String changeNote,
            Long actorUserId) {

        requireActor(actorUserId);

        if (expectedRevision < 0) {
            throw new IllegalArgumentException(
                    "Draft revision cannot be negative");
        }

        Lesson lesson = lockLesson(idOrCode);

        LessonDraft draft =
                draftRepository
                        .findByLessonIdForUpdate(lesson.getId())
                        .orElseThrow(() ->
                                new ResponseStatusException(
                                        HttpStatus.CONFLICT,
                                        "Lesson draft does not exist. Load the draft first."));

        if (!Objects.equals(
                draft.getRevision(),
                expectedRevision)) {

            throw new ObjectOptimisticLockingFailureException(
                    LessonDraft.class,
                    lesson.getId());
        }

        LessonVersion latest =
                requireLatestVersion(lesson.getId());

        if (draft.getBaseVersionNumber()
                != latest.getVersionNumber()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Lesson draft is based on an older published version.");
        }

        JsonNode document = prepareEditableDocument(lesson, draft.getDocument(), latest);

        validateDraftDocument(
                lesson,
                document);

        validateCorePublishScope(document);

        // Publishing the first saved draft also makes a newly created lesson
        // visible through the existing public lesson catalog.
        lesson.setIsActive(true);
        ((ObjectNode) requireObject(document, "lesson")).put("isActive", true);

        VersionSummary published = publishVersion(lesson, document, latest,
                LessonVersionSource.CMS, changeNote, actorUserId);

        draftRepository.delete(draft);
        draftRepository.flush();

        return published;
    }

    @Transactional
    public VersionSummary publishContentRelease(
            String idOrCode,
            int expectedVersionNumber,
            Map<String, Object> expectedPublishedDocument,
            Map<String, Object> approvedDocument,
            String changeNote) {

        if (expectedVersionNumber < 1) {
            throw new IllegalArgumentException("Expected version must be positive");
        }
        Lesson lesson = lockLesson(idOrCode);
        JsonNode expected = toInternalDocument(expectedPublishedDocument);
        JsonNode approved = toInternalDocument(approvedDocument);
        LessonVersion latest = requireLatestVersion(lesson.getId());

        if (latest.getVersionNumber() != expectedVersionNumber) {
            if (latest.getVersionNumber() == expectedVersionNumber + 1
                    && latest.getSource() == LessonVersionSource.CONTENT_RELEASE
                    && versionRepository.findByLesson_IdAndVersionNumber(
                            lesson.getId(), expectedVersionNumber)
                            .map(previous -> previous.getDocument().equals(expected))
                            .orElse(false)) {
                prepareEditableDocument(lesson, latest.getDocument(), latest);
                JsonNode normalizedRetry = normalizeEditableDocument(lesson, approved, expected);
                if (latest.getDocument().equals(normalizedRetry)) {
                    return toVersionSummary(latest);
                }
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Published lesson version changed before content release");
        }
        if (!latest.getDocument().equals(expected)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Expected published content does not match the latest version");
        }
        if (draftRepository.findById(lesson.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An editable lesson draft must be resolved before content release");
        }

        JsonNode document = prepareEditableDocument(lesson, approved, latest);
        validateDraftDocument(lesson, document);
        validateCorePublishScope(document);
        JsonNode pages = requireArray(document, "pages");
        JsonNode livePages = requireArray(
                LessonBaselineDocumentFactory.create(objectMapper, lesson), "pages");
        if (pages.size() != livePages.size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Content releases cannot change lesson page structure");
        }
        for (int i = 0; i < pages.size(); i++) {
            if (!sameDocumentValue(pages.get(i).path("imageAssetId"),
                    livePages.get(i).path("imageAssetId"))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Content releases must preserve lesson images");
            }
        }
        if (normalizeEditableDocument(lesson, latest.getDocument(), latest.getDocument()).equals(document)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Content release has no changes");
        }
        return publishVersion(lesson, document, latest,
                LessonVersionSource.CONTENT_RELEASE, changeNote, null);
    }

    /**
     * Explicit, internal repair of a known public/CMS divergence. The reviewed
     * live projection contains only the lesson and pages objects from the
     * baseline document. This operation adopts those exact live rows; it does
     * not edit, recreate or renumber them. No HTTP or startup caller is added.
     */
    @Transactional
    public VersionSummary reconcileContentRelease(
            String idOrCode,
            int expectedVersionNumber,
            Map<String, Object> expectedPublishedDocument,
            Map<String, Object> expectedLiveDocument,
            Map<String, Object> approvedSeo,
            String changeNote) {
        if (expectedVersionNumber < 1) {
            throw new IllegalArgumentException("Expected version must be positive");
        }
        String note = normalizeChangeNote(changeNote);
        if (note == null) {
            throw new IllegalArgumentException("A reconciliation change note is required");
        }
        note = "Reconcile public lesson content: " + note;
        Lesson lesson = lockLesson(idOrCode);
        JsonNode expected = toInternalDocument(expectedPublishedDocument);
        JsonNode reviewedLive = toInternalDocument(expectedLiveDocument);
        JsonNode seo = toInternalDocument(approvedSeo);
        LessonVersion latest = requireLatestVersion(lesson.getId());

        // Both the original and the retry must see the exact reviewed live
        // content, including stable page identities and image references.
        JsonNode baseline = LessonBaselineDocumentFactory.create(objectMapper, lesson);
        ObjectNode live = objectMapper.createObjectNode();
        live.set("lesson", baseline.path("lesson"));
        live.set("pages", baseline.path("pages"));
        if (!sameReconciliationDocument(live, reviewedLive)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Reviewed public lesson content changed before reconciliation");
        }
        if (draftRepository.findById(lesson.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An editable lesson draft must be resolved before reconciliation");
        }

        // The previous document is immutable. On a retry it must still be the
        // exact reviewed base, not simply any historical version.
        LessonVersion base;
        boolean retry = latest.getVersionNumber() != expectedVersionNumber;
        if (retry) {
            if ((long) latest.getVersionNumber() != (long) expectedVersionNumber + 1
                    || latest.getSource() != LessonVersionSource.CONTENT_RELEASE
                    || !Objects.equals(latest.getChangeNote(), note)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Published lesson version changed before reconciliation");
            }
            base = versionRepository.findByLesson_IdAndVersionNumber(
                            lesson.getId(), expectedVersionNumber)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                            "Reviewed reconciliation base is missing"));
        } else {
            base = latest;
        }
        if (!sameReconciliationDocument(base.getDocument(), expected)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Reviewed published document changed before reconciliation");
        }
        if (LessonBaselineDocumentFactory.matchesPublishedContent(objectMapper, lesson, expected)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Lesson is already consistent; use the normal content release workflow");
        }

        ObjectNode document = buildReconciledDocument(expected, live, seo);
        validateDraftDocument(lesson, document);
        validateCorePublishScope(document);
        verifyPublishedSnapshot(lesson, document);
        if (retry) {
            if (!sameReconciliationDocument(latest.getDocument(), document)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Reconciliation retry differs from the published release");
            }
            return toVersionSummary(latest);
        }
        // Only append a version. The reviewed public rows already contain the
        // approved content, so changing them would be unnecessary and unsafe.
        return toVersionSummary(versionRepository.saveAndFlush(
                LessonVersion.contentRelease(lesson, latest.getVersionNumber() + 1,
                        copyJson(document), note)));
    }

    /**
     * Admin entry for the explicit repair above: the live rows are the reviewed
     * content, the latest version is the expected base and its SEO is kept. A
     * lesson that is already consistent gets no new version. Every guard of
     * {@link #reconcileContentRelease} (draft, base, snapshot, atomic append) applies.
     * A draft without a single edit (the editor creates one just by opening a
     * lesson) holds no work, so it is removed instead of blocking the repair.
     */
    @Transactional
    public VersionSummary reconcileCurrentContent(String idOrCode, String changeNote) {
        Lesson lesson = lockLesson(idOrCode);
        LessonVersion latest = requireLatestVersion(lesson.getId());
        if (LessonBaselineDocumentFactory.matchesPublishedContent(objectMapper, lesson, latest.getDocument())) {
            return toVersionSummary(latest);
        }
        draftRepository.findById(lesson.getId())
                .filter(draft -> draft.getBaseVersionNumber() == latest.getVersionNumber()
                        && sameReconciliationDocument(
                                withoutEditorDefaults(draft.getDocument()),
                                withoutEditorDefaults(latest.getDocument())))
                .ifPresent(draft -> {
                    draftRepository.delete(draft);
                    draftRepository.flush();
                });
        JsonNode baseline = LessonBaselineDocumentFactory.create(objectMapper, lesson);
        ObjectNode live = objectMapper.createObjectNode();
        live.set("lesson", baseline.path("lesson"));
        live.set("pages", baseline.path("pages"));
        ObjectNode seo = latest.getDocument().path("seo").isObject()
                ? (ObjectNode) copyJson(latest.getDocument().path("seo"))
                : objectMapper.createObjectNode();
        for (String language : List.of("ar", "nl", "fr", "en")) {
            if (!seo.path(language).isObject()) {
                seo.putObject(language);
            }
        }
        String note = normalizeChangeNote(changeNote) != null
                ? changeNote : "Adopt current public content as the published version";
        return reconcileContentRelease(lesson.getLessonCode(), latest.getVersionNumber(),
                toHttpDocument(latest.getDocument()), toHttpDocument(live), toHttpDocument(seo), note);
    }

    /**
     * Restores the text and SEO of an earlier version into a new editable draft.
     * History is untouched; the restored text only becomes public after the normal
     * publish, which appends a new version. Page structure, page ids, images,
     * order and publish state always stay as they are today.
     */
    @Transactional
    public DraftResponse restoreVersionAsDraft(String idOrCode, int versionNumber, Long actorUserId) {
        requireActor(actorUserId);
        Lesson lesson = lockLesson(idOrCode);
        LessonVersion latest = requireLatestVersion(lesson.getId());
        LessonVersion target = versionRepository.findByLesson_IdAndVersionNumber(lesson.getId(), versionNumber)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Lesson version not found: " + versionNumber));
        if (draftRepository.findById(lesson.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An editable lesson draft must be resolved before restoring a version");
        }
        ObjectNode document = (ObjectNode) copyJson(prepareEditableDocument(lesson, latest.getDocument(), latest));
        JsonNode old = target.getDocument();
        ObjectNode lessonNode = (ObjectNode) requireObject(document, "lesson");
        for (String field : List.of("title", "description")) {
            if (old.path("lesson").path(field).isObject()) {
                lessonNode.set(field, copyJson(old.path("lesson").path(field)));
            }
        }
        if (old.path("lesson").path("estimatedMinutes").isIntegralNumber()) {
            lessonNode.set("estimatedMinutes", copyJson(old.path("lesson").path("estimatedMinutes")));
        }
        if (old.path("seo").isObject()) {
            ObjectNode seo = (ObjectNode) copyJson(old.path("seo"));
            for (String language : List.of("ar", "nl", "fr", "en")) {
                if (!seo.path(language).isObject()) {
                    seo.putObject(language);
                }
            }
            document.set("seo", seo);
        }
        for (JsonNode page : requireArray(document, "pages")) {
            for (JsonNode oldPage : old.path("pages")) {
                if (oldPage.path("pageNumber").asInt() == page.path("pageNumber").asInt()) {
                    for (String field : List.of("title", "content")) {
                        if (oldPage.path(field).isObject()) {
                            ((ObjectNode) page).set(field, copyJson(oldPage.path(field)));
                        }
                    }
                }
            }
        }
        validateDraftDocument(lesson, document);
        return toDraftResponse(draftRepository.saveAndFlush(
                new LessonDraft(lesson, latest.getVersionNumber(), document, actorUserId)));
    }

    /**
     * A document without what the editor fills in by itself (page ids, a null
     * image, empty SEO languages), so only an author's own edits can differ.
     */
    private JsonNode withoutEditorDefaults(JsonNode document) {
        ObjectNode copy = (ObjectNode) copyJson(document);
        for (JsonNode page : copy.path("pages")) {
            ((ObjectNode) page).remove("pageId");
            ((ObjectNode) page).set("imageAssetId", LessonBaselineDocumentFactory.imageAssetId(page));
        }
        ObjectNode seo = copy.path("seo").isObject() ? (ObjectNode) copy.path("seo") : copy.putObject("seo");
        for (String language : List.of("ar", "nl", "fr", "en")) {
            if (!seo.has(language)) {
                seo.putObject(language);
            }
        }
        return copy;
    }

    private ObjectNode buildReconciledDocument(JsonNode expected, ObjectNode live, JsonNode seo) {
        ObjectNode document = (ObjectNode) copyJson(expected);
        ObjectNode historicalLesson = (ObjectNode) requireObject(document, "lesson");
        JsonNode liveLesson = requireObject(live, "lesson");
        if (!historicalLesson.path("lessonCode").equals(liveLesson.path("lessonCode"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Historical lesson identity differs from the reviewed public lesson");
        }
        for (String field : List.of("title", "description", "icon", "displayOrder",
                "estimatedMinutes", "isActive")) {
            historicalLesson.set(field, liveLesson.get(field).deepCopy());
        }
        JsonNode historicalPages = requireArray(document, "pages");
        JsonNode livePages = requireArray(live, "pages");
        if (historicalPages.size() != livePages.size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Reconciliation cannot change lesson page structure");
        }
        for (int i = 0; i < livePages.size(); i++) {
            JsonNode historical = historicalPages.get(i);
            JsonNode current = livePages.get(i);
            if (!historical.isObject() || !historical.path("pageNumber").isIntegralNumber()
                    || !sameReconciliationDocument(historical.path("pageNumber"), current.path("pageNumber"))
                    || (historical.has("pageId") && (!historical.path("pageId").isIntegralNumber()
                    || !sameReconciliationDocument(historical.path("pageId"), current.path("pageId"))))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Historical page identity cannot be safely reconciled");
            }
            // Legacy snapshots may omit pageId. The explicitly reviewed live
            // projection binds it to the same page number and lesson owner.
            ObjectNode page = (ObjectNode) historical;
            for (String field : List.of("pageId", "pageNumber", "title", "content", "imageAssetId")) {
                page.set(field, current.get(field).deepCopy());
            }
        }
        document.set("seo", copyJson(seo));
        return document;
    }

    private boolean sameReconciliationDocument(JsonNode left, JsonNode right) {
        // JSONB/HTTP round trips can change the Java representation of an
        // integer (Integer vs Long), but not its mathematical value.
        return left.equals((a, b) -> {
            if (a.isIntegralNumber() && b.isIntegralNumber()) {
                return a.bigIntegerValue().compareTo(b.bigIntegerValue());
            }
            return a.equals(b) ? 0 : 1;
        }, right);
    }

    private VersionSummary publishVersion(Lesson lesson, JsonNode document,
            LessonVersion latest, LessonVersionSource source, String changeNote, Long actorUserId) {
        applyPublishedLessonFields(lesson, requireObject(document, "lesson"));
        applyPublishedPages(lesson, requireArray(document, "pages"));
        lessonRepository.saveAndFlush(lesson);
        assignPersistedPageIds(document, lesson);
        verifyPublishedSnapshot(lesson, document);

        int nextVersionNumber = latest.getVersionNumber() + 1;
        LessonVersion version = switch (source) {
            case CONTENT_RELEASE -> LessonVersion.contentRelease(lesson, nextVersionNumber,
                    copyJson(document), normalizeChangeNote(changeNote));
            case CMS -> LessonVersion.cms(lesson, nextVersionNumber,
                    copyJson(document), normalizeChangeNote(changeNote), actorUserId);
            case BASELINE -> throw new IllegalArgumentException(
                    "BASELINE cannot be used for a content publication");
        };
        return toVersionSummary(versionRepository.saveAndFlush(version));
    }

    private void verifyPublishedSnapshot(Lesson lesson, JsonNode document) {
        JsonNode publicDocument = LessonBaselineDocumentFactory.create(objectMapper, lesson);
        JsonNode savedLesson = requireObject(document, "lesson");
        JsonNode publicLesson = requireObject(publicDocument, "lesson");
        for (String field : List.of("lessonCode", "title", "description", "icon",
                "displayOrder", "estimatedMinutes", "isActive")) {
            if (!sameDocumentValue(savedLesson.path(field), publicLesson.path(field))) {
                throw new IllegalStateException("Published lesson snapshot differs from public content");
            }
        }
        JsonNode savedPages = requireArray(document, "pages");
        JsonNode publicPages = requireArray(publicDocument, "pages");
        if (savedPages.size() != publicPages.size()) {
            throw new IllegalStateException("Published page snapshot differs from public content");
        }
        for (int i = 0; i < savedPages.size(); i++) {
            for (String field : List.of("pageId", "pageNumber", "title", "content", "imageAssetId")) {
                if (!sameDocumentValue(savedPages.get(i).path(field), publicPages.get(i).path(field))) {
                    throw new IllegalStateException("Published page snapshot differs from public content");
                }
            }
        }
    }

    private LessonSummary toSummary(Lesson lesson) {

        // A lesson without a CMS version must not break the whole list;
        // it is reported as version 0 until a baseline version exists.
        int latestVersionNumber =
                versionRepository
                        .findTopByLesson_IdOrderByVersionNumberDesc(
                                lesson.getId())
                        .map(LessonVersion::getVersionNumber)
                        .orElse(0);

        LessonDraft draft =
                draftRepository.findById(lesson.getId())
                        .orElse(null);

        int categoryCount =
                Math.toIntExact(
                        lessonCategoryRepository.countByLesson_Id(
                                lesson.getId()));

        long mediaCount =
                mediaRepository.countByLesson_IdAndStatus(
                        lesson.getId(),
                        LessonMediaStatus.ACTIVE);

        return new LessonSummary(
                lesson.getId(),
                lesson.getLessonCode(),
                lesson.getTitleAr(),
                lesson.getTitleNl(),
                lesson.getTitleFr(),
                lesson.getTitleEn(),
                Boolean.TRUE.equals(lesson.getIsActive()),
                editorState(lesson, draft),
                lesson.getDisplayOrder(),
                lesson.getEstimatedMinutes(),
                lesson.getPages().size(),
                latestVersionNumber,
                draft != null,
                draft != null ? draft.getRevision() : null,
                categoryCount,
                mediaCount,
                lesson.getUpdatedAt());
    }

    private String editorState(
            Lesson lesson,
            LessonDraft draft) {

        boolean active =
                Boolean.TRUE.equals(lesson.getIsActive());

        if (active && draft != null) {
            return "PUBLISHED_WITH_DRAFT";
        }

        if (!active && draft != null) {
            return "UNPUBLISHED_WITH_DRAFT";
        }

        return active
                ? "PUBLISHED"
                : "UNPUBLISHED";
    }

    private Lesson resolveLesson(String idOrCode) {

        if (idOrCode == null || idOrCode.isBlank()) {
            throw new IllegalArgumentException(
                    "Lesson id or code is required");
        }

        String value = idOrCode.trim();

        try {

            Long id = Long.parseLong(value);

            return lessonRepository.findById(id)
                    .orElseThrow(() ->
                            new IllegalArgumentException(
                                    "Lesson not found: " + value));

        } catch (NumberFormatException ignored) {

            return lessonRepository
                    .findByLessonCode(value)
                    .orElseThrow(() ->
                            new IllegalArgumentException(
                                    "Lesson not found: " + value));
        }
    }

    private Lesson lockLesson(String idOrCode) {
        Lesson lesson = resolveLesson(idOrCode);
        return lessonRepository.findByIdForUpdate(lesson.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Lesson was removed before publication"));
    }

    private LessonVersion requireLatestVersion(
            Long lessonId) {

        return versionRepository
                .findTopByLesson_IdOrderByVersionNumberDesc(
                        lessonId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Published lesson version is missing for lesson "
                                        + lessonId));
    }

    private JsonNode prepareEditableDocument(Lesson lesson, JsonNode submitted, LessonVersion latest) {
        JsonNode published = latest.getDocument();
        if (!LessonBaselineDocumentFactory.matchesPublishedContent(objectMapper, lesson, published)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Published lesson content differs from current public content");
        }

        return normalizeEditableDocument(lesson, submitted, published);
    }

    private JsonNode normalizeEditableDocument(Lesson lesson, JsonNode submitted, JsonNode published) {
        JsonNode publishedPages = requireArray(published, "pages");
        List<LessonPage> livePages = lesson.getPages();
        if (publishedPages.size() != livePages.size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Published lesson page structure differs from current public content");
        }
        JsonNode editable = copyJson(submitted);
        ObjectNode editableRoot = (ObjectNode) editable;
        ObjectNode seo = editableRoot.has("seo")
                ? (ObjectNode) requireObject(editableRoot, "seo")
                : editableRoot.putObject("seo");
        for (String language : List.of("ar", "nl", "fr", "en")) {
            if (!seo.has(language)) {
                seo.putObject(language);
            }
        }
        JsonNode editablePages = requireArray(editable, "pages");
        if (editablePages.size() < livePages.size()) {
            throw new IllegalArgumentException("Existing lesson pages cannot be removed");
        }
        for (int i = 0; i < livePages.size(); i++) {
            JsonNode page = editablePages.get(i);
            LessonPage livePage = livePages.get(i);
            if (!page.isObject() || !page.path("pageNumber").isIntegralNumber()
                    || page.path("pageNumber").asInt() != livePage.getPageNumber()) {
                throw new IllegalArgumentException("Existing lesson pages cannot be reordered or renumbered");
            }
            JsonNode pageId = page.get("pageId");
            if (pageId == null || pageId.isNull()) {
                if (publishedPages.get(i).hasNonNull("pageId")) {
                    throw new IllegalArgumentException("Existing lesson pageId cannot be removed");
                }
                LessonBaselineDocumentFactory.putPageId((ObjectNode) page, livePage.getId());
            }
            if (!page.has("imageAssetId") && !publishedPages.get(i).has("imageAssetId")) {
                ((ObjectNode) page).putNull("imageAssetId");
            }
        }
        return editable;
    }

    private boolean sameDocumentValue(JsonNode left, JsonNode right) {
        if (left.isNumber() && right.isNumber()) {
            return left.decimalValue().compareTo(right.decimalValue()) == 0;
        }
        return Objects.equals(left, right);
    }

    private void assignPersistedPageIds(JsonNode document, Lesson lesson) {
        JsonNode pages = requireArray(document, "pages");
        if (pages.size() != lesson.getPages().size()) {
            throw new IllegalStateException("Published page count changed during persistence");
        }
        for (int i = 0; i < pages.size(); i++) {
            LessonPage page = lesson.getPages().get(i);
            if (page.getId() == null || page.getPageNumber() != pages.get(i).path("pageNumber").asInt()) {
                throw new IllegalStateException("Published page identity changed during persistence");
            }
            LessonBaselineDocumentFactory.putPageId((ObjectNode) pages.get(i), page.getId());
        }
    }

    private void validateDraftDocument(
            Lesson lesson,
            JsonNode document) {

        if (document == null || !document.isObject()) {
            throw new IllegalArgumentException(
                    "Lesson document must be a JSON object");
        }

        JsonNode schemaVersion =
                document.get("schemaVersion");

        if (schemaVersion == null
                || !schemaVersion.isIntegralNumber()
                || schemaVersion.asInt() != 1) {

            throw new IllegalArgumentException(
                    "Unsupported lesson document schemaVersion");
        }

        JsonNode lessonNode =
                requireObject(
                        document,
                        "lesson");

        String lessonCode =
                requireText(
                        lessonNode,
                        "lessonCode");

        if (!Objects.equals(
                lesson.getLessonCode(),
                lessonCode)) {

            throw new IllegalArgumentException(
                    "lessonCode is locked and cannot be changed");
        }

        JsonNode title =
                requireObject(
                        lessonNode,
                        "title");

        for (String language :
                List.of("ar", "nl", "fr", "en")) {

            requireText(
                    title,
                    language);
        }

        JsonNode isActive =
                lessonNode.get("isActive");

        if (isActive != null
                && !isActive.isNull()) {

            if (!isActive.isBoolean()) {
                throw new IllegalArgumentException(
                        "lesson.isActive must be boolean");
            }

            if (isActive.asBoolean()
                    != Boolean.TRUE.equals(
                            lesson.getIsActive())) {

                throw new IllegalArgumentException(
                        "Publish state cannot be changed inside a lesson draft");
            }
        }

        JsonNode displayOrder =
                lessonNode.get("displayOrder");

        if (displayOrder != null
                && !displayOrder.isNull()) {

            if (!displayOrder.isIntegralNumber()
                    || displayOrder.asInt() < 0) {

                throw new IllegalArgumentException(
                        "lesson.displayOrder must be zero or greater");
            }
        }

        JsonNode estimatedMinutes =
                lessonNode.get("estimatedMinutes");

        if (estimatedMinutes != null
                && !estimatedMinutes.isNull()) {

            if (!estimatedMinutes.isIntegralNumber()
                    || estimatedMinutes.asInt() < 1) {

                throw new IllegalArgumentException(
                        "lesson.estimatedMinutes must be positive");
            }
        }

        validatePages(
                lesson,
                requireArray(document, "pages"));

        requireArray(
                document,
                "structuredSections");

        JsonNode seo =
                requireObject(
                        document,
                        "seo");
        validateSeo(seo);

        requireArray(
                document,
                "media");

        validateCategoryLinks(
                requireArray(
                        document,
                        "categoryLinks"));
    }

    private void validateSeo(JsonNode seo) {
        Set<String> languages = Set.of("ar", "nl", "fr", "en");
        seo.fieldNames().forEachRemaining(language -> {
            if (!languages.contains(language)) {
                throw new IllegalArgumentException("Unsupported lesson SEO language: " + language);
            }
        });
        for (String language : languages) {
            JsonNode localized = requireObject(seo, language);
            localized.fieldNames().forEachRemaining(field -> {
                int maxLength;
                if (field.equals("title")) {
                    maxLength = LessonBaselineDocumentFactory.SEO_TITLE_MAX_LENGTH;
                } else if (field.equals("description")) {
                    maxLength = LessonBaselineDocumentFactory.SEO_DESCRIPTION_MAX_LENGTH;
                } else {
                    throw new IllegalArgumentException("Unsupported lesson SEO field: " + field);
                }
                JsonNode value = localized.get(field);
                if (!value.isNull()
                        && !LessonBaselineDocumentFactory.isValidSeoText(value, maxLength)) {
                    throw new IllegalArgumentException(
                            "Invalid " + language + " lesson SEO " + field);
                }
            });
        }
    }

    private void validatePages(
            Lesson lesson,
            JsonNode pages) {

        if (pages.isEmpty()) {
            throw new IllegalArgumentException(
                    "Lesson must contain at least one page");
        }

        Set<Integer> pageNumbers =
                new HashSet<>();
        Set<Long> pageIds = new HashSet<>();
        List<LessonPage> existingPages = lesson.getId() == null ? List.of() : lesson.getPages();
        if (pages.size() < existingPages.size()) {
            throw new IllegalArgumentException("Existing lesson pages cannot be removed");
        }

        for (int index = 0; index < pages.size(); index++) {
            JsonNode page = pages.get(index);

            if (!page.isObject()) {
                throw new IllegalArgumentException(
                        "Each lesson page must be an object");
            }

            JsonNode pageNumber =
                    page.get("pageNumber");

            if (pageNumber == null
                    || !pageNumber.isIntegralNumber()
                    || pageNumber.asInt() < 1) {

                throw new IllegalArgumentException(
                        "Each lesson page requires a positive pageNumber");
            }

            if (!pageNumbers.add(
                    pageNumber.asInt())) {

                throw new IllegalArgumentException(
                        "Duplicate lesson pageNumber: "
                                + pageNumber.asInt());
            }

            JsonNode pageId = page.get("pageId");
            if (index < existingPages.size()) {
                LessonPage existingPage = existingPages.get(index);
                if (pageNumber.asInt() != existingPage.getPageNumber()) {
                    throw new IllegalArgumentException("Existing lesson pages cannot be reordered or renumbered");
                }
                if (pageId == null || !pageId.isIntegralNumber() || pageId.asLong() <= 0) {
                    throw new IllegalArgumentException("Existing lesson pageId is required");
                }
                if (!pageIds.add(pageId.asLong())) {
                    throw new IllegalArgumentException("Duplicate lesson pageId: " + pageId.asLong());
                }
                if (!Objects.equals(existingPage.getId(), pageId.asLong())) {
                    throw new IllegalArgumentException("pageId does not belong to this lesson page");
                }
                if (!page.has("imageAssetId")) {
                    throw new IllegalArgumentException("Existing lesson imageAssetId is required");
                }
            } else {
                if (pageId == null || !pageId.isNull()) {
                    throw new IllegalArgumentException("A new lesson page requires an explicit null pageId");
                }
                int previousNumber = index == 0 ? 0 : pages.get(index - 1).path("pageNumber").asInt();
                if (pageNumber.asInt() != previousNumber + 1) {
                    throw new IllegalArgumentException("New lesson pages must be appended in order");
                }
            }

            JsonNode pageTitle =
                    requireObject(
                            page,
                            "title");

            for (String language :
                    List.of("ar", "nl", "fr", "en")) {

                requireText(
                        pageTitle,
                        language);
            }

            requireObject(
                    page,
                    "content");

            JsonNode imageAssetId =
                    page.get(
                            "imageAssetId");

            if (imageAssetId != null
                    && !imageAssetId.isNull()) {

                if (!imageAssetId.isIntegralNumber()
                        || imageAssetId.asLong() <= 0) {

                    throw new IllegalArgumentException(
                            "imageAssetId must be a positive integer or null");
                }

                requireActiveMediaAsset(
                        lesson,
                        imageAssetId.asLong());
            }
        }
    }

    private void validateCategoryLinks(
            JsonNode categoryLinks) {

        Set<String> codes =
                new HashSet<>();

        int primaryCount = 0;

        for (JsonNode link :
                categoryLinks) {

            if (!link.isObject()) {
                throw new IllegalArgumentException(
                        "Each category link must be an object");
            }

            String code =
                    requireText(
                            link,
                            "code");

            if (!code.matches("^TH[0-9]{2}$")) {
                throw new IllegalArgumentException(
                        "Invalid theoretical category code: "
                                + code);
            }

            if (!codes.add(code)) {
                throw new IllegalArgumentException(
                        "Duplicate lesson category: "
                                + code);
            }

            Category category =
                    categoryRepository
                            .findByCode(code)
                            .orElseThrow(() ->
                                    new IllegalArgumentException(
                                            "Unknown theoretical category: "
                                                    + code));

            if (!Boolean.TRUE.equals(
                    category.getIsActive())
                    || category.getContentScope()
                    != CategoryContentScope.THEORETICAL_EXAM) {

                throw new IllegalArgumentException(
                        "Inactive or invalid lesson category: "
                                + code);
            }

            JsonNode primary =
                    link.get("primary");

            if (primary != null
                    && !primary.isNull()) {

                if (!primary.isBoolean()) {
                    throw new IllegalArgumentException(
                            "categoryLinks.primary must be boolean");
                }

                if (primary.asBoolean()) {
                    primaryCount++;
                }
            }

            JsonNode displayOrder =
                    link.get("displayOrder");

            if (displayOrder != null
                    && !displayOrder.isNull()) {

                if (!displayOrder.isIntegralNumber()
                        || displayOrder.asInt() < 0) {

                    throw new IllegalArgumentException(
                            "categoryLinks.displayOrder must be zero or greater");
                }
            }
        }

        if (primaryCount > 1) {
            throw new IllegalArgumentException(
                    "A lesson may have only one primary category");
        }
    }

    private void validateCorePublishScope(
            JsonNode document) {

        JsonNode structuredSections =
                requireArray(
                        document,
                        "structuredSections");

        if (!structuredSections.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Structured section publishing is not enabled yet.");
        }

        JsonNode media =
                requireArray(
                        document,
                        "media");

        if (!media.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Lesson media publishing is not enabled yet.");
        }

        JsonNode categoryLinks =
                requireArray(
                        document,
                        "categoryLinks");

        if (!categoryLinks.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Lesson category publishing is not enabled yet.");
        }

    }


    private void applyPublishedLessonFields(
            Lesson lesson,
            JsonNode lessonNode) {

        JsonNode title =
                requireObject(
                        lessonNode,
                        "title");

        lesson.setTitleAr(
                requireText(
                        title,
                        "ar"));

        lesson.setTitleNl(
                requireText(
                        title,
                        "nl"));

        lesson.setTitleFr(
                requireText(
                        title,
                        "fr"));

        lesson.setTitleEn(
                requireText(
                        title,
                        "en"));

        JsonNode description =
                requireObject(
                        lessonNode,
                        "description");

        lesson.setDescriptionAr(
                nullableText(
                        description,
                        "ar"));

        lesson.setDescriptionNl(
                nullableText(
                        description,
                        "nl"));

        lesson.setDescriptionFr(
                nullableText(
                        description,
                        "fr"));

        lesson.setDescriptionEn(
                nullableText(
                        description,
                        "en"));

        lesson.setIcon(
                nullableText(
                        lessonNode,
                        "icon"));

        JsonNode displayOrder =
                lessonNode.get(
                        "displayOrder");

        if (displayOrder != null
                && !displayOrder.isNull()) {

            lesson.setDisplayOrder(
                    displayOrder.asInt());
        }

        JsonNode estimatedMinutes =
                lessonNode.get(
                        "estimatedMinutes");

        if (estimatedMinutes != null
                && !estimatedMinutes.isNull()) {

            lesson.setEstimatedMinutes(
                    estimatedMinutes.asInt());
        }

        /*
         * lessonCode and isActive remain controlled outside
         * editable lesson content.
         */
    }


    private void applyPublishedPages(
            Lesson lesson,
            JsonNode pages) {

        List<LessonPage> existingPages = new ArrayList<>(lesson.getPages());
        for (int index = 0; index < pages.size(); index++) {
            JsonNode pageNode = pages.get(index);
            boolean newPage = index >= existingPages.size();
            LessonPage page = newPage ? new LessonPage() : existingPages.get(index);
            if (newPage) {
                page.setPageNumber(pageNode.get("pageNumber").asInt());
            }

            JsonNode title =
                    requireObject(
                            pageNode,
                            "title");

            page.setTitleAr(
                    requireText(
                            title,
                            "ar"));

            page.setTitleNl(
                    requireText(
                            title,
                            "nl"));

            page.setTitleFr(
                    requireText(
                            title,
                            "fr"));

            page.setTitleEn(
                    requireText(
                            title,
                            "en"));

            JsonNode content =
                    requireObject(
                            pageNode,
                            "content");

            page.setContentAr(
                    nullableText(
                            content,
                            "ar"));

            page.setContentNl(
                    nullableText(
                            content,
                            "nl"));

            page.setContentFr(
                    nullableText(
                            content,
                            "fr"));

            page.setContentEn(
                    nullableText(
                            content,
                            "en"));

            JsonNode imageAssetId =
                    pageNode.get(
                            "imageAssetId");

            if (imageAssetId != null
                    && !imageAssetId.isNull()) {

                page.setImageAsset(
                        requireActiveMediaAsset(
                                lesson,
                                imageAssetId.asLong()));
            } else {
                page.setImageAsset(null);
            }

            if (newPage) {
                lesson.addPage(page);
            }
        }
    }


    private LessonMediaAsset requireActiveMediaAsset(
            Lesson lesson,
            long assetId) {

        return mediaRepository
                .findByIdAndLesson_IdAndStatus(
                        assetId,
                        lesson.getId(),
                        LessonMediaStatus.ACTIVE)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Active lesson media asset not found: "
                                        + assetId));
    }


    private String nullableText(
            JsonNode parent,
            String field) {

        JsonNode value =
                parent.get(field);

        if (value == null
                || value.isNull()) {

            return null;
        }

        if (!value.isTextual()) {

            throw new IllegalArgumentException(
                    field + " must contain text or null");
        }

        return value.asText();
    }


    private String normalizeChangeNote(
            String changeNote) {

        if (changeNote == null) {
            return null;
        }

        String normalized =
                changeNote.trim();

        return normalized.isEmpty()
                ? null
                : normalized;
    }

    private String normalizeNullable(String value) {
        if (value == null) {
            return null;
        }

        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    private JsonNode createInitialDocument(
            CreateLessonRequest request,
            String lessonCode) {

        ObjectNode root = objectMapper.createObjectNode();
        root.put("schemaVersion", 1);

        ObjectNode lessonNode = root.putObject("lesson");
        lessonNode.put("lessonCode", lessonCode);
        ObjectNode title = lessonNode.putObject("title");
        title.put("ar", request.titleAr().trim());
        title.put("nl", request.titleNl().trim());
        title.put("fr", request.titleFr().trim());
        title.put("en", request.titleEn().trim());
        ObjectNode description = lessonNode.putObject("description");
        putNullable(description, "ar", request.descriptionAr());
        putNullable(description, "nl", request.descriptionNl());
        putNullable(description, "fr", request.descriptionFr());
        putNullable(description, "en", request.descriptionEn());
        putNullable(lessonNode, "icon", request.icon());
        lessonNode.put("displayOrder", request.displayOrder());
        lessonNode.put("estimatedMinutes", request.estimatedMinutes());
        lessonNode.put("isActive", false);

        ObjectNode page = root.putArray("pages").addObject();
        page.putNull("pageId");
        page.put("pageNumber", 1);
        ObjectNode pageTitle = page.putObject("title");
        pageTitle.put("ar", request.page().titleAr().trim());
        pageTitle.put("nl", request.page().titleNl().trim());
        pageTitle.put("fr", request.page().titleFr().trim());
        pageTitle.put("en", request.page().titleEn().trim());
        ObjectNode content = page.putObject("content");
        putNullable(content, "ar", request.page().contentAr());
        putNullable(content, "nl", request.page().contentNl());
        putNullable(content, "fr", request.page().contentFr());
        putNullable(content, "en", request.page().contentEn());
        page.putNull("imageAssetId");

        root.putArray("structuredSections");
        ObjectNode seo = root.putObject("seo");
        seo.putObject("ar");
        seo.putObject("nl");
        seo.putObject("fr");
        seo.putObject("en");
        root.putArray("media");
        root.putArray("categoryLinks");

        return root;
    }

    private void putNullable(
            ObjectNode node,
            String field,
            String value) {

        String normalized = normalizeNullable(value);
        if (normalized == null) {
            node.putNull(field);
        } else {
            node.put(field, normalized);
        }
    }

    private JsonNode requireObject(
            JsonNode parent,
            String field) {

        JsonNode value =
                parent.get(field);

        if (value == null
                || !value.isObject()) {

            throw new IllegalArgumentException(
                    field + " must be a JSON object");
        }

        return value;
    }

    private JsonNode requireArray(
            JsonNode parent,
            String field) {

        JsonNode value =
                parent.get(field);

        if (value == null
                || !value.isArray()) {

            throw new IllegalArgumentException(
                    field + " must be a JSON array");
        }

        return value;
    }

    private String requireText(
            JsonNode parent,
            String field) {

        JsonNode value =
                parent.get(field);

        if (value == null
                || !value.isTextual()
                || value.asText().isBlank()) {

            throw new IllegalArgumentException(
                    field + " must contain text");
        }

        return value.asText();
    }

    private void requireActor(
            Long actorUserId) {

        if (actorUserId == null
                || actorUserId <= 0) {

            throw new IllegalArgumentException(
                    "Authenticated admin user is required");
        }
    }

    private DraftResponse toDraftResponse(
            LessonDraft draft) {

        return new DraftResponse(
                draft.getLessonId(),
                draft.getBaseVersionNumber(),
                draft.getRevision(),
                toHttpDocument(draft.getDocument()),
                draft.getCreatedByUserId(),
                draft.getUpdatedByUserId(),
                draft.getCreatedAt(),
                draft.getUpdatedAt());
    }

    private VersionSummary toVersionSummary(
            LessonVersion version) {

        return new VersionSummary(
                version.getId(),
                version.getVersionNumber(),
                version.getSource().name(),
                version.getChangeNote(),
                version.getPublishedByUserId(),
                version.getPublishedAt());
    }

    private CategoryLinkResponse toCategoryResponse(
            LessonCategory link) {

        Category category =
                link.getCategory();

        return new CategoryLinkResponse(
                category.getId(),
                category.getCode(),
                category.getNameAr(),
                category.getNameNl(),
                category.getNameFr(),
                category.getNameEn(),
                link.isPrimary(),
                link.getDisplayOrder());
    }

    private MediaAssetResponse toMediaResponse(
            LessonMediaAsset asset) {

        return new MediaAssetResponse(
                asset.getId(),
                asset.getStorageKey(),
                asset.getStorageProvider().name(),
                asset.getOriginalFilename(),
                asset.getMimeType(),
                asset.getSizeBytes(),
                asset.getWidth(),
                asset.getHeight(),
                asset.getSha256(),
                asset.getStatus().name(),
                asset.getUploadedByUserId(),
                asset.getCreatedAt(),
                asset.getArchivedAt());
    }

    private Map<String, Object> toHttpDocument(
            JsonNode document) {

        if (document == null) {
            return null;
        }

        return objectMapper.convertValue(
                document,
                new TypeReference<Map<String, Object>>() {
                });
    }

    private JsonNode toInternalDocument(
            Map<String, Object> document) {

        if (document == null) {
            throw new IllegalArgumentException(
                    "Lesson document is required");
        }

        JsonNode internalDocument =
                objectMapper.valueToTree(document);

        if (internalDocument == null
                || !internalDocument.isObject()) {

            throw new IllegalArgumentException(
                    "Lesson document must be a JSON object");
        }

        return internalDocument;
    }

    private JsonNode copyJson(
            JsonNode document) {

        if (document == null) {
            return null;
        }

        return document.deepCopy();
    }

    private JsonNode removeImageAssetReferences(
            JsonNode document,
            long assetId) {

        if (document == null) {
            return null;
        }

        JsonNode cleaned = copyJson(document);
        removeImageAssetReferencesInPlace(cleaned, assetId);
        return cleaned;
    }

    private void removeImageAssetReferencesInPlace(
            JsonNode node,
            long assetId) {

        if (node == null) {
            return;
        }

        if (node.isObject()) {
            ObjectNode object = (ObjectNode) node;
            JsonNode imageAssetId = object.get("imageAssetId");
            if (imageAssetId != null
                    && imageAssetId.isIntegralNumber()
                    && imageAssetId.asLong() == assetId) {
                object.putNull("imageAssetId");
            }

            object.properties().forEach(entry ->
                    removeImageAssetReferencesInPlace(
                            entry.getValue(),
                            assetId));
        } else if (node.isArray()) {
            node.forEach(child ->
                    removeImageAssetReferencesInPlace(
                            child,
                            assetId));
        }
    }
}
