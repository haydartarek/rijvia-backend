package com.readyroad.readyroadbackend.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.readyroad.readyroadbackend.domain.repository.CategoryRepository;
import com.readyroad.readyroadbackend.domain.repository.RoadSignRepository;
import com.readyroad.readyroadbackend.mapper.CategoryMapper;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class CategoryServiceCountCacheTest {

    @Test
    void loadsEverySignOncePerMinute() {
        CategoryRepository categories = mock(CategoryRepository.class);
        RoadSignRepository signs = mock(RoadSignRepository.class);
        when(categories.findAllByIsActiveTrueOrderByDisplayOrderAsc()).thenReturn(List.of());
        when(signs.findAllByIsActiveTrue()).thenReturn(List.of());
        CategoryService service = new CategoryService(categories, signs, mock(CategoryMapper.class),
                mock(CanonicalSignCatalogService.class));
        AtomicLong now = new AtomicLong(1_000_000_000L);
        service.useClock(now::get);

        service.getAllPublicTrafficSignCategories();
        service.getAllPublicTrafficSignCategories();
        verify(signs, times(1)).findAllByIsActiveTrue();

        now.addAndGet(61_000_000_000L);
        service.getAllPublicTrafficSignCategories();
        verify(signs, times(2)).findAllByIsActiveTrue();
    }
}
