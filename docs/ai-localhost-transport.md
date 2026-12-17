# AI transport on localhost

Personal AI endpoints retain HTTPS as the default. The `prod` and `production` Spring profiles always require a secure request even if `AI_PERSONAL_REQUIRE_HTTPS=false` is accidentally present.

For local development only, the backend's private `.env.local` can set:

```properties
AI_PERSONAL_REQUIRE_HTTPS=false
```

The existing application configuration imports this file after `.env`. Restart the local backend after changing it. Do not copy private development environment files into deployment configuration.

The opt-out is scoped to `/api/v1/student/ai/` and only accepts HTTP when the peer address, bound local address and request hostname are loopback. Supported hosts are `localhost`, `127.0.0.1` and IPv6 loopback. When a browser supplies `Origin`, it must also be a well-formed local HTTP/HTTPS origin. LAN/remote peers, foreign hostnames/origins and spoofed forwarding headers do not qualify. No DNS lookup is used to establish locality.

HTTPS requests keep their existing behavior. Authentication, owner checks, consent, provider/model approval, encryption and quota remain required. This setting does not enable AI providers, create credentials, bypass consent or authorize commercial usage.

The denial response remains HTTP 403 with the existing `ACCESS_DENIED` API envelope and now writes Vietnamese text as UTF-8. Routes outside the AI prefix, including finance/invoicing/payment integrations, are unaffected.

Regression tests in `PersonalAiTransportTests` cover strict defaults, all production profile variants, localhost/IPv4/IPv6, LAN and host/origin rejection, proxy-header spoofing, non-AI route pass-through and UTF-8 JSON. Task-local verification and local activation status are recorded under `D:/KLTN/.qa/ai-localhost-https-20261217/`.


## Verification on 17 December 2026

- Focused transport tests: 12 passed; the existing three tests remain and nine regressions were added.
- Full official Maven verify on an isolated frozen snapshot: 1,477 detected, 994 executed/passed, 483 skipped, zero failures/errors; JAR packaging succeeded. This is incremental verification after compiling all 796 production and 151 test Java inputs in the focused preparation step, with no source or Surefire exclusions.
- Frozen inputs match the current backend source; no finance/shared-configuration drift was found. The private local configuration keeps all previous bytes, adding only the scoped AI flag/comment.
- The user reran the existing IntelliJ configuration. A new backend PID and the newly compiled guard were observed. Read-only unauthenticated HTTP probes through both localhost and 127.0.0.1 returned 401, preserving the authentication requirement. The Main Web API configuration already targets this loopback backend port.
- GUI tooling could not initialize, so an authenticated browser/provider call was not performed. No real token or provider key was extracted, and no commercial inference or live financial operation was made.
- Detailed per-identifier results, skip reasons, source hashes, config-preservation proof and activation observations: `D:/KLTN/.qa/ai-localhost-https-20261217/verification.json`. These are a separate verification run; the earlier immutable Phase 7 rc6 handover is unchanged.
