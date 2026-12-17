# Rijvia — permanent architecture rules

Each rule has a check. A rule without an automated check says so.

## Database

1. **Applied migrations never change.** Never edit, rename or delete a file in
   `src/main/resources/db/migration-postgresql`. Fix with a new `V<highest+1>__description.sql`,
   then add its line to `src/test/resources/architecture/migration-checksums.txt`.
   Check: `ArchitectureRulesTest`. (V76 and V77 were edited after being applied; old
   databases then fail Flyway validation.)
2. **Hibernate never writes the schema.** `ddl-auto` is `validate` or `none`. Only Flyway changes tables.
   Check: `ArchitectureRulesTest`.
3. **PostgreSQL only**, in production and in tests. No H2 or MySQL dependency.
   Check: `ArchitectureRulesTest`.
4. **Tests use a disposable PostgreSQL** of the pinned version `postgres:17.6-alpine`.
   Spring tests add `@ContextConfiguration(initializers = PostgresTestDatabase.class)`; the default
   test URL is deliberately unreachable. Check: `ArchitectureRulesTest` (image), the test profile (URL).

## Content

5. **Published content is never overwritten at startup.** Bootstrap creates what is missing and
   reports differences. Check: `LessonBootstrapPostgreSqlIntegrationTest`.
6. **Trusted import flags come only from the bundled file.** An uploaded JSON cannot select
   `REVIEWED_EXACT` or `bootstrapMedia`. Check: `LessonBootstrapPostgreSqlIntegrationTest`.
7. **Lesson images are references, not files.** A fresh install creates the 17 reviewed image
   records; the object storage must already hold the files. No automated check of the storage.

## Operations

8. **A restore must work.** Check: `InstallAndRestoreIntegrationTest` proves the method, not the
   production backup files.
9. **Rehearsals never use the live database** and run on an isolated copy. No automated check.
10. **A notification channel that is not configured leaves its messages untouched.**
    Check: `LearningNotificationOutboxPostgreSqlIntegrationTest`.
