-- RULE_0179 (speeding) gave fine amounts that match no current table and mentioned licence points;
-- the Road Traffic Act has no points chapter in force. Amounts: immediate-collection tariff 2026
-- as published on wegcode.be. Ban thresholds: Road Traffic Act art. 29 §3 and art. 38 §1, 3bis.
-- Each update does nothing if the old text is not there.

UPDATE traffic_rules SET content_nl = 'Direct te betalen boete (onmiddellijke inning, tarief 2026):
• Binnen de bebouwde kom, in een zone 30, schoolomgeving, erf of woonerf: €58 tot 10 km/u te snel, daarna €12 per extra km/u. Meer dan 30 km/u te snel: geen onmiddellijke inning, de zaak gaat naar de rechtbank.
• Op andere wegen: €58 tot 10 km/u te snel, daarna €7 per extra km/u. Meer dan 40 km/u te snel: geen onmiddellijke inning, de zaak gaat naar de rechtbank.
• Bij de boete komt een administratieve toeslag.
Rijverbod door de rechter: • Mogelijk bij meer dan 30 km/u te snel (meer dan 20 km/u in de hierboven genoemde zones) • In principe verplicht bij meer dan 40 km/u te snel (meer dan 30 km/u in die zones) | Onmiddellijke intrekking van het rijbewijs kan vanaf dezelfde grenzen als het mogelijke rijverbod | Bedragen kunnen wijzigen: controleer de officiële informatie'
WHERE rule_code = 'RULE_0179' AND position('31-40 km/u: €240 + 1 punt' in content_nl) > 0;

UPDATE traffic_rules SET content_en = 'Fine paid on the spot (immediate collection, 2026 tariff):
• In a built-up area, a zone 30, a school zone, an erf or a woonerf: €58 up to 10 km/h over the limit, then €12 for each additional km/h. More than 30 km/h over: no immediate collection, the case goes to court.
• On other roads: €58 up to 10 km/h over the limit, then €7 for each additional km/h. More than 40 km/h over: no immediate collection, the case goes to court.
• An administrative surcharge is added to the fine.
Driving ban imposed by a judge: • Possible from more than 30 km/h over the limit (more than 20 km/h in the zones above) • In principle compulsory from more than 40 km/h over (more than 30 km/h in those zones) | Immediate withdrawal of the licence is possible from the same thresholds as the optional ban | Amounts can change: check the official information'
WHERE rule_code = 'RULE_0179' AND position('31-40 km/h: €240 + 1 point' in content_en) > 0;

UPDATE traffic_rules SET content_fr = 'Perception immédiate (tarif 2026) :
• En agglomération, en zone 30, aux abords d''une école, en zone résidentielle ou de rencontre : 58 € jusqu''à 10 km/h au-dessus de la limite, puis 12 € par km/h supplémentaire. Plus de 30 km/h au-dessus : pas de perception immédiate, l''affaire va au tribunal.
• Sur les autres routes : 58 € jusqu''à 10 km/h au-dessus de la limite, puis 7 € par km/h supplémentaire. Plus de 40 km/h au-dessus : pas de perception immédiate, l''affaire va au tribunal.
• Une redevance administrative s''ajoute à l''amende.
Déchéance du droit de conduire prononcée par le juge : • Possible au-delà de 30 km/h de dépassement (20 km/h dans les zones ci-dessus) • En principe obligatoire au-delà de 40 km/h (30 km/h dans ces zones) | Le retrait immédiat du permis est possible à partir des mêmes seuils que la déchéance facultative | Les montants peuvent changer : vérifiez l''information officielle'
WHERE rule_code = 'RULE_0179' AND position('31-40 km/h : 240 € + 1 point' in content_fr) > 0;

UPDATE traffic_rules SET content_ar = 'غرامة الدفع الفوري (تعرفة 2026):
• داخل المنطقة السكنية أو منطقة 30 أو محيط المدرسة أو منطقة المعيشة المشتركة (woonerf أو erf): 58 يورو حتى 10 كم/ساعة فوق الحد، ثم 12 يورو عن كل كم/ساعة إضافي. عند تجاوز الحد بأكثر من 30 كم/ساعة لا يوجد دفع فوري، وتُحال القضية إلى المحكمة.
• على الطرق الأخرى: 58 يورو حتى 10 كم/ساعة فوق الحد، ثم 7 يورو عن كل كم/ساعة إضافي. عند تجاوز الحد بأكثر من 40 كم/ساعة لا يوجد دفع فوري، وتُحال القضية إلى المحكمة.
• تُضاف رسوم إدارية إلى الغرامة.
المنع من القيادة بحكم القاضي: • ممكن عند تجاوز الحد بأكثر من 30 كم/ساعة (أكثر من 20 كم/ساعة في المناطق المذكورة أعلاه) • من حيث المبدأ إلزامي عند تجاوزه بأكثر من 40 كم/ساعة (أكثر من 30 كم/ساعة في تلك المناطق) | السحب الفوري لرخصة القيادة ممكن من الحدود نفسها للمنع غير الإلزامي | المبالغ قابلة للتغيير، فتأكد من المعلومات الرسمية'
WHERE rule_code = 'RULE_0179' AND position('31-40 كم/ساعة: 240 يورو + نقطة واحدة' in content_ar) > 0;

UPDATE traffic_rules SET title_ar = 'تجاوز السرعة'
WHERE rule_code = 'RULE_0179' AND title_ar = 'مسرعة';
