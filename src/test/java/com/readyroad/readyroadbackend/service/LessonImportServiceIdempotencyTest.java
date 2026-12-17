package com.readyroad.readyroadbackend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.readyroad.readyroadbackend.domain.entity.Lesson;
import com.readyroad.readyroadbackend.domain.entity.LessonPage;
import com.readyroad.readyroadbackend.domain.entity.LessonVersion;
import com.readyroad.readyroadbackend.domain.enums.LessonVersionSource;
import com.readyroad.readyroadbackend.domain.repository.LessonRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonVersionRepository;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LessonImportServiceIdempotencyTest {

    @Mock
    private LessonRepository lessonRepository;

    @Mock
    private LessonVersionRepository versionRepository;

    private final Map<String, Lesson> storedLessons = new LinkedHashMap<>();
    private final Map<Long, LessonVersion> storedVersions = new LinkedHashMap<>();
    private long nextLessonId = 1;
    private long nextPageId = 1;
    private LessonImportService lessonImportService;

    @BeforeEach
    void setUp() {
        lessonImportService = new LessonImportService(lessonRepository, versionRepository, new ObjectMapper(),
                org.mockito.Mockito.mock(
                        com.readyroad.readyroadbackend.domain.repository.LessonMediaAssetRepository.class));
        when(lessonRepository.findByLessonCode(any())).thenAnswer(invocation ->
                Optional.ofNullable(storedLessons.get(invocation.getArgument(0))));
        when(lessonRepository.saveAndFlush(any(Lesson.class))).thenAnswer(invocation -> {
            Lesson lesson = invocation.getArgument(0);
            if (lesson.getId() == null) {
                ReflectionTestUtils.setField(lesson, "id", nextLessonId++);
            }
            lesson.getPages().forEach(page -> {
                if (page.getId() == null) {
                    ReflectionTestUtils.setField(page, "id", nextPageId++);
                }
            });
            storedLessons.put(lesson.getLessonCode(), lesson);
            return lesson;
        });
        when(versionRepository.findTopByLesson_IdOrderByVersionNumberDesc(any())).thenAnswer(invocation ->
                Optional.ofNullable(storedVersions.get(invocation.<Long>getArgument(0))));
        when(versionRepository.saveAndFlush(any(LessonVersion.class))).thenAnswer(invocation -> {
            LessonVersion version = invocation.getArgument(0);
            storedVersions.put(version.getLesson().getId(), version);
            return version;
        });
    }

    @Test
    void importStoresABaselineCmsVersionForEveryLessonThatHasNone() {
        lessonImportService.importFromClasspath();

        assertThat(storedVersions).hasSize(32);
        assertThat(storedVersions.values()).allSatisfy(version -> {
            assertThat(version.getVersionNumber()).isEqualTo(1);
            assertThat(version.getSource()).isEqualTo(LessonVersionSource.BASELINE);
            assertThat(version.getDocument().path("lesson").path("lessonCode").asText())
                    .isEqualTo(version.getLesson().getLessonCode());
            assertThat(version.getDocument().path("pages").size())
                    .isEqualTo(version.getLesson().getPages().size());
        });
        assertThat(storedVersions.values().stream()
                .map(version -> version.getLesson().getLessonCode()))
                .contains("les-30", "les-31");
    }

    @Test
    void importDoesNotAddOrReplaceVersionsThatAlreadyExist() {
        lessonImportService.importFromClasspath();
        LessonVersion before = storedVersions.get(storedLessons.get("les-30").getId());

        lessonImportService.importFromClasspath();

        assertThat(storedVersions).hasSize(32);
        assertThat(storedVersions.get(storedLessons.get("les-30").getId())).isSameAs(before);
        org.mockito.Mockito.verify(versionRepository, org.mockito.Mockito.times(32))
                .saveAndFlush(any(LessonVersion.class));
    }

    @Test
    void importHealsAnExistingLessonThatLostItsVersionWithoutTouchingOthers() {
        lessonImportService.importFromClasspath();
        Long lessonId = storedLessons.get("les-31").getId();
        storedVersions.remove(lessonId);

        lessonImportService.importFromClasspath();

        assertThat(storedVersions).hasSize(32);
        assertThat(storedVersions.get(lessonId).getVersionNumber()).isEqualTo(1);
    }

    @Test
    void baselineDocumentMatchesTheCmsShapeAndKeepsPageImages() {
        lessonImportService.importFromClasspath();
        Lesson lesson = storedLessons.get("les-0");
        var imageAsset = org.mockito.Mockito.mock(
                com.readyroad.readyroadbackend.domain.entity.LessonMediaAsset.class);
        when(imageAsset.getId()).thenReturn(77L);
        lesson.getPages().get(0).setImageAsset(imageAsset);

        var document = LessonBaselineDocumentFactory.create(new ObjectMapper(), lesson);

        assertThat(document.path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(document.path("lesson").path("title").path("en").asText())
                .isEqualTo(lesson.getTitleEn());
        assertThat(document.path("pages").get(0).path("imageAssetId").asLong()).isEqualTo(77L);
        assertThat(document.path("pages").get(0).has("bulletPointsRaw")).isFalse();
        assertThat(document.path("structuredSections")).isEmpty();
        assertThat(document.path("media")).isEmpty();
        assertThat(document.path("categoryLinks")).isEmpty();
        assertThat(document.path("seo").has("ar")).isTrue();
    }

    @Test
    void identicalCanonicalImportIsSkippedWithoutRebuildingLessons() {
        var firstImport = lessonImportService.importFromClasspath();
        var secondImport = lessonImportService.importFromClasspath();

        assertThat(firstImport.created()).isEqualTo(32);
        assertThat(secondImport.created()).isZero();
        assertThat(secondImport.updated()).isZero();
        assertThat(secondImport.skipped()).isEqualTo(32);
        assertThat(secondImport.errors()).isEmpty();
    }

    @Test
    void manualImportRejectsAnExistingContentChangeWithoutOverwritingIt() {
        lessonImportService.importFromClasspath();
        Lesson mechanics = storedLessons.get("les-31");
        assertThat(mechanics.getTitleAr()).isEqualTo("الإطارات والفرامل وتقنيات السيارة لرخصة القيادة B");
        mechanics.setTitleAr("أساسيات تكنولوجيا السيارة");

        var rejected = lessonImportService.importFromClasspath();
        var repeated = lessonImportService.importFromClasspath();

        assertThat(rejected.updated()).isZero();
        assertThat(rejected.errors()).anySatisfy(error ->
                assertThat(error).contains("les-31", "CMS publication"));
        assertThat(storedLessons.get("les-31").getTitleAr()).isEqualTo("أساسيات تكنولوجيا السيارة");
        assertThat(repeated.updated()).isZero();
        assertThat(repeated.errors()).anySatisfy(error -> assertThat(error).contains("les-31"));
    }

    @Test
    void manualPreviewReportsRestrictedExistingUpdatesWithoutWriting() throws Exception {
        lessonImportService.importFromClasspath();
        Lesson lesson = storedLessons.get("les-31");
        lesson.setTitleEn("Existing CMS title");

        try (var source = getClass().getClassLoader().getResourceAsStream("data/lessons_content.json")) {
            var preview = lessonImportService.preview(source);
            assertThat(preview.updated()).isZero();
            assertThat(preview.errors()).anySatisfy(error ->
                    assertThat(error).contains("les-31", "CMS publication"));
            assertThat(lesson.getTitleEn()).isEqualTo("Existing CMS title");
        }
    }

    @Test
    void manualImportPreservesExistingPageAndMediaWhenContentChanges() {
        lessonImportService.importFromClasspath();
        Lesson lesson = storedLessons.get("les-0");
        LessonPage page = lesson.getPages().get(0);
        var imageAsset = org.mockito.Mockito.mock(
                com.readyroad.readyroadbackend.domain.entity.LessonMediaAsset.class);
        page.setImageAsset(imageAsset);
        page.setContentEn("stale content");

        var rejected = lessonImportService.importFromClasspath();

        assertThat(rejected.errors()).anySatisfy(error -> assertThat(error).contains("les-0"));
        assertThat(storedLessons.get("les-0").getPages().get(0)).isSameAs(page);
        assertThat(page.getContentEn()).isEqualTo("stale content");
        assertThat(storedLessons.get("les-0").getPages().get(0).getImageAsset())
                .isSameAs(imageAsset);
    }

    @Test
    void bootstrapCreatesMissingLessonsOnceAndKeepsTheirInitialVersionsOnRepeatedStartup() {
        var first = lessonImportService.bootstrapFromClasspath();
        LessonPage page = storedLessons.get("les-1").getPages().get(0);
        LessonVersion version = storedVersions.get(storedLessons.get("les-1").getId());

        var second = lessonImportService.bootstrapFromClasspath();

        assertThat(first.created()).isEqualTo(32);
        assertThat(first.errors()).isEmpty();
        assertThat(second.created()).isZero();
        assertThat(second.updated()).isZero();
        assertThat(second.skipped()).isEqualTo(32);
        assertThat(second.errors()).isEmpty();
        assertThat(storedLessons.get("les-1").getPages().get(0)).isSameAs(page);
        assertThat(storedVersions.get(storedLessons.get("les-1").getId())).isSameAs(version);
    }

    @Test
    void bootstrapReportsPublicAndPublishedConflictWithoutReplacingContentOrPageIds() {
        lessonImportService.bootstrapFromClasspath();
        Lesson lesson = storedLessons.get("les-1");
        LessonPage page = lesson.getPages().get(0);
        Long pageId = page.getId();
        LessonVersion version = storedVersions.get(lesson.getId());
        lesson.setTitleNl("Approved local title");

        var result = lessonImportService.bootstrapFromClasspath();

        assertThat(result.updated()).isZero();
        assertThat(result.errors()).anySatisfy(error ->
                assertThat(error).contains("les-1", "public content differs"));
        assertThat(lesson.getTitleNl()).isEqualTo("Approved local title");
        assertThat(lesson.getPages().get(0)).isSameAs(page);
        assertThat(page.getId()).isEqualTo(pageId);
        assertThat(storedVersions.get(lesson.getId())).isSameAs(version);
    }

    @Test
    void bootstrapChecksModernPageIdAndAcceptsMatchingLegacySnapshot() {
        lessonImportService.bootstrapFromClasspath();
        Lesson lesson = storedLessons.get("les-5");
        LessonPage page = lesson.getPages().get(0);
        ObjectNode modern = (ObjectNode) LessonBaselineDocumentFactory.create(
                new ObjectMapper(), lesson);
        ((ObjectNode) modern.path("pages").get(0)).put("pageId", page.getId() + 1000);
        storedVersions.put(lesson.getId(), LessonVersion.cms(lesson, 2,
                modern, "wrong page identity", 1L));

        var conflict = lessonImportService.bootstrapFromClasspath();
        assertThat(conflict.errors()).anySatisfy(error ->
                assertThat(error).contains("les-5", "public content differs"));
        assertThat(lesson.getPages().get(0)).isSameAs(page);

        ObjectNode legacy = (ObjectNode) LessonBaselineDocumentFactory.create(
                new ObjectMapper(), lesson);
        legacy.path("pages").forEach(node -> ((ObjectNode) node).remove("pageId"));
        storedVersions.put(lesson.getId(), LessonVersion.cms(lesson, 2,
                legacy, "historical document", 1L));
        var compatible = lessonImportService.bootstrapFromClasspath();
        assertThat(compatible.errors()).noneSatisfy(error ->
                assertThat(error).contains("les-5"));
        assertThat(legacy.path("pages").get(0).has("pageId")).isFalse();
    }

    @Test
    void bootstrapReportsOutdatedJsonWithoutReplacingNewerCmsPublication() {
        lessonImportService.bootstrapFromClasspath();
        Lesson lesson = storedLessons.get("les-2");
        lesson.setTitleEn("Later CMS title");
        LessonVersion latest = LessonVersion.cms(lesson, 2,
                LessonBaselineDocumentFactory.create(new ObjectMapper(), lesson), "Later publication", 1L);
        storedVersions.put(lesson.getId(), latest);

        var result = lessonImportService.bootstrapFromClasspath();

        assertThat(result.errors()).anySatisfy(error ->
                assertThat(error).contains("les-2", "bootstrap JSON differs"));
        assertThat(result.errors()).noneSatisfy(error ->
                assertThat(error).contains("les-2", "public content differs"));
        assertThat(lesson.getTitleEn()).isEqualTo("Later CMS title");
        assertThat(storedVersions.get(lesson.getId())).isSameAs(latest);
    }

    @Test
    void bootstrapDoesNotInventABaselineForAnExistingLessonWithMissingHistory() {
        lessonImportService.bootstrapFromClasspath();
        Lesson lesson = storedLessons.get("les-3");
        storedVersions.remove(lesson.getId());

        var result = lessonImportService.bootstrapFromClasspath();

        assertThat(result.errors()).anySatisfy(error ->
                assertThat(error).contains("les-3", "published CMS version is missing"));
        assertThat(storedVersions).doesNotContainKey(lesson.getId());
    }

    @Test
    void bootstrapPreservesAnExistingImageAssociation() {
        lessonImportService.bootstrapFromClasspath();
        Lesson lesson = storedLessons.get("les-4");
        LessonPage page = lesson.getPages().get(0);
        var imageAsset = org.mockito.Mockito.mock(
                com.readyroad.readyroadbackend.domain.entity.LessonMediaAsset.class);
        when(imageAsset.getId()).thenReturn(77L);
        when(imageAsset.getLesson()).thenReturn(lesson);
        page.setImageAsset(imageAsset);
        storedVersions.put(lesson.getId(), LessonVersion.cms(lesson, 2,
                LessonBaselineDocumentFactory.create(new ObjectMapper(), lesson), "Image linked", 1L));

        var result = lessonImportService.bootstrapFromClasspath();

        assertThat(result.errors()).isEmpty();
        assertThat(lesson.getPages().get(0)).isSameAs(page);
        assertThat(page.getImageAsset()).isSameAs(imageAsset);
    }
}
