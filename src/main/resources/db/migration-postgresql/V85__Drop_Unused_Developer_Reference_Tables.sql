-- Developer exam reference tables and the role reference table are not read or written by
-- the application (no entity, repository or query uses them). Their seed rows came from V6/V7.
-- exam_questions is kept on purpose (empty, reserved for the suspended official exam bank).
DROP TABLE IF EXISTS dev_exam_choices;
DROP TABLE IF EXISTS dev_exam_settings;
DROP TABLE IF EXISTS dev_exam_questions;
DROP TABLE IF EXISTS dev_exam_category_i18n;
DROP TABLE IF EXISTS dev_exam_categories;
DROP TABLE IF EXISTS user_roles;
