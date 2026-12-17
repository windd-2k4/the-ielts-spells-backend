-- Keep the direct generation link consistent even when the conversation FK is nulled first.
-- V142 is already applied in QA; correct with an additive forward migration.
alter table ai_tool_actions add constraint ai_tool_generation_delete_link
    foreign key(generation_id) references ai_generations(id) on delete set null;
