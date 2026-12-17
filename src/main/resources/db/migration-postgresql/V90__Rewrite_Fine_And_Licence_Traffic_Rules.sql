-- Traffic rules that described a licence points system, or gave fines that match no current table,
-- are rewritten from the sources noted on each rule (read on wegcode.be and 112.be, 2026-12-14).
-- The Road Traffic Act has no points chapter. Each update runs only if the four old texts are
-- still exactly what they were.

-- RULE_0008: KB 19-4-2014 art. 2 (immediate collection); Road Traffic Act art. 38 and 55
UPDATE traffic_rules SET
    title_nl = 'Overtredingen en gevolgen',
    content_nl = 'Wat kan volgen op een verkeersovertreding:
• Onmiddellijke inning: het bedrag hangt af van de graad van de overtreding; voor snelheid geldt een eigen schaal
• Een minnelijke schikking van het parket, met een hoger bedrag
• Een zaak voor de politierechtbank: een hogere boete en eventueel een rijverbod
• Bij ernstige overtredingen: onmiddellijke intrekking van het rijbewijs
• De rechter kan examens of een opleiding opleggen voor je je rijbewijs terugkrijgt | Overtredingen van de vierde graad gaan naar de rechtbank | Bij een onmiddellijke inning komt een administratieve toeslag | Bedragen kunnen wijzigen: controleer de officiële informatie',
    title_en = 'Violations and consequences',
    content_en = 'What can follow a traffic violation:
• Immediate collection (a fine paid on the spot): the amount depends on the degree of the violation; speeding has its own scale
• An amicable settlement offered by the public prosecutor, at a higher amount
• A case before the police court: a higher fine and possibly a driving ban
• For serious violations: immediate withdrawal of the driving licence
• The judge can require exams or a training course before you get your licence back | Fourth-degree violations go to court | An administrative surcharge is added to an immediate collection | Amounts can change: check the official information',
    title_fr = 'Infractions et conséquences',
    content_fr = 'Ce qui peut suivre une infraction routière :
• La perception immédiate : le montant dépend du degré de l''infraction ; la vitesse a son propre barème
• Une transaction proposée par le parquet, à un montant plus élevé
• Un passage devant le tribunal de police : une amende plus lourde et éventuellement une déchéance du droit de conduire
• Pour les infractions graves : le retrait immédiat du permis
• Le juge peut imposer des examens ou une formation avant la restitution du permis | Les infractions du quatrième degré vont au tribunal | Une redevance administrative s''ajoute à la perception immédiate | Les montants peuvent changer : vérifiez l''information officielle',
    title_ar = 'المخالفات وعواقبها',
    content_ar = 'ما قد يترتب على مخالفة مرورية:
• غرامة الدفع الفوري: يتوقف مبلغها على درجة المخالفة، وللسرعة جدول خاص
• تسوية ودية تعرضها النيابة العامة بمبلغ أعلى
• إحالة إلى محكمة الشرطة: غرامة أكبر وربما منع من القيادة
• في المخالفات الخطيرة: السحب الفوري لرخصة القيادة
• قد يشترط القاضي امتحانات أو دورة تدريبية قبل استعادة الرخصة | مخالفات الدرجة الرابعة تُحال إلى المحكمة | تُضاف رسوم إدارية إلى غرامة الدفع الفوري | المبالغ قابلة للتغيير، فتأكد من المعلومات الرسمية'
WHERE rule_code = 'RULE_0008' AND md5(content_nl || content_en || content_fr || content_ar) = '480c14fcc9cbf554b4799cfdab203ab5';

-- RULE_0078: KB 1-12-1975 art. 45.1; KB 30-9-2005 (second degree)
UPDATE traffic_rules SET
    title_nl = 'Gevaren van overbelading',
    content_nl = 'Te zwaar of slecht geladen rijden is gevaarlijk:
• Langere remweg
• Slechtere wegligging en stuurgedrag
• Banden kunnen oververhitten en klappen
• De ophanging kan beschadigen
• De motor moet harder werken
• Een lading die sleept, valt of de stabiliteit in gevaar brengt is een overtreding van de tweede graad: €128 als onmiddellijke inning | Bij een noodstop stop je mogelijk niet op tijd | In bochten kan het voertuig kantelen | Blijf onder de maximaal toegelaten massa van je inschrijvingsdocumenten | Je bent aansprakelijk voor de schade die je veroorzaakt',
    title_en = 'Dangers of overloading',
    content_en = 'Driving overloaded or badly loaded is dangerous:
• Longer braking distance
• Worse road holding and steering
• Tyres can overheat and burst
• The suspension can be damaged
• The engine has to work harder
• A load that drags, falls or endangers stability is a second-degree violation: €128 paid on the spot | In an emergency you may not stop in time | The vehicle can tip over in a bend | Stay below the maximum authorised mass shown on your registration documents | You are liable for the damage you cause',
    title_fr = 'Dangers de la surcharge',
    content_fr = 'Rouler surchargé ou mal chargé est dangereux :
• Distance de freinage plus longue
• Tenue de route et direction moins bonnes
• Les pneus peuvent surchauffer et éclater
• La suspension peut être endommagée
• Le moteur doit travailler davantage
• Un chargement qui traîne, tombe ou compromet la stabilité est une infraction du deuxième degré : 128 € en perception immédiate | En cas d''urgence, vous risquez de ne pas vous arrêter à temps | Le véhicule peut se renverser dans un virage | Restez sous la masse maximale autorisée indiquée sur vos documents d''immatriculation | Vous êtes responsable des dommages causés',
    title_ar = 'مخاطر الحمولة الزائدة',
    content_ar = 'القيادة بحمولة زائدة أو سيئة التحميل خطيرة:
• مسافة فرملة أطول
• ثبات وتوجيه أضعف
• قد ترتفع حرارة الإطارات وتنفجر
• قد يتضرر نظام التعليق
• يعمل المحرك بجهد أكبر
• الحمولة التي تنجرّ أو تسقط أو تخلّ بثبات المركبة مخالفة من الدرجة الثانية: 128 يورو بالدفع الفوري | قد لا تتوقف في الوقت المناسب عند الطوارئ | قد تنقلب المركبة في المنعطف | لا تتجاوز الكتلة القصوى المسموح بها المذكورة في وثائق تسجيل المركبة | أنت مسؤول عن الأضرار التي تسببها'
WHERE rule_code = 'RULE_0078' AND md5(content_nl || content_en || content_fr || content_ar) = '89f8bac29d05680fdd64d66c2fc7d77b';

-- RULE_0080: KB 1-12-1975 art. 45; KB 30-9-2005 (second degree)
UPDATE traffic_rules SET
    title_nl = 'Controle van de lading',
    content_nl = 'De politie en de wegeninspectie kunnen de lading controleren:
• Of het voertuig overladen is (het kan gewogen worden)
• Of de lading kan verschuiven, slepen of op de weg vallen
• Of de lading de stabiliteit van het voertuig in gevaar brengt
• Een slecht vastgemaakte of onstabiele lading is een overtreding van de tweede graad: €128 als onmiddellijke inning | Ook particulieren kunnen gecontroleerd worden | Controleer de lading voor je vertrekt en tijdens lange ritten',
    title_en = 'Load checks',
    content_en = 'The police and road inspectors can check the load:
