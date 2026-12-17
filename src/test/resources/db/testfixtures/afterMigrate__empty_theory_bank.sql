-- Test-only Flyway callback, loaded by PostgresTestDatabase (never packaged).
-- Migrations seed categories and published theory questions. The older tests build
-- their own, so they start from an empty bank as they did on H2.
DO $guard$
BEGIN
    IF current_database() !~ '^rijvia_test_[0-9a-f]{32}$' THEN
        RAISE EXCEPTION 'Test fixture refused for database: %', current_database();
    END IF;
END;
$guard$;

TRUNCATE TABLE categories, quiz_questions CASCADE;
