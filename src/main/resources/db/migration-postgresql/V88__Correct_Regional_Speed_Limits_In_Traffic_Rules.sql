-- KB 1-12-1975 art. 11: the built-up area limit is 30 km/h in the Brussels Region and the limit
-- outside built-up areas is 90 km/h in the Walloon Region. RULE_0019 gave one figure for all of
-- Belgium. Also removes the stray markup in the Dutch text of RULE_0131. Each replacement does
-- nothing if the exact old text is not there.

UPDATE traffic_rules SET content_nl = replace(content_nl, '• Binnen bebouwde kom: 50 km/u • Buiten bebouwde kom: 70 km/u', '• Binnen bebouwde kom: 50 km/u (Brussels Gewest: 30 km/u) • Buiten bebouwde kom: 70 km/u (Waals Gewest: 90 km/u)')
WHERE rule_code = 'RULE_0019' AND position('• Binnen bebouwde kom: 50 km/u • Buiten bebouwde kom: 70 km/u' in content_nl) > 0;

UPDATE traffic_rules SET content_ar = replace(content_ar, '• داخل المنطقة السكنية: 50 كم/ساعة • خارج المنطقة السكنية: 70 كم/ساعة', '• داخل المنطقة السكنية: 50 كم/ساعة (في إقليم بروكسل: 30 كم/ساعة) • خارج المنطقة السكنية: 70 كم/ساعة (في إقليم والونيا: 90 كم/ساعة)')
WHERE rule_code = 'RULE_0019' AND position('• داخل المنطقة السكنية: 50 كم/ساعة • خارج المنطقة السكنية: 70 كم/ساعة' in content_ar) > 0;

UPDATE traffic_rules SET content_en = replace(content_en, '• Within built-up areas: 50 km/h • Outside built-up areas: 70 km/h', '• Within built-up areas: 50 km/h (Brussels Region: 30 km/h) • Outside built-up areas: 70 km/h (Walloon Region: 90 km/h)')
WHERE rule_code = 'RULE_0019' AND position('• Within built-up areas: 50 km/h • Outside built-up areas: 70 km/h' in content_en) > 0;

UPDATE traffic_rules SET content_fr = replace(content_fr, '• En agglomération : 50 km/h • Hors agglomération : 70 km/h', '• En agglomération : 50 km/h (Région de Bruxelles-Capitale : 30 km/h) • Hors agglomération : 70 km/h (Région wallonne : 90 km/h)')
WHERE rule_code = 'RULE_0019' AND position('• En agglomération : 50 km/h • Hors agglomération : 70 km/h' in content_fr) > 0;

UPDATE traffic_rules SET content_nl = replace(content_nl, 'rotond</u>es', 'rotondes')
WHERE rule_code = 'RULE_0131' AND position('rotond</u>es' in content_nl) > 0;