• Whether the vehicle is overloaded (it can be weighed)
• Whether the load can slide, drag or fall onto the road
• Whether the load endangers the stability of the vehicle
• A badly secured or unstable load is a second-degree violation: €128 paid on the spot | Private drivers can be checked too | Check the load before you leave and during long trips',
    title_fr = 'Contrôle du chargement',
    content_fr = 'La police et l''inspection routière peuvent contrôler le chargement :
• Si le véhicule est surchargé (il peut être pesé)
• Si le chargement peut glisser, traîner ou tomber sur la route
• Si le chargement compromet la stabilité du véhicule
• Un chargement mal arrimé ou instable est une infraction du deuxième degré : 128 € en perception immédiate | Les particuliers peuvent aussi être contrôlés | Vérifiez le chargement avant de partir et pendant les longs trajets',
    title_ar = 'مراقبة الحمولة',
    content_ar = 'يمكن للشرطة ومفتشي الطرق فحص الحمولة:
• هل المركبة محمّلة فوق طاقتها (يمكن وزنها)
• هل يمكن أن تنزلق الحمولة أو تنجرّ أو تسقط على الطريق
• هل تخلّ الحمولة بثبات المركبة
• الحمولة غير المثبتة جيدًا أو غير المستقرة مخالفة من الدرجة الثانية: 128 يورو بالدفع الفوري | السائق العادي قد يخضع للفحص أيضًا | افحص الحمولة قبل الانطلاق وأثناء الرحلات الطويلة'
WHERE rule_code = 'RULE_0080' AND md5(content_nl || content_en || content_fr || content_ar) = '9870fc2624d74eebaf28b689bb55f293';

-- RULE_0114: Signs C35, C37, C39, C41; KB 30-9-2005 (third degree)
UPDATE traffic_rules SET
    title_nl = 'Borden met een inhaalverbod',
    content_nl = 'Borden met een inhaalverbod:
• C35: vanaf het bord tot en met het volgende kruispunt mag je een gespan of een voertuig met meer dan twee wielen niet links inhalen
• C37 is het einde van het verbod van C35
• C39: een gelijkaardig verbod voor voertuigen voor goederenvervoer van meer dan 3.500 kg; C41 beëindigt het
• C35 of C39 negeren is een overtreding van de derde graad: €191 als onmiddellijke inning | Let op het einde van het verbod of het volgende kruispunt | Lees de onderborden | De rechter kan een rijverbod opleggen',
    title_en = 'Signs banning overtaking',
    content_en = 'Signs that ban overtaking:
• C35: from the sign up to and including the next intersection, you may not overtake on the left a combination of vehicles or a vehicle with more than two wheels
• C37 ends the ban of C35
• C39: a similar ban for goods vehicles over 3,500 kg; C41 ends it
• Ignoring C35 or C39 is a third-degree violation: €191 paid on the spot | Watch for the end of the ban or the next intersection | Read the supplementary plates | A judge can impose a driving ban',
    title_fr = 'Panneaux d''interdiction de dépasser',
    content_fr = 'Panneaux d''interdiction de dépasser :
• C35 : à partir du signal jusqu''au prochain carrefour inclus, il est interdit de dépasser par la gauche un attelage ou un véhicule à plus de deux roues
• C37 marque la fin de l''interdiction du C35
• C39 : une interdiction semblable pour les véhicules de transport de marchandises de plus de 3 500 kg ; C41 y met fin
• Ne pas respecter le C35 ou le C39 est une infraction du troisième degré : 191 € en perception immédiate | Surveillez la fin de l''interdiction ou le prochain carrefour | Lisez les panneaux additionnels | Le juge peut prononcer une déchéance du droit de conduire',
    title_ar = 'إشارات منع التجاوز',
    content_ar = 'إشارات منع التجاوز:
• C35: من الإشارة حتى التقاطع التالي ضمنًا، يُمنع تجاوز عربة تجرها دواب أو مركبة بأكثر من عجلتين من جهة اليسار
• C37 تنهي منع C35
• C39: منع مشابه لمركبات نقل البضائع التي تزيد على 3500 كغ، وتنهيه C41
• مخالفة C35 أو C39 من الدرجة الثالثة: 191 يورو بالدفع الفوري | انتبه لنهاية المنع أو التقاطع التالي | اقرأ اللوحات التكميلية | قد يحكم القاضي بالمنع من القيادة'
WHERE rule_code = 'RULE_0114' AND md5(content_nl || content_en || content_fr || content_ar) = 'db8db01b3fa5ade9acc320ac23815fee';

-- RULE_0119: KB 1-12-1975 art. 16.2, 16.2bis, 16.3, 16.9; KB 30-9-2005 (second degree)
UPDATE traffic_rules SET
    title_nl = 'Rechts inhalen',
    content_nl = 'Inhalen gebeurt links. Rechts mag alleen in de gevallen die de wet voorziet:
• De bestuurder voor je heeft aangegeven links te willen afslaan en is naar links uitgeweken
• Trams op de rijbaan worden in principe rechts ingehaald
• Rijdt het verkeer in rijstroken (bijvoorbeeld in een bebouwde kom met minstens twee stroken in jouw richting, of bij de borden F13 en F15), dan geldt sneller rijden in de ene strook niet als inhalen
• Verboden rechts inhalen is een overtreding van de tweede graad: €128 als onmiddellijke inning | Motorrijders tussen de stroken: hoogstens 50 km/u en niet meer dan 20 km/u sneller dan de andere voertuigen | Slalom niet tussen de rijstroken | Controleer de dode hoek',
    title_en = 'Overtaking on the right',
    content_en = 'Overtaking is done on the left. The right is allowed only in the cases the law provides:
• The driver ahead has signalled a left turn and has moved to the left
• Trams on the carriageway are in principle overtaken on the right
• When traffic moves in lanes (for example in a built-up area with at least two lanes in your direction, or at signs F13 and F15), driving faster in one lane than in another is not counted as overtaking
• Unlawful overtaking on the right is a second-degree violation: €128 paid on the spot | Motorcyclists between lanes: at most 50 km/h and no more than 20 km/h faster than the other vehicles | Do not weave between lanes | Check the blind spot',
    title_fr = 'Dépasser par la droite',
    content_fr = 'Le dépassement se fait par la gauche. La droite n''est permise que dans les cas prévus par la loi :
• Le conducteur devant vous a signalé qu''il va tourner à gauche et s''est porté à gauche
• Les trams sur la chaussée sont en principe dépassés par la droite
• Quand la circulation se fait en files (par exemple en agglomération avec au moins deux bandes dans votre sens, ou aux signaux F13 et F15), rouler plus vite dans une file que dans une autre n''est pas considéré comme un dépassement
• Un dépassement interdit par la droite est une infraction du deuxième degré : 128 € en perception immédiate | Motocyclistes entre les files : au maximum 50 km/h et pas plus de 20 km/h plus vite que les autres véhicules | Ne zigzaguez pas entre les bandes | Vérifiez l''angle mort',
    title_ar = 'التجاوز من جهة اليمين',
    content_ar = 'التجاوز يكون من اليسار، ولا يجوز من اليمين إلا في الحالات التي يحددها القانون:
