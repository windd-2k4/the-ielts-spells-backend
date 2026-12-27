package com.theieltsspells.testing.application;

final class TestCatalogCollectionSql {
    private TestCatalogCollectionSql() { }

    static String expression(String testAlias, String contentAlias) {
        String tags = contentAlias + ".tags";
        String title = contentAlias + ".title";
        String intensive = "(" + tags + " @> '[\"INTENSIVE\"]'::jsonb or "
                + tags + " @> '[\"INTENSIVE_LISTENING_READING\"]'::jsonb or "
                + tags + " @> '[\"SESSION_1\"]'::jsonb or "
                + tags + " @> '[\"SESSION_2\"]'::jsonb or lower(" + title + ") ~ '^\\(session[ _-]*[0-9]+\\)')";
        String vol = "(" + tags + " @> '[\"VOL\"]'::jsonb or "
                + tags + " @> '[\"VOLUME\"]'::jsonb or lower(" + tags + "::text) ~ 'vol[ ._-]*[0-9]+' or "
                + "lower(" + title + ") ~ '(^|[^a-z])vol[ ._-]*[0-9]+' or "
                + "lower(" + testAlias + ".code) ~ '(^|[^a-z])vol[ ._-]*[0-9]+')";
        return "coalesce(" + testAlias + ".catalog_collection, case when " + intensive
                + " then 'INTENSIVE' when " + vol + " then 'VOL' else 'FREE' end)";
    }
}
