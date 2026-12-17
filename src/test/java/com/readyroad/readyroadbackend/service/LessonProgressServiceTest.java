package com.readyroad.readyroadbackend.service;

import com.readyroad.readyroadbackend.domain.entity.User;
import com.readyroad.readyroadbackend.domain.repository.LessonRepository;
import com.readyroad.readyroadbackend.domain.repository.UserLessonProgressRepository;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LessonProgressServiceTest {

    @Mock private NotificationService notificationService;
    @Mock private LessonRepository lessonRepository;
    @Mock private UserLessonProgressRepository progressRepository;
    @Mock private UserRepository userRepository;

    @Test
    void locksUserBeforeCheckingForMissingProgressRow() {
        User user = new User();
        user.setPreferredLanguage("ar");
        when(userRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(user));
        when(progressRepository.findByUserIdAndLessonId(1L, 23L)).thenReturn(Optional.empty());

        LessonProgressService service = new LessonProgressService(
                notificationService, lessonRepository, progressRepository, userRepository);
        Map<String, Object> result = service.markPageRead(1L, 23L, 3, 1);

        InOrder calls = inOrder(userRepository, progressRepository);
        calls.verify(userRepository).findByIdForUpdate(1L);
        calls.verify(progressRepository).findByUserIdAndLessonId(1L, 23L);
        calls.verify(progressRepository).save(org.mockito.ArgumentMatchers.argThat(
                progress -> progress.getUserId().equals(1L)
                        && progress.getLessonId().equals(23L)
                        && progress.getPagesRead() == 1
                        && "ar".equals(progress.getLanguageCode())));
        assertEquals("IN_PROGRESS", result.get("status"));
        assertEquals(1, result.get("pagesRead"));
    }
}
