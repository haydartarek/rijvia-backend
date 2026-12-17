ALTER TABLE lesson_versions
    DROP CONSTRAINT lesson_versions_source_check;

ALTER TABLE lesson_versions
    ADD CONSTRAINT lesson_versions_source_check
        CHECK (source IN ('BASELINE', 'CMS', 'CONTENT_RELEASE'));
