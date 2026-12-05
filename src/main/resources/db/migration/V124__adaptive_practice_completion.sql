alter table public.adaptive_recommendations
  add column practice_attempt_id uuid,
  add column completed_at timestamptz,
  add column mastery_before_start numeric(5,4) check (mastery_before_start between 0 and 1),
  add column mastery_after numeric(5,4) check (mastery_after between 0 and 1);

create unique index uq_adaptive_practice_attempt
  on public.adaptive_recommendations(practice_attempt_id) where practice_attempt_id is not null;

-- Track observable question-type performance. Do not infer latent subskills from a wrong answer.
with types(question_type, name) as (values
  ('TRUE_FALSE_NOT_GIVEN', 'Xác định thông tin đúng, sai và không được đề cập'),
  ('YES_NO_NOT_GIVEN', 'Nhận diện quan điểm của tác giả'),
  ('MULTIPLE_CHOICE', 'Chọn đáp án từ thông tin trong bài đọc'),
  ('MULTIPLE_ANSWERS', 'Chọn nhiều đáp án trong bài đọc'),
  ('MATCHING_INFORMATION', 'Tìm vị trí thông tin trong bài đọc'),
  ('MATCHING_FEATURES', 'Ghép đặc điểm và đối tượng'),
  ('MATCHING_SENTENCE_ENDINGS', 'Ghép phần cuối câu'),
  ('FILL_IN_BLANK', 'Điền từ trong bài đọc'),
  ('SHORT_ANSWER', 'Trả lời câu hỏi ngắn'),
  ('SENTENCE_COMPLETION', 'Hoàn thành câu'),
  ('SUMMARY_COMPLETION', 'Hoàn thành tóm tắt'),
  ('NOTE_COMPLETION', 'Hoàn thành ghi chú'),
  ('TABLE_COMPLETION', 'Hoàn thành bảng'),
  ('FLOW_CHART_COMPLETION', 'Hoàn thành lưu đồ'),
  ('DIAGRAM_LABELING', 'Điền nhãn sơ đồ')
)
insert into public.adaptive_knowledge_components(code, name, description, skill)
select 'reading.type-' || lower(replace(question_type, '_', '-')), name,
  'Ước lượng từ kết quả trả lời dạng câu hỏi ' || question_type || '.', 'READING'::public.skill_type
from types on conflict (code) do nothing;

insert into public.adaptive_question_type_mappings(question_type, component_code)
select upper(replace(substring(code from 14), '-', '_')), code
from public.adaptive_knowledge_components where code like 'reading.type-%'
on conflict (question_type) do nothing;

insert into public.adaptive_content_mappings(component_code, target_type, title, href, priority)
select component.code, 'PRACTICE_FILTER', 'Luyện ' || component.name,
  '/student/practice?skill=READING&questionTypes=' || mapping.question_type, 50
from public.adaptive_knowledge_components component
join public.adaptive_question_type_mappings mapping on mapping.component_code = component.code
where component.code like 'reading.type-%'
on conflict (component_code, target_type, href) do nothing;
