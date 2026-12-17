-- General quiz question 277 (upper sign C35, overtaking a truck): its Arabic explanation limited the
-- C35 prohibition to trucks. The English, Dutch and French explanations, and KB 1-12-1975 art. 68.3,
-- say it covers an animal-drawn vehicle and any vehicle with more than two wheels (a truck is one of them).
-- Only rows that still hold the exact old sentence are changed; the other three languages are untouched.

UPDATE quiz_questions SET
    explanation_ar = replace(
        explanation_ar,
        'يُمنع التجاوز من اليسار للشاحنات. وبما أن الشاحنة لديها أكثر من عجلتين',
        'يُمنع التجاوز من اليسار لعربة تجرها دواب أو لمركبة ذات أكثر من عجلتين. وبما أن الشاحنة لديها أكثر من عجلتين')
WHERE position('C35' in explanation_ar) > 0
  AND position('يُمنع التجاوز من اليسار للشاحنات. وبما أن الشاحنة لديها أكثر من عجلتين' in explanation_ar) > 0;
