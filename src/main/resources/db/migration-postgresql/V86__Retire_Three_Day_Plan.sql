-- The three-day plan is no longer sold or supported by the application.
-- Payment records are never destroyed: every three-day purchase is first copied, unchanged,
-- into a read-only archive table that the application does not read, and then removed from the
-- live purchases table so that the plan can disappear from code and from the CHECK constraint.
-- user_entitlement is per user and is not touched, so any access still running is unaffected.
CREATE TABLE purchases_retired_three_day AS
    SELECT * FROM purchases WHERE plan = 'RIJVIA_3_DAYS';
ALTER TABLE purchases_retired_three_day ADD PRIMARY KEY (id);

DELETE FROM purchases WHERE plan = 'RIJVIA_3_DAYS';

ALTER TABLE purchases DROP CONSTRAINT purchases_plan_check;
ALTER TABLE purchases ADD CONSTRAINT purchases_plan_check
    CHECK (plan IN ('RIJVIA_1_WEEK', 'RIJVIA_2_WEEKS', 'RIJVIA_4_WEEKS'));