• إذا أشار السائق أمامك إلى أنه سينعطف يسارًا وتحرك إلى اليسار
• قطارات الترام على الطريق يتم تجاوزها من اليمين من حيث المبدأ
• عندما يسير المرور في مسارات (مثلًا في المنطقة السكنية مع مسارين على الأقل في اتجاهك، أو عند الإشارتين F13 وF15) لا تُعد السرعة الأكبر في مسار مقارنة بآخر تجاوزًا
• التجاوز الممنوع من اليمين مخالفة من الدرجة الثانية: 128 يورو بالدفع الفوري | سائقو الدراجات النارية بين المسارات: 50 كم/ساعة على الأكثر، وبفارق لا يزيد على 20 كم/ساعة عن المركبات الأخرى | لا تتنقل بين المسارات بشكل متعرج | تفقد الزاوية الميتة'
WHERE rule_code = 'RULE_0119' AND md5(content_nl || content_en || content_fr || content_ar) = '9e90bed0db3356e40d286dc3ba346d6c';

-- RULE_0121: Signs C35, C39; KB 30-9-2005 (third degree)
UPDATE traffic_rules SET
    title_nl = 'Gevolgen van verboden inhalen',
    content_nl = 'Waartoe verboden inhalen kan leiden:
• Een frontale botsing, vaak met zeer zware letsels
• Een inhaalverbod (C35 of C39) negeren: derde graad, €191 als onmiddellijke inning
• Een rijverbod door de rechter
• Vervolging en schadeclaims als er iemand gewond raakt | Enkele seconden winnen is het niet waard | Bij twijfel: niet inhalen | Veiligheid gaat voor',
    title_en = 'Consequences of illegal overtaking',
    content_en = 'What illegal overtaking can lead to:
• A head-on collision, often with very serious injuries
• Ignoring an overtaking ban (C35 or C39): third degree, €191 paid on the spot
• A driving ban imposed by a judge
• Prosecution and compensation claims if someone is hurt | Saving a few seconds is not worth it | If in doubt, do not overtake | Safety comes first',
    title_fr = 'Conséquences d''un dépassement interdit',
    content_fr = 'Ce qu''un dépassement interdit peut entraîner :
• Une collision frontale, souvent avec des blessures très graves
• Ne pas respecter une interdiction de dépasser (C35 ou C39) : troisième degré, 191 € en perception immédiate
• Une déchéance du droit de conduire prononcée par le juge
• Des poursuites et des demandes d''indemnisation si quelqu''un est blessé | Gagner quelques secondes n''en vaut pas la peine | En cas de doute, ne dépassez pas | La sécurité d''abord',
    title_ar = 'عواقب التجاوز الممنوع',
    content_ar = 'ما قد يؤدي إليه التجاوز الممنوع:
• اصطدام وجهًا لوجه، غالبًا بإصابات بالغة
• مخالفة منع التجاوز (C35 أو C39): الدرجة الثالثة، 191 يورو بالدفع الفوري
• منع من القيادة يحكم به القاضي
• ملاحقة قضائية ومطالبات بالتعويض إذا أصيب أحد | كسب ثوانٍ لا يستحق المخاطرة | عند الشك لا تتجاوز | السلامة أولًا'
WHERE rule_code = 'RULE_0121' AND md5(content_nl || content_en || content_fr || content_ar) = '58d31c140d4fd28140930782a1bab4cf';

-- RULE_0154: Sign C1; KB 30-9-2005 (third degree)
UPDATE traffic_rules SET
    title_nl = 'Verboden rijrichting (C1)',
    content_nl = 'Bord C1, een rode schijf met een witte balk, betekent verboden richting voor iedere bestuurder:
• Het geldt ook voor fietsers en bromfietsers, tenzij een onderbord hen uitzondert
• Je ziet het vaak aan de uitgang van een straat met eenrichtingsverkeer
• Ertegen inrijden is een overtreding van de derde graad: €191 als onmiddellijke inning | Tegenliggers verwachten je niet | Kijk naar het onderbord | De rechter kan een rijverbod opleggen',
    title_en = 'Prohibited direction (C1)',
    content_en = 'Sign C1, a red disc with a white bar, means no entry in this direction for every driver:
• It also applies to cyclists and moped riders, unless a supplementary plate exempts them
• You often see it at the exit end of a one-way street
• Driving against it is a third-degree violation: €191 paid on the spot | Oncoming traffic does not expect you | Look for a supplementary plate | A judge can impose a driving ban',
    title_fr = 'Sens interdit (C1)',
    content_fr = 'Le signal C1, un disque rouge avec une barre blanche, signifie sens interdit à tout conducteur :
• Il vaut aussi pour les cyclistes et les cyclomotoristes, sauf exception indiquée par un panneau additionnel
• On le voit souvent à la sortie d''une rue à sens unique
• Le franchir est une infraction du troisième degré : 191 € en perception immédiate | Les conducteurs en face ne vous attendent pas | Regardez le panneau additionnel | Le juge peut prononcer une déchéance du droit de conduire',
    title_ar = 'الاتجاه الممنوع (C1)',
    content_ar = 'الإشارة C1، وهي قرص أحمر بشريط أبيض، تعني منع الدخول في هذا الاتجاه على كل سائق:
• تسري أيضًا على راكبي الدراجات والدراجات ذات المحرك الخفيف، ما لم تستثنهم لوحة تكميلية
• تراها كثيرًا عند مخرج شارع ذي اتجاه واحد
• السير بعكسها مخالفة من الدرجة الثالثة: 191 يورو بالدفع الفوري | القادمون من الأمام لا يتوقعونك | انتبه للوحة التكميلية | قد يحكم القاضي بالمنع من القيادة'
WHERE rule_code = 'RULE_0154' AND md5(content_nl || content_en || content_fr || content_ar) = 'cb1d131d3e992c0e524bb03d8ad81077';

-- RULE_0161: Sign C1; KB 30-9-2005 (third degree)
UPDATE traffic_rules SET
    title_nl = 'Gevolgen van het negeren van C1',
    content_nl = 'Als je tegen bord C1 inrijdt:
• Overtreding van de derde graad: €191 als onmiddellijke inning
• De rechter kan een hogere boete en een rijverbod opleggen
• Veroorzaak je een ongeval, dan riskeer je vervolging en schadeclaims | Merk je dat je fout ingereden bent, rij dan niet verder | Herstel de fout alleen als dat veilig kan | Verwittig anderen met je gevarenlichten als dat nodig is',
    title_en = 'Consequences of ignoring sign C1',
    content_en = 'If you drive against sign C1:
• Third-degree violation: €191 paid on the spot
• A judge can impose a higher fine and a driving ban
• If you cause an accident, you risk prosecution and compensation claims | If you realise you entered wrongly, do not carry on | Correct the mistake only when it is safe | Warn others with your hazard lights if needed',
    title_fr = 'Conséquences du non-respect du C1',
    content_fr = 'Si vous roulez à contresens du signal C1 :
