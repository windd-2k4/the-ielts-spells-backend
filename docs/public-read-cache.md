# Redis cache for public CMS and dictionary reads

This opt-in cache changes no endpoint, response contract, permission or migration.
PostgreSQL remains authoritative. Billing, payments, invoices, access plans, exam
state and student writes do not use this cache.

## Start locally

From the backend repository:

```powershell
docker compose --profile public-cache up -d redis
```

Set `PUBLIC_READ_CACHE_ENABLED=true` in the backend environment and restart the
backend through its normal procedure. The default host is `localhost:6379`.
The Compose service binds only to loopback, has a 128 MB memory limit and LRU
eviction, and deliberately has no persistence. It is a disposable local cache.
For a containerized backend use its reachable Redis hostname instead.

The published Compose port uses `PUBLIC_READ_CACHE_PORT` from the shell or Compose
`.env` file, defaulting to 6379. Spring additionally imports `.env.local`; Compose
does not automatically import that file. Keep the published port and the backend
cache port aligned when overriding it.

### Current local setup (2026-12-12)

The dedicated Compose Redis is enabled at `127.0.0.1:16379` because port 6379 is
already occupied by an existing native Redis service. That service was left
running. `.env` contains the Compose cache port; ignored `.env.local` enables the
backend cache with the same host/port and namespace `ielts:local:public-read:v1`.
Default TTLs remain 60 seconds / 6 hours / 5 minutes. Non-cache settings in both
files were checked unchanged using hashes; credentials are not included here.

Real HTTP checks used the production CMS/dictionary/cache classes and the
configured PostgreSQL data through a temporary loopback server on port 18081.
Database sessions were read-only, Flyway and schema updates were disabled, no
billing components or scheduled tasks were loaded, and external AI providers were
not called. No sample CMS/dictionary records or financial operations were created.
Prepared SQL statements were counted at the DataSource boundary.

All ten checks passed: cold reads queried PostgreSQL and immediate repeat reads
issued no CMS/dictionary query; the CMS key expired naturally after 60 seconds;
dictionary keys expired after shortening only those local test entries to 1.2
seconds and were refilled with their original TTLs; stopping this Redis container
kept all three public APIs at HTTP 200 and health at UP; restarting Redis restored
cache hits. These timings/checks are smoke evidence, not a load benchmark.

The temporary HTTP server was stopped after that initial verification. The
dedicated Redis was left healthy and running. During that initial phase no full
backend was running or restarted.
Detailed sanitized evidence is in `../build/redis-local/http-results.json` and
`../build/redis-local/verification.md` relative to the backend repository.

### Full backend verified afterward (2026-12-12)

The normal packaged `com.theieltsspells.IeltsCenterApplication` was subsequently
found running on port 8081 (PID 25664), without application-source or
auto-configuration overrides. It was kept running without restart. Both `.env`
and `.env.local` were verified byte-for-byte unchanged during this verification.

Ten real HTTP checks against port 8081 passed. Redis MONITOR observed GET + SET
on exact cache keys for cold reads, and GET without SET for repeat reads while
TTL decreased. The configured TTLs were 60 seconds / 6 hours / 5 minutes. CMS
expiry was observed naturally; only individual dictionary cache entries were
temporarily shortened to verify refill at the original TTL. Stopping only the
dedicated Redis container kept all three public APIs at HTTP 200 and application
health at UP; after restarting Redis the full backend restored cache hits.
The full backend and Redis remain running. No financial endpoint or test
transaction was used, and financial code/configuration was unchanged.

Evidence: `../build/redis-local/running-backend-results.json` and
`../build/redis-local/running-backend-verification.md`. This full-backend check
uses Redis command evidence; the earlier temporary server's SQL counters are
not attached to the normal application process.

Do not expose the development Redis port publicly. A hosted instance can use
`PUBLIC_READ_CACHE_USERNAME`, `PUBLIC_READ_CACHE_PASSWORD`, and
`PUBLIC_READ_CACHE_SSL=true`. Use a different namespace per environment.
Do not put credentials in Git or frontend variables.

## Configuration

