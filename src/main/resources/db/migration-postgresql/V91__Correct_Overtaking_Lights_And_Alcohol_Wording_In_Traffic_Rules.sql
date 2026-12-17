-- Corrections to V90. C35: "gespan" is an animal-drawn vehicle (as on sign C13), not a vehicle
-- combination. Lights: KB 1-12-1975 art. 30 is about using lights at night or in poor visibility.
-- Alcohol: the KB 19-4-2014 amounts for professionals at 0.22 mg/l and above depend on the charge,
-- so only the unambiguous one is kept. Each replacement does nothing if the old text is not there.

UPDATE traffic_rules SET content_en = replace(content_en, 'you may not overtake on the left a combination of vehicles or a vehicle with more than two wheels', 'you may not overtake on the left an animal-drawn vehicle or a vehicle with more than two wheels')
WHERE rule_code = 'RULE_0114' AND position('you may not overtake on the left a combination of vehicles or a vehicle with more than two wheels' in content_en) > 0;

UPDATE traffic_rules SET content_nl = replace(content_nl, '• Rijden zonder de verplichte lichten is', '• De verplichte lichten niet gebruiken tussen het vallen van de avond en het aanbreken van de dag, of wanneer je niet duidelijk kunt zien tot ongeveer 200 m, is')
WHERE rule_code = 'RULE_0184' AND position('• Rijden zonder de verplichte lichten is' in content_nl) > 0;

UPDATE traffic_rules SET content_en = replace(content_en, '• Driving without the required lights is', '• Not using the required lights between nightfall and dawn, or when you cannot see clearly up to about 200 m, is')
WHERE rule_code = 'RULE_0184' AND position('• Driving without the required lights is' in content_en) > 0;

UPDATE traffic_rules SET content_fr = replace(content_fr, '• Rouler sans les feux obligatoires est', '• Ne pas utiliser les feux obligatoires entre la tombée et le lever du jour, ou quand on ne voit pas clairement jusqu''à environ 200 m, est')
WHERE rule_code = 'RULE_0184' AND position('• Rouler sans les feux obligatoires est' in content_fr) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, '• القيادة دون الأضواء الإلزامية مخالفة', '• عدم استعمال الأضواء الإلزامية بين حلول الظلام وطلوع النهار، أو حين لا تمكن الرؤية بوضوح حتى نحو 200 م، مخالفة')
WHERE rule_code = 'RULE_0184' AND position('• القيادة دون الأضواء الإلزامية مخالفة' in content_ar) > 0;

UPDATE traffic_rules SET content_nl = replace(content_nl, '• Beroepschauffeurs: €116 van 0,09 tot minder dan 0,22 mg/l, €179 van 0,22 tot minder dan 0,35 mg/l', '• Beroepschauffeurs zijn al strafbaar vanaf 0,09 mg/l: €116 tot minder dan 0,22 mg/l')
WHERE rule_code = 'RULE_0175' AND position('• Beroepschauffeurs: €116 van 0,09 tot minder dan 0,22 mg/l, €179 van 0,22 tot minder dan 0,35 mg/l' in content_nl) > 0;

UPDATE traffic_rules SET content_en = replace(content_en, '• Professional drivers: €116 from 0.09 to under 0.22 mg/l, €179 from 0.22 to under 0.35 mg/l', '• Professional drivers are already punishable from 0.09 mg/l: €116 up to under 0.22 mg/l')
WHERE rule_code = 'RULE_0175' AND position('• Professional drivers: €116 from 0.09 to under 0.22 mg/l, €179 from 0.22 to under 0.35 mg/l' in content_en) > 0;

UPDATE traffic_rules SET content_fr = replace(content_fr, '• Professionnels : 116 € de 0,09 à moins de 0,22 mg/l, 179 € de 0,22 à moins de 0,35 mg/l', '• Les professionnels sont punissables dès 0,09 mg/l : 116 € jusqu''à moins de 0,22 mg/l')
WHERE rule_code = 'RULE_0175' AND position('• Professionnels : 116 € de 0,09 à moins de 0,22 mg/l, 179 € de 0,22 à moins de 0,35 mg/l' in content_fr) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, '• السائقون المهنيون: 116 يورو من 0,09 إلى أقل من 0,22 ملغ/ل، و179 يورو من 0,22 إلى أقل من 0,35 ملغ/ل', '• السائقون المهنيون يعاقَبون ابتداءً من 0,09 ملغ/ل: 116 يورو إلى أقل من 0,22 ملغ/ل')
WHERE rule_code = 'RULE_0175' AND position('• السائقون المهنيون: 116 يورو من 0,09 إلى أقل من 0,22 ملغ/ل، و179 يورو من 0,22 إلى أقل من 0,35 ملغ/ل' in content_ar) > 0;