• Infraction du troisième degré : 191 € en perception immédiate
• Le juge peut prononcer une amende plus lourde et une déchéance du droit de conduire
• Si vous provoquez un accident, vous risquez des poursuites et des demandes d''indemnisation | Si vous remarquez votre erreur, ne continuez pas | Ne la corrigez que lorsque c''est sans danger | Avertissez les autres avec vos feux de détresse si nécessaire',
    title_ar = 'عواقب مخالفة الإشارة C1',
    content_ar = 'إذا سرت بعكس الإشارة C1:
• مخالفة من الدرجة الثالثة: 191 يورو بالدفع الفوري
• قد يحكم القاضي بغرامة أكبر وبالمنع من القيادة
• إذا تسببت في حادث فقد تتعرض لملاحقة قضائية ومطالبات بالتعويض | إذا انتبهت أنك دخلت خطأً فلا تتابع السير | صحح الخطأ فقط عندما يكون ذلك آمنًا | نبّه الآخرين بأضواء التحذير عند الحاجة'
WHERE rule_code = 'RULE_0161' AND md5(content_nl || content_en || content_fr || content_ar) = 'e75ea2fb6cae5498de194d2f7e9a94d1';

-- RULE_0175: Road Traffic Act art. 34, 35, 37/1; KB 19-4-2014 art. 2, 4
UPDATE traffic_rules SET
    title_nl = 'Alcohol achter het stuur: grenzen en boetes',
    content_nl = 'Wettelijke grens: 0,5 g per liter bloed (0,22 mg per liter uitgeademde lucht). Beroepschauffeurs (vrachtwagen, bus, personenvervoer): 0,2 g (0,09 mg). Onmiddellijke inning volgens de ademtest:
• Van 0,22 tot minder dan 0,35 mg/l: €197
• Van 0,35 tot minder dan 0,44 mg/l: €462
• Van 0,44 tot minder dan 0,50 mg/l: €636
• Beroepschauffeurs: €116 van 0,09 tot minder dan 0,22 mg/l, €179 van 0,22 tot minder dan 0,35 mg/l
• Vanaf 0,50 mg/l: geen onmiddellijke inning, de zaak gaat naar de rechtbank | Dronkenschap of drugs: rechtbank, met rijverbod | Vanaf 0,78 mg/l legt de rechter in principe een alcoholslot op | Veilig is: niet rijden als je gedronken hebt',
    title_en = 'Drink-driving: limits and fines',
    content_en = 'Legal limit: 0.5 g per litre of blood (0.22 mg per litre of exhaled air). Professional drivers (lorry, bus, passenger transport): 0.2 g (0.09 mg). Fine paid on the spot, by breath test result:
• From 0.22 to under 0.35 mg/l: €197
• From 0.35 to under 0.44 mg/l: €462
• From 0.44 to under 0.50 mg/l: €636
• Professional drivers: €116 from 0.09 to under 0.22 mg/l, €179 from 0.22 to under 0.35 mg/l
• From 0.50 mg/l: no immediate collection, the case goes to court | Drunkenness or drugs: court, with a driving ban | From 0.78 mg/l the judge in principle imposes an alcohol interlock | The safe choice: do not drive after drinking',
    title_fr = 'Alcool au volant : limites et amendes',
    content_fr = 'Limite légale : 0,5 g par litre de sang (0,22 mg par litre d''air expiré). Conducteurs professionnels (camion, autobus, transport de personnes) : 0,2 g (0,09 mg). Perception immédiate selon le test d''haleine :
• De 0,22 à moins de 0,35 mg/l : 197 €
• De 0,35 à moins de 0,44 mg/l : 462 €
• De 0,44 à moins de 0,50 mg/l : 636 €
• Professionnels : 116 € de 0,09 à moins de 0,22 mg/l, 179 € de 0,22 à moins de 0,35 mg/l
• À partir de 0,50 mg/l : pas de perception immédiate, l''affaire va au tribunal | Ivresse ou drogues : tribunal, avec déchéance du droit de conduire | À partir de 0,78 mg/l, le juge impose en principe un éthylotest antidémarrage | Le bon choix : ne pas conduire après avoir bu',
    title_ar = 'الكحول والقيادة: الحدود والغرامات',
    content_ar = 'الحد القانوني: 0,5 غ في لتر الدم (0,22 ملغ في لتر هواء الزفير). السائقون المهنيون (شاحنة، حافلة، نقل أشخاص): 0,2 غ (0,09 ملغ). غرامة الدفع الفوري حسب فحص النفَس:
• من 0,22 إلى أقل من 0,35 ملغ/ل: 197 يورو
• من 0,35 إلى أقل من 0,44 ملغ/ل: 462 يورو
• من 0,44 إلى أقل من 0,50 ملغ/ل: 636 يورو
• السائقون المهنيون: 116 يورو من 0,09 إلى أقل من 0,22 ملغ/ل، و179 يورو من 0,22 إلى أقل من 0,35 ملغ/ل
• من 0,50 ملغ/ل: لا دفع فوري، وتُحال القضية إلى المحكمة | السكر أو المخدرات: محكمة مع منع من القيادة | من 0,78 ملغ/ل يفرض القاضي من حيث المبدأ جهاز قفل التشغيل الكحولي | الخيار الآمن: لا تقد بعد الشرب'
WHERE rule_code = 'RULE_0175' AND md5(content_nl || content_en || content_fr || content_ar) = 'bd0e9fdf0928238736200da7bdb548c0';

-- RULE_0178: KB 30-9-2005; KB 19-4-2014 art. 2
UPDATE traffic_rules SET
    title_nl = 'Graden van overtredingen',
    content_nl = 'Veel verkeersovertredingen zijn ingedeeld in graden. Onmiddellijke inning:
• 1e graad (overtredingen die niet in een andere graad staan): €64
• 2e graad: €128 (bijvoorbeeld zonder gordel rijden, of parkeren op een plaats voor personen met een handicap)
• 3e graad: €191 (bijvoorbeeld door rood rijden, of je gsm vasthouden tijdens het rijden)
• 4e graad (de zwaarste): de zaak gaat naar de rechtbank en een rijverbod is verplicht | Snelheid en alcohol hebben een eigen schaal | Er komt een administratieve toeslag bij | De rechter kan hogere boetes opleggen',
    title_en = 'Degrees of violations',
    content_en = 'Many traffic violations are classified by degree. Fine paid on the spot:
• 1st degree (violations not listed in another degree): €64
• 2nd degree: €128 (for example not wearing a seat belt, or parking in a space for people with a disability)
• 3rd degree: €191 (for example running a red light, or holding your phone while driving)
• 4th degree (the most serious): the case goes to court and a driving ban is compulsory | Speeding and alcohol have their own scales | An administrative surcharge is added | A judge can impose higher fines',
    title_fr = 'Les degrés d''infraction',
    content_fr = 'Beaucoup d''infractions routières sont classées en degrés. Perception immédiate :