| Environment variable | Default | Purpose |
| --- | --- | --- |
| `PUBLIC_READ_CACHE_ENABLED` | `false` | Explicit opt-in; disabled means database reads without Redis connections |
| `PUBLIC_READ_CACHE_HOST` | `localhost` | Redis hostname |
| `PUBLIC_READ_CACHE_PORT` | `6379` | Redis port |
| `PUBLIC_READ_CACHE_USERNAME` / `PUBLIC_READ_CACHE_PASSWORD` | empty | Optional Redis ACL credentials |
| `PUBLIC_READ_CACHE_SSL` | `false` | TLS for Redis |
| `PUBLIC_READ_CACHE_NAMESPACE` | `ielts:public-read:v1` | Environment/schema isolation |
| `PUBLIC_READ_CACHE_TIMEOUT` | `300ms` | Connection and command timeout |
| `PUBLIC_READ_CACHE_RETRY_DELAY` | `5s` | Bypass Redis after failures to avoid repeated timeout costs |
| `PUBLIC_READ_CACHE_CMS_TTL` | `60s` | Published CMS page snapshots |
| `PUBLIC_READ_CACHE_DICTIONARY_TTL` | `6h` | PostgreSQL dictionary definitions |
| `PUBLIC_READ_CACHE_SUGGEST_TTL` | `5m` | Dictionary suggestions |

A zero TTL bypasses caching for that read. Redis is not a prerequisite for API
startup or readiness: its health indicator is disabled intentionally. PostgreSQL
health remains part of application health.

## Read and invalidation behavior

- `/public/home` uses cached published page snapshots. Draft reads remain on
  PostgreSQL. Creating, saving, publishing, archiving, changing a slug or restoring
  a page rotates the CMS cache generation **after commit**. Rollback changes
  neither the active generation nor cache contents.
- Missing, draft and future scheduled pages are not cached. A scheduled page can
  become visible at release time without waiting for a negative cache TTL.
- `/public/landing-media/{fileId}` continues to authorize against fresh PostgreSQL
  publication state. File bytes and signed URLs are not stored in Redis.
- `/dictionary/lookup` caches only the common PostgreSQL definition. Each request
  independently checks `savedInNotebook` and records authenticated lookup history.
  User IDs, lookup histories and notebook state are not cached.
- `/dictionary/suggest` keys include the resolved direction, normalized case and
  bounded limit. Lookup keys preserve accents/spacing used for exact-match
  preference and include direction. Keys hash query text with SHA-256.
- Empty results, errors, AI-generated fallback definitions and translations are
  not cached. Existing AI/translation fallback behavior remains intact.
- The dictionary importer rotates the dictionary generation after every completed
  batch. Future application writers to `dictionary_entries` must call
  `cache.invalidateAfterCommit(PublicReadCache.DICTIONARY)` in their transaction.
- Generation rotation invalidates the whole relevant region without `KEYS`,
  `FLUSHDB` or scanning/deleting another application's keys. Old values become
  unreachable immediately and are physically removed by their TTL/Redis eviction.
  A read started before invalidation cannot refill the new generation with old
  data. JSON uses explicit DTO types, with no polymorphic class-name metadata.

If Redis reads, writes, invalidation or JSON decoding fail, cache errors do not
fail the request or roll back a committed business write. Reads use PostgreSQL;
short retry windows prevent every request from paying Redis timeout costs. Failed
invalidations are retained in memory and retried before that process reads the
affected region again.

This is bounded-staleness caching, not a distributed consistency mechanism. If a
writer loses Redis connectivity or crashes after committing, other instances can
retain old cache entries until TTL expiry or a later successful invalidation.
Direct SQL/imports outside the application's importer do not emit invalidation.
After such maintenance, rotate only the affected generation using an authorized
Redis client, for example `SET <namespace>:dictionary:generation <new-unique-id>`.
For CMS use `:cms:generation`. Never reuse a generation ID. Strict cross-instance
invalidation across process crashes would require a durable outbox or database
revision protocol and is outside this first cache increment.

## Verification and recovery

```powershell
mvn "-Dspring.config.import=" "-Dtest=PublicReadCacheTests,PublicReadCacheIntegrationTests,CmsContentApplicationServiceTests,DictionaryApplicationServiceTests,ModularityTests" verify
```

Integration tests create isolated PostgreSQL 16 and Redis containers. The existing
nonfinancial application excludes billing components, financial migrations and
scheduling, and verifies financial tables are absent. Cases cover JSON cache hits,
TTL expiration, page snapshots/schedules/slug changes/rollback, dictionary import
invalidation, per-user saved flags/history and Redis stopped during API reads and
CMS writes. These tests never target operational databases or external providers.

To disable, set `PUBLIC_READ_CACHE_ENABLED=false` and restart normally. No data
migration or database rollback is needed. Redis contents may be discarded; do not
delete PostgreSQL data. API clients and frontend require no changes.
