-- Arabic only. The approved term for "bebouwde kom" is المنطقة السكنية, so the same words can no
-- longer mean "woonerf" or "woonwijk". Each replacement follows the Dutch text of its row and does
-- nothing if that exact phrase is not there.

-- bebouwde kom
UPDATE traffic_rules SET content_ar = replace(content_ar, 'ممنوع في المناطق المبنية', 'ممنوع داخل المنطقة السكنية')
WHERE rule_code = 'RULE_0096' AND position('ممنوع في المناطق المبنية' in content_ar) > 0;

-- woonerf
UPDATE traffic_rules SET content_ar = replace(content_ar, 'في مواقف السيارات والمناطق السكنية', 'في مواقف السيارات ومناطق المعيشة المشتركة (woonerf)')
WHERE rule_code = 'RULE_0131' AND position('في مواقف السيارات والمناطق السكنية' in content_ar) > 0;

-- woonwijk
UPDATE traffic_rules SET content_ar = replace(content_ar, 'معظم التقاطعات في المناطق السكنية', 'معظم التقاطعات في الأحياء السكنية')
WHERE rule_code = 'RULE_0131' AND position('معظم التقاطعات في المناطق السكنية' in content_ar) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, 'مناطق 30 كم في المناطق السكنية', 'مناطق 30 كم في الأحياء السكنية')
WHERE rule_code = 'RULE_0019' AND position('مناطق 30 كم في المناطق السكنية' in content_ar) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, 'تخفيف السرعة في المناطق السكنية', 'تخفيف السرعة في الأحياء السكنية')
WHERE rule_code = 'RULE_0065' AND position('تخفيف السرعة في المناطق السكنية' in content_ar) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, 'في المناطق السكنية: كل تقاطع', 'في الأحياء السكنية: كل تقاطع')
WHERE rule_code = 'RULE_0137' AND position('في المناطق السكنية: كل تقاطع' in content_ar) > 0;
