package com.readyroad.readyroadbackend.dto;

import com.readyroad.readyroadbackend.domain.entity.RoadSign;
import com.readyroad.readyroadbackend.domain.entity.SignQuestion;
import com.readyroad.readyroadbackend.domain.enums.SignCategory;
import com.readyroad.readyroadbackend.domain.enums.SignDifficulty;
import com.readyroad.readyroadbackend.service.RoadSignReferenceTextResolver;
import com.readyroad.readyroadbackend.storage.MediaUrlResolver;

import java.util.List;

/**
 * A sign with the text of its active questions, without answer choices or
 * explanations. Built for the admin question list, which needs a whole bank in
 * one response.
 *
 * <p>Question text goes through the same sanitising and reference resolving as
 * {@link RoadSignDetailDto}, so both endpoints show identical wording.</p>
 */
public record RoadSignQuestionListDto(
        Long id,
        String signCode,
        SignCategory category,
        String imagePath,
        String nameNl,
        String nameEn,
        String nameFr,
        String nameAr,
        List<QuestionItem> questions
) {

    public record QuestionItem(
            Long id,
            String questionRef,
            SignDifficulty difficulty,
            String questionNl,
            String questionEn,
            String questionFr,
            String questionAr
    ) {
        static QuestionItem from(SignQuestion q, RoadSignReferenceTextResolver resolver) {
            return new QuestionItem(
                    q.getId(),
                    q.getQuestionRef(),
                    q.getDifficulty(),
                    RoadSignDetailDto.QuestionDto.resolveQuestion(resolver, q.getQuestionType(), q.getQuestionNl(), "NL"),
                    RoadSignDetailDto.QuestionDto.resolveQuestion(resolver, q.getQuestionType(), q.getQuestionEn(), "EN"),
                    RoadSignDetailDto.QuestionDto.resolveQuestion(resolver, q.getQuestionType(), q.getQuestionFr(), "FR"),
                    RoadSignDetailDto.QuestionDto.resolveQuestion(resolver, q.getQuestionType(), q.getQuestionAr(), "AR"));
        }
    }

    public static RoadSignQuestionListDto from(
            RoadSign sign,
            RoadSignReferenceTextResolver resolver,
            MediaUrlResolver mediaUrlResolver) {
        return new RoadSignQuestionListDto(
                sign.getId(),
                sign.getSignCode(),
                sign.getCategory(),
                mediaUrlResolver == null
                        ? sign.getImagePath()
                        : mediaUrlResolver.resolvePublicUrl(sign.getImagePath()),
                sign.getNameNl(),
                sign.getNameEn(),
                sign.getNameFr(),
                sign.getNameAr(),
                sign.getQuestions().stream()
                        .filter(q -> Boolean.TRUE.equals(q.getIsActive()))
                        .map(q -> QuestionItem.from(q, resolver))
                        .toList());
    }
}