• 1er degré (infractions non reprises dans un autre degré) : 64 €
• 2e degré : 128 € (par exemple ne pas porter la ceinture, ou se garer sur une place pour personnes handicapées)
• 3e degré : 191 € (par exemple brûler un feu rouge, ou tenir son GSM en conduisant)
• 4e degré (le plus grave) : l''affaire va au tribunal et la déchéance du droit de conduire est obligatoire | La vitesse et l''alcool ont leur propre barème | Une redevance administrative s''ajoute | Le juge peut prononcer des amendes plus lourdes',
    title_ar = 'درجات المخالفات',
    content_ar = 'كثير من مخالفات المرور مصنفة حسب الدرجة. غرامة الدفع الفوري:
• الدرجة الأولى (المخالفات غير المدرجة في درجة أخرى): 64 يورو
• الدرجة الثانية: 128 يورو (مثل عدم ربط حزام الأمان، أو الاصطفاف في موقف ذوي الإعاقة)
• الدرجة الثالثة: 191 يورو (مثل تجاوز الإشارة الحمراء، أو إمساك الهاتف أثناء القيادة)
• الدرجة الرابعة (الأخطر): تُحال القضية إلى المحكمة والمنع من القيادة إلزامي | للسرعة والكحول جدولان خاصان | تُضاف رسوم إدارية | قد يحكم القاضي بغرامات أكبر'
WHERE rule_code = 'RULE_0178' AND md5(content_nl || content_en || content_fr || content_ar) = '4875c5cbf3066ae134816d619b3bf6d5';

-- RULE_0180: KB 30-9-2005 (red light third degree, steady amber second degree); KB 19-4-2014 art. 2
UPDATE traffic_rules SET
    title_nl = 'Door rood of oranje rijden',
    content_nl = 'Rode en oranje lichten:
• Rood: je mag de stopstreep, of zonder streep het licht zelf, niet voorbijrijden. Door rood rijden is een overtreding van de derde graad: €191 als onmiddellijke inning
• Vast oranje: je mag de stopstreep niet voorbijrijden, behalve als je zo dichtbij bent dat je niet meer veilig kunt stoppen. Doorrijden terwijl je kon stoppen is een overtreding van de tweede graad: €128
• De rechter kan ook een rijverbod opleggen | Een ongeval op een kruispunt kan zeer zwaar zijn | Bereid je voor om te stoppen wanneer het licht oranje wordt | Er komt een administratieve toeslag bij',
    title_en = 'Running a red or amber light',
    content_en = 'Red and amber lights:
• Red: you must not pass the stop line, or the light itself if there is no line. Running a red light is a third-degree violation: €191 paid on the spot
• Steady amber: you must not pass the stop line, unless you are so close that you can no longer stop safely. Driving on when you could have stopped is a second-degree violation: €128
• A judge can also impose a driving ban | A crash at a junction can be very serious | Be ready to stop when the light turns amber | An administrative surcharge is added',
    title_fr = 'Franchir un feu rouge ou orange',
    content_fr = 'Feux rouges et orange :
• Rouge : vous ne pouvez pas franchir la ligne d''arrêt, ou le feu lui-même s''il n''y a pas de ligne. Brûler un feu rouge est une infraction du troisième degré : 191 € en perception immédiate
• Orange fixe : vous ne pouvez pas franchir la ligne d''arrêt, sauf si vous en êtes si près que vous ne pouvez plus vous arrêter en sécurité. Passer alors que vous pouviez vous arrêter est une infraction du deuxième degré : 128 €
• Le juge peut aussi prononcer une déchéance du droit de conduire | Un accident à un carrefour peut être très grave | Préparez-vous à vous arrêter quand le feu passe à l''orange | Une redevance administrative s''ajoute',
    title_ar = 'تجاوز الإشارة الحمراء أو البرتقالية',
    content_ar = 'الإشارتان الحمراء والبرتقالية:
• الأحمر: لا تتجاوز خط الوقوف، أو الإشارة نفسها إن لم يوجد خط. تجاوزها مخالفة من الدرجة الثالثة: 191 يورو بالدفع الفوري
• البرتقالي الثابت: لا تتجاوز خط الوقوف إلا إذا كنت قريبًا منه بحيث لا يمكنك التوقف بأمان. المرور رغم إمكان التوقف مخالفة من الدرجة الثانية: 128 يورو
• قد يحكم القاضي أيضًا بالمنع من القيادة | حادث التقاطع قد يكون خطيرًا جدًا | استعد للتوقف عندما تتحول الإشارة إلى البرتقالي | تُضاف رسوم إدارية'
WHERE rule_code = 'RULE_0180' AND md5(content_nl || content_en || content_fr || content_ar) = '27b884a727b32bf0f8fac55d88c54697';

-- RULE_0181: KB 1-12-1975 art. 24, 25.1; KB 30-9-2005; KB 19-4-2014 art. 2
UPDATE traffic_rules SET
    title_nl = 'Parkeerovertredingen en boetes',
    content_nl = 'Boetes voor stilstaan en parkeren (onmiddellijke inning):
• Tweede graad, €128: stilstaan of parkeren waar het duidelijk gevaarlijk is, bijvoorbeeld op het trottoir (tenzij een plaatselijke regeling het toelaat), op een fietspad, op of minder dan 3 m vóór een oversteekplaats, in een tunnel of onderbrug, of in een bocht of nabij een top met onvoldoende zicht
• Tweede graad, €128: parkeren op een plaats voor personen met een handicap
• Veel andere parkeerovertredingen zijn van de eerste graad: €64 | Betalend parkeren en de blauwe zone volgen plaatselijke regels | Lees de borden en onderborden | Er komt een administratieve toeslag bij',
    title_en = 'Parking violations and fines',
    content_en = 'Fines for stopping and parking (paid on the spot):
• Second degree, €128: stopping or parking where it is clearly dangerous, for example on the pavement (unless a local rule allows it), on a cycle path, on a crossing or less than 3 m before it, in a tunnel or underpass, or on a bend or near a crest with poor visibility
• Second degree, €128: parking in a space for people with a disability
• Many other parking violations are first degree: €64 | Paid parking and blue zones follow local rules | Read the signs and supplementary plates | An administrative surcharge is added',
    title_fr = 'Infractions de stationnement et amendes',
    content_fr = 'Amendes d''arrêt et de stationnement (perception immédiate) :
• Deuxième degré, 128 € : s''arrêter ou stationner là où c''est manifestement dangereux, par exemple sur le trottoir (sauf règlement local), sur une piste cyclable, sur un passage ou à moins de 3 m avant celui-ci, dans un tunnel ou un passage inférieur, ou dans un virage ou près d''un sommet sans visibilité suffisante
• Deuxième degré, 128 € : stationner sur une place pour personnes handicapées
• Beaucoup d''autres infractions de stationnement sont du premier degré : 64 € | Le stationnement payant et la zone bleue suivent des règles locales | Lisez les signaux et les panneaux additionnels | Une redevance administrative s''ajoute',
    title_ar = 'مخالفات الاصطفاف وغراماتها',
    content_ar = 'غرامات التوقف والاصطفاف (الدفع الفوري):
