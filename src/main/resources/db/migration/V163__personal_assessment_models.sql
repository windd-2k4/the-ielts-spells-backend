-- NULL follows the original rollout for both sources. An explicit value controls
-- personal keys independently, leaving the legacy Pro route and billing intact.
alter table public.ai_feature_rollouts add column personal_enabled boolean;

-- Only activate the installation explicitly opted in by the operator. Other installations
-- and any subsequent administrative disablement must retain their own settings.
do $$
declare
    operator_id uuid;
begin
    select actor_id into operator_id from public.ai_access_audit
    where action='STAGE_PERSONAL_ASSESSMENT' and object_id='V163'
    order by id desc limit 1;
    if operator_id is null or not exists (
        select 1 from public.ai_access_configuration where id=1 and enabled
    ) then return; end if;

    update public.ai_access_provider_approvals set enabled=true,learning_context_enabled=true,
        terms_url='https://platform.beeknoee.com/terms',
        data_policy='Khóa cá nhân dùng cho trò chuyện và chấm Writing tự luyện. Chỉ gửi bài viết và ảnh đề sau khi có đồng ý tương ứng. Không gửi âm thanh.',
        reviewed_at=now(),revision=revision+1
    where provider='BEEKNOEE' and revision=0 and not enabled and reviewed_at is null
      and models='["bee-tok/deepseek-v4.1-flash-1214"]'::jsonb;
    if found then
        insert into public.ai_model_data_capabilities(provider,model,task,data_class,enabled,evidence_url)
        select 'BEEKNOEE','bee-tok/deepseek-v4.1-flash-1214','WRITING',kind,true,
               'https://platform.beeknoee.com/text-embedding-models'
        from (values ('ESSAY'),('IMAGE')) as types(kind)
        on conflict do nothing;
        insert into public.ai_access_audit(actor_id,action,object_id)
        values (operator_id,'REVIEW_PROVIDER','BEEKNOEE');
    end if;

    with activated as (
        update public.ai_feature_rollouts r set personal_enabled=true,revision=revision+1
        where r.feature in ('WRITING_SELF','SPEAKING_SELF') and not r.enabled and r.revision=0
          and exists (select 1 from public.ai_feature_access_policies p
                      where p.feature=r.feature and p.enabled and p.policy='SYSTEM_PREFERRED')
        returning feature
    )
    insert into public.ai_access_audit(actor_id,action,object_id)
    select operator_id,'ENABLE_PERSONAL_ASSESSMENT',feature from activated;
end $$;
