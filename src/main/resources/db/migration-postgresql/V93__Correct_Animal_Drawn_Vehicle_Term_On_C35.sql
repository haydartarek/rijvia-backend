-- C35 "gespan" / "vehicule attele" is an animal-drawn vehicle (as on sign C13), not a vehicle
-- combination or a convoy (KB 1-12-1975 art. 68.3; "train de vehicules" is the separate term).
-- V91 corrected the traffic rules; this corrects the sign, its questions and one quiz explanation.
-- Stored exam snapshots and lesson pages are not touched: lessons are published through the CMS.

UPDATE road_signs SET
    name_en = replace(replace(name_en, 'a combination of vehicles', 'an animal-drawn vehicle'), 'the combination is slow', 'the animal-drawn vehicle is slow'),
    name_ar = replace(replace(replace(name_ar, 'مجموعة مركبات أو', 'عربة تجرها دواب أو'), 'القافلة', 'العربة'), 'قافلة', 'عربة تجرها دواب'),
    summary_en = replace(replace(summary_en, 'a combination of vehicles', 'an animal-drawn vehicle'), 'the combination is slow', 'the animal-drawn vehicle is slow'),
    summary_ar = replace(replace(replace(summary_ar, 'مجموعة مركبات أو', 'عربة تجرها دواب أو'), 'القافلة', 'العربة'), 'قافلة', 'عربة تجرها دواب'),
    description_en = replace(replace(description_en, 'a combination of vehicles', 'an animal-drawn vehicle'), 'the combination is slow', 'the animal-drawn vehicle is slow'),
    description_ar = replace(replace(replace(description_ar, 'مجموعة مركبات أو', 'عربة تجرها دواب أو'), 'القافلة', 'العربة'), 'قافلة', 'عربة تجرها دواب'),
    driver_guidance_en = replace(replace(driver_guidance_en, 'a combination of vehicles', 'an animal-drawn vehicle'), 'the combination is slow', 'the animal-drawn vehicle is slow'),
    driver_guidance_ar = replace(replace(replace(driver_guidance_ar, 'مجموعة مركبات أو', 'عربة تجرها دواب أو'), 'القافلة', 'العربة'), 'قافلة', 'عربة تجرها دواب'),
    driver_guidance_fr = replace(driver_guidance_fr, 'un train de véhicules ou', 'un attelage ou')
WHERE sign_code = 'C35';

UPDATE sign_questions SET
    question_en = replace(replace(question_en, 'a combination of vehicles', 'an animal-drawn vehicle'), 'the combination is slow', 'the animal-drawn vehicle is slow'),
    question_ar = replace(replace(replace(question_ar, 'مجموعة مركبات أو', 'عربة تجرها دواب أو'), 'القافلة', 'العربة'), 'قافلة', 'عربة تجرها دواب'),
    explanation_en = replace(replace(explanation_en, 'a combination of vehicles', 'an animal-drawn vehicle'), 'the combination is slow', 'the animal-drawn vehicle is slow'),
    explanation_ar = replace(replace(replace(explanation_ar, 'مجموعة مركبات أو', 'عربة تجرها دواب أو'), 'القافلة', 'العربة'), 'قافلة', 'عربة تجرها دواب')
WHERE sign_id IN (SELECT id FROM road_signs WHERE sign_code = 'C35');

UPDATE sign_choices SET
    text_en = replace(replace(text_en, 'a combination of vehicles', 'an animal-drawn vehicle'), 'the combination is slow', 'the animal-drawn vehicle is slow'),
    text_ar = replace(replace(replace(text_ar, 'مجموعة مركبات أو', 'عربة تجرها دواب أو'), 'القافلة', 'العربة'), 'قافلة', 'عربة تجرها دواب')
WHERE question_id IN (SELECT q.id FROM sign_questions q JOIN road_signs s ON s.id = q.sign_id WHERE s.sign_code = 'C35');

UPDATE quiz_questions SET
    explanation_en = replace(replace(explanation_en, 'a combination of vehicles', 'an animal-drawn vehicle'), 'the combination is slow', 'the animal-drawn vehicle is slow')
WHERE position('C35' in explanation_en) > 0 AND position('a combination of vehicles' in explanation_en) > 0;
