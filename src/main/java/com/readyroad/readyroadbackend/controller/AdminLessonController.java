package com.readyroad.readyroadbackend.controller;

import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.DraftResponse;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.CreateLessonRequest;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.LessonDetail;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.LessonSummary;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.MediaAssetResponse;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.SaveDraftRequest;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.PublishRequest;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.ReconcileRequest;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.ReconcileResult;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.TheoryCategoryResponse;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.VersionSummary;
import com.readyroad.readyroadbackend.service.AdminLessonService;
import com.readyroad.readyroadbackend.util.AuthenticationUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/admin/lessons")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminLessonController {

    private final AdminLessonService adminLessonService;
    private final AuthenticationUtil authenticationUtil;

    @GetMapping
    public ResponseEntity<List<LessonSummary>> listLessons() {

        return ResponseEntity.ok(
                adminLessonService.listLessons());
    }

    @PostMapping
    public ResponseEntity<LessonDetail> createLesson(
            @Valid @RequestBody CreateLessonRequest request,
            Authentication authentication) {

        Long actorUserId =
                authenticationUtil.extractUserId(authentication);

        return ResponseEntity.status(HttpStatus.CREATED).body(
                adminLessonService.createLesson(
                        request,
                        actorUserId));
    }

    @GetMapping("/categories")
    public ResponseEntity<List<TheoryCategoryResponse>> categories() {

        return ResponseEntity.ok(
                adminLessonService.getTheoryCategories());
    }

    @GetMapping("/{idOrCode}")
    public ResponseEntity<LessonDetail> getLesson(
            @PathVariable String idOrCode) {

        return ResponseEntity.ok(
                adminLessonService.getLesson(idOrCode));
    }

    @PostMapping("/{idOrCode}/draft")
    public ResponseEntity<DraftResponse> getOrCreateDraft(
            @PathVariable String idOrCode,
            Authentication authentication) {

        Long actorUserId =
                authenticationUtil.extractUserId(authentication);

        return ResponseEntity.ok(
                adminLessonService.getOrCreateDraft(
                        idOrCode,
                        actorUserId));
    }

    @PutMapping("/{idOrCode}/draft")
    public ResponseEntity<DraftResponse> saveDraft(
            @PathVariable String idOrCode,
            @Valid @RequestBody SaveDraftRequest request,
            Authentication authentication) {

        Long actorUserId =
                authenticationUtil.extractUserId(authentication);

        return ResponseEntity.ok(
                adminLessonService.saveDraft(
                        idOrCode,
                        request.expectedRevision(),
                        request.document(),
                        actorUserId));
    }

    /** Discards the open draft; the expected revision protects against throwing away newer edits. */
    @DeleteMapping("/{idOrCode}/draft")
    public ResponseEntity<Void> discardDraft(
            @PathVariable String idOrCode,
            @RequestParam long expectedRevision) {

        adminLessonService.discardDraft(idOrCode, expectedRevision);

        return ResponseEntity.noContent().build();
    }

    @PostMapping(
            value = "/{idOrCode}/media",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MediaAssetResponse> uploadMedia(
            @PathVariable String idOrCode,
            @RequestParam("file") MultipartFile file,
            @RequestParam(
                    value = "filename",
                    required = false)
            String requestedBaseName,
            Authentication authentication) {

        Long actorUserId =
                authenticationUtil
                        .extractUserId(
                                authentication);

        return ResponseEntity.ok(
                adminLessonService.uploadMedia(
                        idOrCode,
                        file,
                        requestedBaseName,
                        actorUserId));
    }

    @DeleteMapping("/media/{assetId}")
    public ResponseEntity<DraftResponse> purgeMedia(
            @PathVariable Long assetId) {

        return ResponseEntity.ok(
                adminLessonService.purgeMedia(assetId));
    }

    @PostMapping("/{idOrCode}/publish")
    public ResponseEntity<VersionSummary> publish(
            @PathVariable String idOrCode,
            @Valid @RequestBody PublishRequest request,
            Authentication authentication) {

        Long actorUserId =
                authenticationUtil.extractUserId(authentication);

        return ResponseEntity.ok(
                adminLessonService.publishDraft(
                        idOrCode,
                        request.expectedRevision(),
                        request.changeNote(),
                        actorUserId));
    }

    /** Adopts the current public content of one lesson as the next version (no new version when consistent). */
    @PostMapping("/{idOrCode}/reconcile")
    public ResponseEntity<VersionSummary> reconcile(
            @PathVariable String idOrCode,
            @Valid @RequestBody(required = false) ReconcileRequest request) {

        return ResponseEntity.ok(
                adminLessonService.reconcileCurrentContent(
                        idOrCode,
                        request == null ? null : request.changeNote()));
    }

    /** Reconciles every lesson whose public content differs from its latest version; one transaction per lesson. */
    @PostMapping("/reconcile-drift")
    public ResponseEntity<List<ReconcileResult>> reconcileAll(
            @Valid @RequestBody(required = false) ReconcileRequest request) {

        String note = request == null ? null : request.changeNote();
        List<ReconcileResult> results = new java.util.ArrayList<>();
        for (LessonSummary lesson : adminLessonService.listLessons()) {
            try {
                int before = lesson.currentVersion();
                VersionSummary version = adminLessonService.reconcileCurrentContent(
                        lesson.lessonCode(), note);
                results.add(new ReconcileResult(lesson.lessonCode(),
                        version.versionNumber() > before ? "RECONCILED" : "CONSISTENT",
                        version.versionNumber(), null));
            } catch (org.springframework.web.server.ResponseStatusException conflict) {
                results.add(new ReconcileResult(lesson.lessonCode(), "SKIPPED",
                        lesson.currentVersion(), conflict.getReason()));
            } catch (IllegalArgumentException | IllegalStateException invalid) {
                results.add(new ReconcileResult(lesson.lessonCode(), "SKIPPED",
                        lesson.currentVersion(), invalid.getMessage()));
            }
        }
        return ResponseEntity.ok(results);
    }

    /** Restores an earlier version's text and SEO into a new draft; publishing it appends a new version. */
    @PostMapping("/{idOrCode}/versions/{versionNumber}/restore")
    public ResponseEntity<DraftResponse> restoreVersion(
            @PathVariable String idOrCode,
            @PathVariable int versionNumber,
            Authentication authentication) {

        Long actorUserId =
                authenticationUtil.extractUserId(authentication);

        return ResponseEntity.ok(
                adminLessonService.restoreVersionAsDraft(
                        idOrCode,
                        versionNumber,
                        actorUserId));
    }

    @GetMapping("/{idOrCode}/versions")
    public ResponseEntity<List<VersionSummary>> versions(
            @PathVariable String idOrCode) {

        return ResponseEntity.ok(
                adminLessonService.getVersionHistory(idOrCode));
    }
}