• الدرجة الثانية، 128 يورو: التوقف أو الاصطفاف حيث يشكل خطرًا واضحًا، مثل الرصيف (إلا إذا أجازه نظام محلي)، أو مسار الدراجات، أو على معبر أو قبله بأقل من 3 م، أو في نفق أو ممر سفلي، أو في منعطف أو قرب قمة طريق بلا رؤية كافية
• الدرجة الثانية، 128 يورو: الاصطفاف في موقف مخصص لذوي الإعاقة
• كثير من مخالفات الاصطفاف الأخرى من الدرجة الأولى: 64 يورو | الاصطفاف المدفوع والمنطقة الزرقاء يخضعان لأنظمة محلية | اقرأ الإشارات واللوحات التكميلية | تُضاف رسوم إدارية'
WHERE rule_code = 'RULE_0181' AND md5(content_nl || content_en || content_fr || content_ar) = '2828ea2229caca07bd273684ca77a4e0';

-- RULE_0182: KB 1-12-1975 art. 8.4; KB 30-9-2005 (third degree)
UPDATE traffic_rules SET
    title_nl = 'Gsm achter het stuur',
    content_nl = 'Elektronische toestellen met een scherm:
• Tijdens het rijden mag je een mobiel elektronisch toestel met een scherm niet gebruiken, vasthouden of bedienen
• Een smartphone in een geschikte houder aan het voertuig mag je bijvoorbeeld voor navigatie gebruiken
• Wachten voor een rood licht of in de file is geen stilstaan of parkeren: het verbod blijft gelden
• Het is een overtreding van de derde graad: €191 als onmiddellijke inning, en de rechter kan een rijverbod opleggen | Stel de navigatie in voor je vertrekt | Heb je het toestel nodig, parkeer dan op een veilige plaats | Er komt een administratieve toeslag bij',
    title_en = 'Mobile phone while driving',
    content_en = 'Electronic devices with a screen:
• While driving you must not use, hold or handle a mobile electronic device with a screen
• A smartphone in a suitable holder fixed to the vehicle may be used, for example for navigation
• Waiting at a red light or in a queue is not stopping or parking: the ban still applies
• It is a third-degree violation: €191 paid on the spot, and a judge can impose a driving ban | Set up navigation before you leave | If you need the device, park somewhere safe | An administrative surcharge is added',
    title_fr = 'GSM au volant',
    content_fr = 'Appareils électroniques avec écran :
• En conduisant, vous ne pouvez ni utiliser, ni tenir, ni manipuler un appareil électronique mobile doté d''un écran
• Un smartphone placé dans un support adapté fixé au véhicule peut servir, par exemple, à la navigation
• Attendre au feu rouge ou dans une file n''est pas être à l''arrêt ou en stationnement : l''interdiction reste valable
• C''est une infraction du troisième degré : 191 € en perception immédiate, et le juge peut prononcer une déchéance | Réglez la navigation avant de partir | Si vous avez besoin de l''appareil, garez-vous en lieu sûr | Une redevance administrative s''ajoute',
    title_ar = 'الهاتف أثناء القيادة',
    content_ar = 'الأجهزة الإلكترونية ذات الشاشة:
• أثناء القيادة لا يجوز استعمال جهاز إلكتروني محمول ذي شاشة ولا إمساكه ولا التعامل معه باليد
• يجوز استعمال الهاتف المثبت في حامل مناسب بالمركبة، مثلًا للملاحة
• الانتظار عند الإشارة الحمراء أو في الازدحام ليس توقفًا ولا اصطفافًا، فيبقى المنع ساريًا
• المخالفة من الدرجة الثالثة: 191 يورو بالدفع الفوري، وقد يحكم القاضي بالمنع من القيادة | اضبط الملاحة قبل الانطلاق | إذا احتجت الجهاز فاصطف في مكان آمن | تُضاف رسوم إدارية'
WHERE rule_code = 'RULE_0182' AND md5(content_nl || content_en || content_fr || content_ar) = '8d5865808d261665d3b3e38755643ea6';

-- RULE_0183: KB 1-12-1975 art. 35.1.1; KB 30-9-2005 (second degree)
UPDATE traffic_rules SET
    title_nl = 'Gordel en kinderzitjes',
    content_nl = 'Gordel en kinderbeveiliging:
• Bestuurder en passagiers dragen de gordel op elke zitplaats die ermee uitgerust is, voor en achter
• Kinderen van minder dan 18 jaar en kleiner dan 135 cm moeten worden vervoerd in een voor hen geschikt kinderbeveiligingssysteem
• Zonder gordel rijden is een overtreding van de tweede graad: €128 als onmiddellijke inning | Maak de gordels vast voor je vertrekt | Kies het systeem volgens de lengte en het gewicht van het kind | Plaats het volgens de handleiding',
    title_en = 'Seat belts and child seats',
    content_en = 'Seat belts and child restraints:
• The driver and passengers wear the seat belt on every seat that has one, front and rear
• Children under 18 who are shorter than 135 cm must travel in a child restraint suited to them
• Not wearing the seat belt is a second-degree violation: €128 paid on the spot | Fasten the belts before moving off | Choose the restraint for the child''s height and weight | Fit it according to the manual',
    title_fr = 'Ceinture et sièges pour enfants',
    content_fr = 'Ceinture et dispositifs pour enfants :
• Le conducteur et les passagers portent la ceinture à chaque place qui en est équipée, à l''avant comme à l''arrière
• Les enfants de moins de 18 ans et de moins de 135 cm doivent être transportés dans un dispositif de retenue adapté
• Ne pas porter la ceinture est une infraction du deuxième degré : 128 € en perception immédiate | Attachez les ceintures avant de démarrer | Choisissez le dispositif selon la taille et le poids de l''enfant | Installez-le selon la notice',
    title_ar = 'حزام الأمان ومقاعد الأطفال',
    content_ar = 'حزام الأمان وأنظمة حماية الأطفال:
• يربط السائق والركاب الحزام في كل مقعد مزود به، في الأمام والخلف
• الأطفال دون 18 سنة والأقصر من 135 سم يجب نقلهم في نظام حماية للأطفال مناسب لهم
• عدم ربط الحزام مخالفة من الدرجة الثانية: 128 يورو بالدفع الفوري | اربطوا الأحزمة قبل الانطلاق | اختر المقعد حسب طول الطفل ووزنه | ثبّته حسب دليل الاستعمال'
WHERE rule_code = 'RULE_0183' AND md5(content_nl || content_en || content_fr || content_ar) = '41e1362d583753d0b19fb7189102c722';

-- RULE_0184: KB 1-12-1975 art. 30, 45.1, 81.1.3, 81.4.1; KB 30-9-2005 (lights second degree)
UPDATE traffic_rules SET
    title_nl = 'Technische gebreken',
    content_nl = 'Je voertuig moet in goede staat zijn:
• Rijden zonder de verplichte lichten is een overtreding van de tweede graad: €128 als onmiddellijke inning
• Profieldiepte in de hoofdgroeven van de banden: minstens 1,6 mm (bromfietsen: 1 mm)
• Remmen, stuurinrichting en andere uitrusting moeten altijd in goede staat van werking zijn
• De lading mag niet vallen, slepen of de stabiliteit in gevaar brengen | Laat de technische keuring op tijd uitvoeren | Controleer lichten en banden regelmatig | Rij niet met een gevaarlijk voertuig',
    title_en = 'Technical defects',
    content_en = 'Your vehicle must be in good condition:
• Driving without the required lights is a second-degree violation: €128 paid on the spot
• Tread depth in the main grooves of the tyres: at least 1.6 mm (mopeds: 1 mm)
• Brakes, steering and other equipment must always be in good working order
• The load must not fall, drag or endanger stability | Have the technical inspection done on time | Check lights and tyres regularly | Do not drive a dangerous vehicle',
    title_fr = 'Défauts techniques',
    content_fr = 'Votre véhicule doit être en bon état :
• Rouler sans les feux obligatoires est une infraction du deuxième degré : 128 € en perception immédiate
• Profondeur des rainures principales des pneus : au moins 1,6 mm (cyclomoteurs : 1 mm)
• Les freins, la direction et les autres équipements doivent toujours être en bon état de fonctionnement
• Le chargement ne peut pas tomber, traîner ou compromettre la stabilité | Faites le contrôle technique à temps | Vérifiez régulièrement les feux et les pneus | Ne roulez pas avec un véhicule dangereux',
    title_ar = 'الأعطال الفنية',
    content_ar = 'يجب أن تكون مركبتك بحالة جيدة:
• القيادة دون الأضواء الإلزامية مخالفة من الدرجة الثانية: 128 يورو بالدفع الفوري
• عمق نقشة الإطار في الأخاديد الرئيسية: 1,6 مم على الأقل (الدراجات ذات المحرك الخفيف: 1 مم)
• يجب أن تعمل الفرامل وجهاز التوجيه وسائر التجهيزات بحالة سليمة دائمًا
• لا يجوز أن تسقط الحمولة أو تنجرّ أو تخلّ بالثبات | أجرِ الفحص الفني في موعده | افحص الأضواء والإطارات بانتظام | لا تقد مركبة خطرة'
WHERE rule_code = 'RULE_0184' AND md5(content_nl || content_en || content_fr || content_ar) = '9fcddb71e2fc06508175e886e3f6c755';

-- RULE_0185: Road Traffic Act art. 37/1, 38 (1, 3, 5, 6), 55
UPDATE traffic_rules SET
    title_nl = 'Rijbewijs: rijverbod en herstelexamens',
    content_nl = 'Wat er met je rijbewijs kan gebeuren:
• Onmiddellijke intrekking, op bevel van het parket, bij ernstige overtredingen, bijvoorbeeld meer dan 30 km/u te snel (meer dan 20 km/u in de bebouwde kom of een zone 30)
• Een rijverbod door de rechter, van 8 dagen tot 5 jaar of langer
• Voor je je rijbewijs terugkrijgt, kan de rechter een theoretisch of praktisch examen, een medisch of psychologisch onderzoek of een opleiding opleggen
• Heb je rijbewijs B minder dan twee jaar, dan zijn voor bepaalde overtredingen een rijverbod en een examen verplicht
• Bepaalde zware overtredingen opnieuw begaan binnen drie jaar: minstens drie maanden rijverbod en vier examens | De rechter kan een alcoholslot opleggen | Rij niet zolang je rijbewijs ingetrokken is of je een rijverbod hebt',
    title_en = 'Your driving licence: bans and exams',
    content_en = 'What can happen to your driving licence:
• Immediate withdrawal, ordered by the public prosecutor, for serious violations, for example more than 30 km/h over the speed limit (more than 20 km/h in a built-up area or a zone 30)
• A driving ban imposed by a judge, from 8 days to 5 years or longer
• Before you get the licence back, the judge can require a theory or practical exam, a medical or psychological examination, or a training course
• If you have held licence B for less than two years, a ban and an exam are compulsory for certain offences
• Repeating certain serious offences within three years: a ban of at least three months and four exams | A judge can impose an alcohol interlock | Do not drive while your licence is withdrawn or you are banned',
    title_fr = 'Permis : déchéance et examens',
    content_fr = 'Ce qui peut arriver à votre permis de conduire :
• Un retrait immédiat, ordonné par le parquet, pour des infractions graves, par exemple plus de 30 km/h au-dessus de la limite (plus de 20 km/h en agglomération ou en zone 30)
• Une déchéance du droit de conduire prononcée par le juge, de 8 jours à 5 ans ou davantage
• Avant la restitution du permis, le juge peut imposer un examen théorique ou pratique, un examen médical ou psychologique, ou une formation
• Si vous avez le permis B depuis moins de deux ans, la déchéance et un examen sont obligatoires pour certaines infractions
• Récidive de certaines infractions graves dans les trois ans : déchéance d''au moins trois mois et quatre examens | Le juge peut imposer un éthylotest antidémarrage | Ne conduisez pas tant que le permis est retiré ou que vous êtes déchu',
    title_ar = 'رخصة القيادة: المنع والامتحانات',
    content_ar = 'ما قد يحدث لرخصة قيادتك:
• سحب فوري بأمر من النيابة العامة في المخالفات الخطيرة، مثل تجاوز السرعة القصوى بأكثر من 30 كم/ساعة (أكثر من 20 كم/ساعة في المنطقة السكنية أو منطقة 30)
• منع من القيادة يحكم به القاضي، من 8 أيام إلى 5 سنوات أو أكثر
• قبل استعادة الرخصة قد يشترط القاضي امتحانًا نظريًا أو عمليًا، أو فحصًا طبيًا أو نفسيًا، أو دورة تدريبية
• إذا كانت رخصة B لديك منذ أقل من سنتين فالمنع والامتحان إلزاميان في مخالفات معينة
• تكرار مخالفات خطيرة معينة خلال ثلاث سنوات: منع لا يقل عن ثلاثة أشهر وأربعة امتحانات | قد يفرض القاضي جهاز قفل التشغيل الكحولي | لا تقد ما دامت رخصتك مسحوبة أو أنت ممنوع من القيادة'
WHERE rule_code = 'RULE_0185' AND md5(content_nl || content_en || content_fr || content_ar) = 'd54cd180da47bb4171e0b3f156988449';

-- RULE_0188: 112.be (FPS Home Affairs): 112 ambulance and fire, 101 urgent police
UPDATE traffic_rules SET
    title_nl = 'Hulpdiensten bellen',
    content_nl = 'Wie bel je:
• 112: ambulance en brandweer, bijvoorbeeld bij gewonden, brand of gevaarlijke stoffen
• 101: dringende politiehulp
• Geef door waar je bent, hoeveel voertuigen betrokken zijn, hoeveel gewonden er zijn en wat er gebeurd is | 112 is gratis | Blijf kalm en aan de lijn | Volg de instructies van de operator',
    title_en = 'Calling the emergency services',
    content_en = 'Who to call:
• 112: ambulance and fire brigade, for example for injured people, a fire or dangerous substances
• 101: urgent police help
• Say where you are, how many vehicles are involved, how many people are injured and what happened | 112 is free | Stay calm and stay on the line | Follow the operator''s instructions',
    title_fr = 'Appeler les services de secours',
    content_fr = 'Qui appeler :
