package com.readyroad.readyroadbackend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.readyroad.readyroadbackend.domain.entity.Lesson;
import com.readyroad.readyroadbackend.domain.entity.LessonPage;

import java.util.Comparator;
import java.util.List;

/**
 * Builds the CMS "version 1" document of a lesson from its current published
 * rows. The shape mirrors the SQL baseline in migration V68/V81 so a lesson
 * that was created outside the CMS (for example by the lesson importer) can be
 * opened, edited and published like any other lesson.
 */
final class LessonBaselineDocumentFactory {

    static final int SEO_TITLE_MAX_LENGTH = 200;
    static final int SEO_DESCRIPTION_MAX_LENGTH = 600;

    private LessonBaselineDocumentFactory() {
    }

    static ObjectNode create(ObjectMapper objectMapper, Lesson lesson) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("schemaVersion", 1);

        ObjectNode lessonNode = root.putObject("lesson");
        lessonNode.put("lessonCode", lesson.getLessonCode());
        putLanguages(lessonNode.putObject("title"),
                lesson.getTitleAr(), lesson.getTitleNl(), lesson.getTitleFr(), lesson.getTitleEn());
        putLanguages(lessonNode.putObject("description"),
                lesson.getDescriptionAr(), lesson.getDescriptionNl(),
                lesson.getDescriptionFr(), lesson.getDescriptionEn());
        lessonNode.put("icon", lesson.getIcon());
        lessonNode.put("displayOrder", lesson.getDisplayOrder());
        lessonNode.put("estimatedMinutes", lesson.getEstimatedMinutes());
        lessonNode.put("isActive", Boolean.TRUE.equals(lesson.getIsActive()));

        ArrayNode pages = root.putArray("pages");
        List<LessonPage> sortedPages = lesson.getPages().stream()
                .sorted(Comparator.comparing(LessonPage::getPageNumber))
                .toList();

        for (LessonPage page : sortedPages) {
            ObjectNode pageNode = pages.addObject();
            putPageId(pageNode, page.getId());
            pageNode.put("pageNumber", page.getPageNumber());
            putLanguages(pageNode.putObject("title"),
                    page.getTitleAr(), page.getTitleNl(), page.getTitleFr(), page.getTitleEn());
            putLanguages(pageNode.putObject("content"),
                    page.getContentAr(), page.getContentNl(), page.getContentFr(), page.getContentEn());

            if (page.getImageAsset() != null && page.getImageAsset().getId() != null) {
                pageNode.put("imageAssetId", page.getImageAsset().getId());
            } else {
                pageNode.putNull("imageAssetId");
            }
        }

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

    static void putPageId(ObjectNode pageNode, Long pageId) {
        if (pageId == null) {
            pageNode.putNull("pageId");
        } else if (pageId <= Integer.MAX_VALUE) {
            pageNode.put("pageId", pageId.intValue());
        } else {
            pageNode.put("pageId", pageId);
        }
    }

    static boolean matchesPublishedContent(ObjectMapper objectMapper, Lesson lesson, JsonNode published) {
        if (published == null || !published.isObject()
                || !published.path("lesson").isObject()
                || !published.path("pages").isArray()) {
            return false;
        }
        JsonNode current = create(objectMapper, lesson);
        for (String field : List.of("lessonCode", "title", "description", "icon",
                "displayOrder", "estimatedMinutes", "isActive")) {
            if (!sameValue(published.path("lesson").path(field), current.path("lesson").path(field))) {
                return false;
            }
        }
        JsonNode publishedPages = published.path("pages");
        JsonNode currentPages = current.path("pages");
        if (publishedPages.size() != currentPages.size()) {
            return false;
        }
        for (int i = 0; i < currentPages.size(); i++) {
            JsonNode saved = publishedPages.get(i);
            JsonNode live = currentPages.get(i);
            if (!saved.isObject()) {
                return false;
            }
            for (String field : List.of("pageNumber", "title", "content")) {
                if (!sameValue(saved.path(field), live.path(field))) {
                    return false;
                }
            }
            if (!sameValue(imageAssetId(saved), imageAssetId(live))) {
                return false;
            }
            if (saved.has("pageId")
                    && (!saved.path("pageId").isIntegralNumber()
                    || !sameValue(saved.path("pageId"), live.path("pageId")))) {
                return false;
            }
        }
        return true;
    }

    /** V68 baseline documents have no image field on their pages: missing means no image. */
    static JsonNode imageAssetId(JsonNode page) {
        JsonNode value = page.path("imageAssetId");
        return value.isMissingNode() ? NullNode.getInstance() : value;
    }

    static boolean isValidSeoText(JsonNode node, int maxLength) {
        if (node == null || !node.isTextual()) {
            return false;
        }
        String text = node.textValue();
        return !text.isBlank()
                && text.equals(text.strip())
                && text.codePointCount(0, text.length()) <= maxLength
                && !text.contains("<")
                && !text.contains(">")
                && text.codePoints().noneMatch(Character::isISOControl);
    }

    private static boolean sameValue(JsonNode left, JsonNode right) {
        if (left.isNumber() && right.isNumber()) {
            return left.decimalValue().compareTo(right.decimalValue()) == 0;
        }
        return left.equals(right);
    }

    private static void putLanguages(
            ObjectNode node, String ar, String nl, String fr, String en) {
        node.put("ar", ar);
        node.put("nl", nl);
        node.put("fr", fr);
        node.put("en", en);
    }
}
