-- Forward-only. Roll back configuration to priority-frequency-v1; retain versions/history.
-- Projection tables are disposable derived data. Keep old migrations and policy rows unchanged.
INSERT INTO adaptive_recommendation_policies(version,parameters) VALUES
('priority-frequency-v2','{"defaultImpact": 0.102506, "typeImpacts": {"DIAGRAM_LABELING": 0.136674, "FILL_IN_BLANK": 0.170843, "MATCHING_FEATURES": 1.571754, "MATCHING_HEADINGS": 0.854214, "MATCHING_INFORMATION": 1.571754, "MATCHING_SENTENCE_ENDINGS": 0.444191, "MULTIPLE_ANSWERS": 0.23918, "MULTIPLE_CHOICE": 1.571754, "NOTE_COMPLETION": 1.742597, "SENTENCE_COMPLETION": 0.751708, "SHORT_ANSWER": 0.102506, "SUMMARY_COMPLETION": 2.186788, "TABLE_COMPLETION": 0.136674, "TRUE_FALSE_NOT_GIVEN": 2.084282, "YES_NO_NOT_GIVEN": 1.43508}, "provisionalPriority": 0.25, "reviewMaximum": 0.25, "reviewAfterDays": 14, "source": "System published Reading corpus snapshot 2026-12-16: 11 current published versions, 439 questions; weight=count*15/439; not measured band impact. Unseen formats default to neutral 1. Unobserved formats use the observed minimum 0.102506, not a measured frequency or band impact."}'::jsonb);
CREATE TABLE adaptive_engine_revisions (
 id boolean PRIMARY KEY DEFAULT true CHECK(id), mapping_revision bigint NOT NULL DEFAULT 0,
 content_revision bigint NOT NULL DEFAULT 0
);
INSERT INTO adaptive_engine_revisions(id) VALUES(true);
CREATE TABLE adaptive_evidence_revisions (learner_id uuid PRIMARY KEY, revision bigint NOT NULL DEFAULT 0);
INSERT INTO adaptive_evidence_revisions SELECT learner_id,count(*) FROM adaptive_learning_events GROUP BY learner_id;
CREATE TABLE adaptive_rank_projections (
 learner_id uuid PRIMARY KEY, evidence_revision bigint NOT NULL, mapping_revision bigint NOT NULL,
 numeric_policy text NOT NULL, states jsonb NOT NULL, projected_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE adaptive_recommendation_runs ADD COLUMN refresh_key text;
CREATE FUNCTION bump_adaptive_evidence_revision() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP <> 'INSERT' THEN
  INSERT INTO adaptive_evidence_revisions VALUES(OLD.learner_id,1)
   ON CONFLICT(learner_id) DO UPDATE SET revision=adaptive_evidence_revisions.revision+1;
 END IF;
 IF TG_OP <> 'DELETE' AND (TG_OP='INSERT' OR NEW.learner_id IS DISTINCT FROM OLD.learner_id) THEN
  INSERT INTO adaptive_evidence_revisions VALUES(NEW.learner_id,1)
   ON CONFLICT(learner_id) DO UPDATE SET revision=adaptive_evidence_revisions.revision+1;
 END IF;
 RETURN NULL;
END $$;
CREATE TRIGGER adaptive_evidence_revision AFTER INSERT OR DELETE OR UPDATE OF payload,learner_id,attempt_id,occurred_at
 ON adaptive_learning_events FOR EACH ROW EXECUTE FUNCTION bump_adaptive_evidence_revision();
CREATE FUNCTION bump_adaptive_model_revision() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_ARGV[0]='mapping' THEN
  UPDATE adaptive_engine_revisions SET mapping_revision=mapping_revision+1,content_revision=content_revision+1 WHERE id;
 ELSE
  UPDATE adaptive_engine_revisions SET content_revision=content_revision+1 WHERE id;
 END IF;
 RETURN NULL;
END $$;
CREATE TRIGGER adaptive_numeric_revision AFTER INSERT OR UPDATE OR DELETE ON adaptive_question_type_mappings FOR EACH STATEMENT EXECUTE FUNCTION bump_adaptive_model_revision('mapping');
CREATE TRIGGER adaptive_numeric_revision AFTER INSERT OR UPDATE OR DELETE ON adaptive_question_knowledge_mappings FOR EACH STATEMENT EXECUTE FUNCTION bump_adaptive_model_revision('mapping');
CREATE TRIGGER adaptive_content_revision AFTER INSERT OR UPDATE OR DELETE ON adaptive_content_mappings FOR EACH STATEMENT EXECUTE FUNCTION bump_adaptive_model_revision('content');
CREATE TRIGGER adaptive_content_revision AFTER INSERT OR UPDATE OR DELETE ON adaptive_knowledge_components FOR EACH STATEMENT EXECUTE FUNCTION bump_adaptive_model_revision('content');
CREATE TRIGGER adaptive_content_revision AFTER INSERT OR UPDATE OR DELETE ON tests FOR EACH STATEMENT EXECUTE FUNCTION bump_adaptive_model_revision('content');
CREATE TRIGGER adaptive_content_revision AFTER INSERT OR UPDATE OR DELETE ON test_versions FOR EACH STATEMENT EXECUTE FUNCTION bump_adaptive_model_revision('content');
CREATE TRIGGER adaptive_content_revision AFTER INSERT OR UPDATE OR DELETE ON test_version_questions FOR EACH STATEMENT EXECUTE FUNCTION bump_adaptive_model_revision('content');
CREATE TRIGGER adaptive_content_revision AFTER INSERT OR UPDATE OR DELETE ON test_version_question_groups FOR EACH STATEMENT EXECUTE FUNCTION bump_adaptive_model_revision('content');
CREATE TRIGGER adaptive_content_revision AFTER INSERT OR UPDATE OR DELETE ON test_version_sections FOR EACH STATEMENT EXECUTE FUNCTION bump_adaptive_model_revision('content');
ALTER TABLE adaptive_engine_revisions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON adaptive_engine_revisions FROM public,anon,authenticated;
ALTER TABLE adaptive_evidence_revisions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON adaptive_evidence_revisions FROM public,anon,authenticated;
ALTER TABLE adaptive_rank_projections ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON adaptive_rank_projections FROM public,anon,authenticated;
