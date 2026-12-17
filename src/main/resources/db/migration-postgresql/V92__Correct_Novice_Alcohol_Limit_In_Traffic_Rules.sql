-- There is no separate alcohol limit for new drivers: the Road Traffic Act art. 34 gives 0.2 g/l only to
-- professional drivers. A lower limit for licences under three years was announced on 2026-10-06 but no
-- law or decree was found on 2026-12-14. Each replacement does nothing if the old text is not there.

UPDATE traffic_rules SET content_nl = replace(content_nl, '• Beperkte alcohollimiet (0,2 promille) ', '')
WHERE rule_code = 'RULE_0006' AND position('• Beperkte alcohollimiet (0,2 promille) ' in content_nl) > 0;

UPDATE traffic_rules SET content_en = replace(content_en, '• Limited alcohol limit (0.2 per mille) ', '')
WHERE rule_code = 'RULE_0006' AND position('• Limited alcohol limit (0.2 per mille) ' in content_en) > 0;

UPDATE traffic_rules SET content_fr = replace(content_fr, '• Limite d''alcool limitée (0,2 pour mille) ', '')
WHERE rule_code = 'RULE_0006' AND position('• Limite d''alcool limitée (0,2 pour mille) ' in content_fr) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, '• حد محدود للكحول (0.2 في الألف) ', '')
WHERE rule_code = 'RULE_0006' AND position('• حد محدود للكحول (0.2 في الألف) ' in content_ar) > 0;

UPDATE traffic_rules SET content_nl = replace(content_nl, '• Voor beginnende bestuurders: 0,2 promille', '• Beginnende bestuurders: nu nog geen aparte limiet (een strengere is aangekondigd, maar niet van kracht); 0,2 promille geldt voor beroepschauffeurs')
WHERE rule_code = 'RULE_0032' AND position('• Voor beginnende bestuurders: 0,2 promille' in content_nl) > 0;

UPDATE traffic_rules SET content_en = replace(content_en, '• For novice drivers: 0.2 per mille', '• New drivers: no separate limit yet (a stricter one has been announced but is not in force); 0.2 per mille applies to professional drivers')
WHERE rule_code = 'RULE_0032' AND position('• For novice drivers: 0.2 per mille' in content_en) > 0;

UPDATE traffic_rules SET content_fr = replace(content_fr, '• Pour les conducteurs débutants : 0,2 pour mille', '• Conducteurs débutants : pas encore de limite distincte (une limite plus stricte a été annoncée mais n''est pas en vigueur) ; 0,2 pour mille vaut pour les conducteurs professionnels')
WHERE rule_code = 'RULE_0032' AND position('• Pour les conducteurs débutants : 0,2 pour mille' in content_fr) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, '• للسائقين المبتدئين: 0.2 لكل ميل', '• السائقون المبتدئون: لا يوجد حاليًا حد خاص بهم (أُعلن عن حد أشد لكنه لم يدخل حيز التنفيذ)، أما 0.2 في الألف فيخص السائقين المهنيين')
WHERE rule_code = 'RULE_0032' AND position('• للسائقين المبتدئين: 0.2 لكل ميل' in content_ar) > 0;

UPDATE traffic_rules SET content_nl = replace(content_nl, 'Alcohol limiet: 0,5 promille (0,2 voor starters)', 'Alcohollimiet: 0,5 promille (0,22 mg/l adem)')
WHERE rule_code = 'RULE_0068' AND position('Alcohol limiet: 0,5 promille (0,2 voor starters)' in content_nl) > 0;

UPDATE traffic_rules SET content_en = replace(content_en, 'Alcohol limit: 0.5 per mille (0.2 for starters)', 'Alcohol limit: 0.5 per mille (0.22 mg/l breath)')
WHERE rule_code = 'RULE_0068' AND position('Alcohol limit: 0.5 per mille (0.2 for starters)' in content_en) > 0;

UPDATE traffic_rules SET content_fr = replace(content_fr, 'Limite d''alcool : 0,5 pour mille (0,2 pour les entrées)', 'Limite d''alcool : 0,5 pour mille (0,22 mg/l d''air expiré)')
WHERE rule_code = 'RULE_0068' AND position('Limite d''alcool : 0,5 pour mille (0,2 pour les entrées)' in content_fr) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, 'حد الكحول: 0.5 في الألف (0.2 للمبتدئين)', 'حد الكحول: 0.5 في الألف في الدم (0.22 ملغ/ل في هواء الزفير)')
WHERE rule_code = 'RULE_0068' AND position('حد الكحول: 0.5 في الألف (0.2 للمبتدئين)' in content_ar) > 0;

UPDATE traffic_rules SET content_nl = replace(content_nl, '• Beginnende bestuurder (<2 jaar): 0,2 promille', '• Beginnende bestuurder: nu nog geen aparte limiet (een strengere is aangekondigd, maar niet van kracht)')
WHERE rule_code = 'RULE_0171' AND position('• Beginnende bestuurder (<2 jaar): 0,2 promille' in content_nl) > 0;

UPDATE traffic_rules SET content_en = replace(content_en, '• Novice driver (<2 years): 0.2 per mille', '• New driver: no separate limit yet (a stricter one has been announced but is not in force)')
WHERE rule_code = 'RULE_0171' AND position('• Novice driver (<2 years): 0.2 per mille' in content_en) > 0;

UPDATE traffic_rules SET content_fr = replace(content_fr, '• Conducteur novice (<2 ans) : 0,2 pour mille', '• Conducteur novice : pas encore de limite distincte (une limite plus stricte a été annoncée mais n''est pas en vigueur)')
WHERE rule_code = 'RULE_0171' AND position('• Conducteur novice (<2 ans) : 0,2 pour mille' in content_fr) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, '• سائق مبتدئ (أقل من سنتين): 0.2 لكل ميل', '• السائق المبتدئ: لا يوجد حاليًا حد خاص به (أُعلن عن حد أشد لكنه لم يدخل حيز التنفيذ)')
WHERE rule_code = 'RULE_0171' AND position('• سائق مبتدئ (أقل من سنتين): 0.2 لكل ميل' in content_ar) > 0;

UPDATE traffic_rules SET content_nl = replace(content_nl, '• Professionele chauffeurs: 0,2 promille', '• Professionele chauffeurs: 0,2 promille (0,09 mg/l adem)')
WHERE rule_code = 'RULE_0171' AND position('• Professionele chauffeurs: 0,2 promille' in content_nl) > 0;

UPDATE traffic_rules SET content_en = replace(content_en, '• Professional drivers: 0.2 per mille', '• Professional drivers: 0.2 per mille (0.09 mg/l breath)')
WHERE rule_code = 'RULE_0171' AND position('• Professional drivers: 0.2 per mille' in content_en) > 0;

UPDATE traffic_rules SET content_fr = replace(content_fr, '• Chauffeurs professionnels : 0,2 pour mille', '• Chauffeurs professionnels : 0,2 pour mille (0,09 mg/l d''air expiré)')
WHERE rule_code = 'RULE_0171' AND position('• Chauffeurs professionnels : 0,2 pour mille' in content_fr) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, '• السائقون المحترفون: 0.2 بالألف', '• السائقون المهنيون: 0.2 في الألف (0.09 ملغ/ل في هواء الزفير)')
WHERE rule_code = 'RULE_0171' AND position('• السائقون المحترفون: 0.2 بالألف' in content_ar) > 0;