• 112 : ambulance et pompiers, par exemple en cas de blessés, d''incendie ou de matières dangereuses
• 101 : aide policière urgente
• Indiquez où vous êtes, combien de véhicules sont impliqués, combien de blessés il y a et ce qui s''est passé | Le 112 est gratuit | Restez calme et en ligne | Suivez les instructions de l''opérateur',
    title_ar = 'الاتصال بخدمات الطوارئ',
    content_ar = 'بمن تتصل:
• 112: الإسعاف والإطفاء، مثلًا عند وجود مصابين أو حريق أو مواد خطرة
• 101: مساعدة الشرطة العاجلة
• اذكر مكانك وعدد المركبات المعنية وعدد المصابين وما حدث | الاتصال بالرقم 112 مجاني | ابق هادئًا ولا تقطع الخط | اتبع تعليمات المجيب'
WHERE rule_code = 'RULE_0188' AND md5(content_nl || content_en || content_fr || content_ar) = '3a64363f6acd2802b1cfefc3676f5412';

-- RULE_0206: KB 1-12-1975 art. 23.1, 24, 70.2.1 3 (E9a, E9e, E9f); KB 30-9-2005 (second degree)
UPDATE traffic_rules SET
    title_nl = 'Parkeren op trottoir of berm',
    content_nl = 'Parkeren op het trottoir of de berm:
• In principe mag je niet op het trottoir stilstaan of parkeren, tenzij een plaatselijke regeling het toelaat
• E9e: verplicht volledig op het trottoir of de berm parkeren
• E9f: verplicht deels op het trottoir of de berm en deels op de rijbaan parkeren
• E9a betekent alleen dat parkeren toegelaten is; het zet je niet op het trottoir
• Verboden parkeren op het trottoir is een overtreding van de tweede graad: €128 als onmiddellijke inning | Hinder geen voetgangers, rolstoelen of kinderwagens | Volg de markeringen en onderborden | Op een berm die voetgangers moeten volgen, laat je aan de buitenkant minstens 1,50 m vrij',
    title_en = 'Parking on the pavement or verge',
    content_en = 'Parking on the pavement or verge:
• As a rule you may not stop or park on the pavement, unless a local rule allows it
• E9e: you must park entirely on the pavement or verge
• E9f: you must park partly on the pavement or verge and partly on the carriageway
• E9a only means that parking is allowed; it does not put you on the pavement
• Unlawful parking on the pavement is a second-degree violation: €128 paid on the spot | Do not obstruct pedestrians, wheelchairs or pushchairs | Follow the markings and supplementary plates | On a verge that pedestrians must use, leave at least 1.50 m free on the outer side',
    title_fr = 'Stationnement sur trottoir ou accotement',
    content_fr = 'Stationner sur le trottoir ou l''accotement :
• En principe, on ne peut ni s''arrêter ni stationner sur le trottoir, sauf règlement local
• E9e : stationnement obligatoire entièrement sur le trottoir ou l''accotement
• E9f : stationnement obligatoire en partie sur le trottoir ou l''accotement et en partie sur la chaussée
• E9a signifie seulement que le stationnement est autorisé ; il ne vous place pas sur le trottoir
• Stationner illégalement sur le trottoir est une infraction du deuxième degré : 128 € en perception immédiate | Ne gênez pas les piétons, les fauteuils roulants ni les poussettes | Suivez les marquages et les panneaux additionnels | Sur un accotement que les piétons doivent emprunter, laissez au moins 1,50 m libre du côté extérieur',
    title_ar = 'الاصطفاف على الرصيف أو حافة الطريق',
    content_ar = 'الاصطفاف على الرصيف أو حافة الطريق:
• من حيث المبدأ لا يجوز التوقف أو الاصطفاف على الرصيف إلا إذا أجازه نظام محلي
• E9e: يجب الاصطفاف كليًا على الرصيف أو حافة الطريق
• E9f: يجب الاصطفاف جزئيًا على الرصيف أو الحافة وجزئيًا على قارعة الطريق
• E9a تعني فقط أن الاصطفاف مسموح، ولا تجيز الصعود على الرصيف
• الاصطفاف المخالف على الرصيف من الدرجة الثانية: 128 يورو بالدفع الفوري | لا تعرقل المشاة أو الكراسي المتحركة أو عربات الأطفال | اتبع العلامات الأرضية واللوحات التكميلية | على حافة الطريق التي يجب على المشاة السير عليها اترك 1,50 م على الأقل من الجهة الخارجية'
WHERE rule_code = 'RULE_0206' AND md5(content_nl || content_en || content_fr || content_ar) = '2f612c234be990a29312b09a6cab289b';

-- RULE_0207: KB 1-12-1975 art. 25.1 14, 27.4.1, 27bis; KB 30-9-2005 (second degree)
UPDATE traffic_rules SET
    title_nl = 'Parkeerplaatsen voor personen met een handicap',
    content_nl = 'Voorbehouden parkeerplaatsen:
• Ze zijn alleen voor voertuigen die gebruikt worden door een persoon met een handicap die houder is van de speciale kaart
• De kaart wordt aan de binnenkant van de voorruit geplaatst (of vooraan als er geen voorruit is)
• Er zonder recht parkeren is een overtreding van de tweede graad: €128 als onmiddellijke inning | Wacht er niet in je auto | Houd de toegang vrij | Het symbool op het onderbord of op de grond toont de voorbehouden plaats',
    title_en = 'Parking spaces for people with a disability',
    content_en = 'Reserved parking spaces:
• They are only for vehicles used by a person with a disability who holds the special card
• The card is placed on the inside of the windscreen (or at the front if there is no windscreen)
• Parking there without the right is a second-degree violation: €128 paid on the spot | Do not wait there in your car | Keep the access free | The symbol on the plate or on the ground shows the reserved space',
    title_fr = 'Stationnement pour personnes handicapées',
    content_fr = 'Places de stationnement réservées :
• Elles sont réservées aux véhicules utilisés par une personne handicapée titulaire de la carte spéciale
• La carte est placée à l''intérieur du pare-brise (ou à l''avant s''il n''y a pas de pare-brise)
• Y stationner sans droit est une infraction du deuxième degré : 128 € en perception immédiate | N''y attendez pas dans votre voiture | Laissez l''accès libre | Le symbole sur le panneau ou au sol indique la place réservée',
    title_ar = 'مواقف الأشخاص ذوي الإعاقة',
    content_ar = 'المواقف المحجوزة:
• مخصصة فقط للمركبات التي يستعملها شخص ذو إعاقة يحمل البطاقة الخاصة
• توضع البطاقة على الوجه الداخلي للزجاج الأمامي (أو في مقدمة المركبة إن لم يوجد زجاج أمامي)
• الاصطفاف فيها دون حق مخالفة من الدرجة الثانية: 128 يورو بالدفع الفوري | لا تنتظر فيها داخل سيارتك | أبق المدخل إليها خاليًا | الرمز على اللوحة أو على الأرض يبين الموقف المحجوز'
WHERE rule_code = 'RULE_0207' AND md5(content_nl || content_en || content_fr || content_ar) = '62a2e45ec9d1c9ab8bc622882ba2293c';
