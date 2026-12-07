# AI-readiness audit

> **Audited revision:** `43aeb95a288c4bec11fd7ef8ed17cfab6f13d0ac` (tag `v1.0.1`), 2026-12-06.
>
> Perspective: a coding agent that has never seen MongoScala3Codec and must add it to a project,
> model some documents and get them stored correctly. No external service (Context7, package
> indexes, documentation crawlers) was queried; whether any of them has indexed this library is
> **unknown** and is not claimed here.

## Findings

| Area | State | Evidence | Risk for an agent |
|---|---|---|---|
| Installation | **Good.** Coordinates `"io.github.mbannour" %% "mongoscala3codec" % "1.0.1"` match the build (`name := "MongoScala3Codec"` normalises to `mongoscala3codec`) and the `v1.0.1` tag; Scala 3.3.1+ / JDK 11+ stated | `README.md:77-89`, `build.sbt:81-82` | Low |
| Driver pairing | **Good.** README states the `_3` driver artifact and the 5.7.0 floor, and explains the old cross-version clash | `README.md:730-760` | Low |
| Authoritative source | README is declared authoritative and is the most accurate document; `docs/*` deep dives are declared possibly stale by `docs/README.md` itself | `docs/README.md` | Medium — an agent retrieving a deep-dive page by search will not see that caveat |
| Documentation accuracy | Mostly accurate. Confirmed contradictions: `docs/README.md` on `given CodecConfig`; `docs/ENUM_SUPPORT.md` on `@BsonEnum`; CONTRIBUTING and a CI comment on Scala versions | [TECHNICAL_AUDIT.md](TECHNICAL_AUDIT.md) B-04, F-07 | **High** for `@BsonEnum` — an agent following the docs writes code that compiles and stores the wrong value |
| Silent runtime failures | Several model shapes compile and fail on first encode or decode (F-01..F-04, F-10, F-11) | [TECHNICAL_AUDIT.md](TECHNICAL_AUDIT.md) | **High** — agents rely on "it compiles" as a signal; here it is not one |
| API discoverability | Main entry point (`RegistryBuilder`) is clear. Public-but-undocumented: `BsonCodec.derived` (defective, F-10), `MongoFieldMapper` (defective, F-08), `CachedCodecRegistry`, many macro objects | [CURRENT_ARCHITECTURE.md §1](CURRENT_ARCHITECTURE.md) | Medium — autocomplete and Scaladoc surface APIs the README never mentions |
| Stable vs experimental | No markers. Everything public is under MiMa; nothing distinguishes intended API from implementation detail | `build.sbt:142-149` | Medium |
| Examples | `examples/` compiles (`sbt examples/compile`, exit 0) but is not compiled in CI; README and `docs/*.md` snippets are not compiled anywhere | [BUILD_BASELINE.md](BUILD_BASELINE.md) | Medium — drift will not be caught |
| Compile-time diagnostics | **Strong.** Model, field, type and a "Suggestions" block; frozen by `DiagnosticContractSpec` and negative-compile specs | `CaseClassCodecGenerator.scala:62-135`, `ClassToCaseFlagMap.scala:42-76` | Low — agents can act on these messages |
| Runtime diagnostics | Mixed exception types, no codes, field path only for top-level missing/cast errors; some failures surface as raw driver messages (`value can not be null`, `readString can only be called when…`) | [CURRENT_ARCHITECTURE.md §7](CURRENT_ARCHITECTURE.md) | Medium |
| Machine-readable diagnostics | None | — | — |
| Version-specific docs | One README for the current release; no per-version docs; CHANGELOG is accurate for 1.0.0/1.0.1 | `CHANGELOG.md` | Low today; grows with releases |
| Agent instructions | None before this audit; `AGENTS.md` and `CLAUDE.md` now added | this change | — |
| Retrieval-friendliness | Markdown in-repo, long README (852 lines) with a contents list; tables for supported types | `README.md` | Medium — large single file; good headings |

## Opportunities, in recommended order

Prerequisites first: publishing agent-facing material before the High-risk items above are fixed
or documented would make agents confidently wrong.

| # | Item | Value | Prerequisite | Size |
|---|---|---|---|---|
| 1 | **Fix or document the silent-failure shapes** in the README's "Compiles, then fails on first encode" section (F-01, F-02, F-03, F-04, F-11) | Removes the highest-risk agent trap | — | S (docs) |
| 2 | **Correct stale statements** (B-04, F-07 in `docs/ENUM_SUPPORT.md`) | Accuracy | — | S |
| 3 | **`AGENTS.md` / `CLAUDE.md`** for contributors' agents | Done by this audit | — | — |
| 4 | **Compile-checked documentation**: compile README and `docs/*` snippets (mdoc is the standard sbt tool; it is a build plugin, not a runtime dependency) and add `examples/compile` to CI | Prevents drift; makes every snippet trustworthy | Decide on tooling | M |
| 5 | **`llms.txt`** at the repository root: a short, curated index (install line, `RegistryBuilder` quick start, supported-type table link, "compiles but fails" list, annotations, version) | Cheap, high leverage for retrieval | 1, 2 | S |
| 6 | **Generated `llms-full.txt`**: concatenation of README + curated docs, generated in CI so it cannot drift | Single-fetch context for agents | 4, 5 | S |
| 7 | **Agent Skill** ("model MongoDB documents with MongoScala3Codec"): workflow + checklist (register nested types, enum providers, verify with `CodecTestKit.assertBson`) | Guides agents to verify, not guess | 1, 2, 5 | S |
| 8 | **Stable/experimental markers** in Scaladoc and README, and an explicit "public API" list | Lets agents avoid `BsonCodec.derived`, `MongoFieldMapper` | Maintainer decision on A-12 | S |
| 9 | **Machine-readable runtime diagnostics**: stable error codes and field paths in exception messages | Agents can self-correct from failures | Core fixes | M |
| 10 | **Public evaluation tasks**: a small set of reproducible "model this document" tasks with `CodecTestKit` fixtures as the deterministic oracle | Measures agent success without LLM judging | Verify MVP | M |
| 11 | **Context7 / other indexes**: register only after 4–6 exist, and verify listing independently | Discoverability | 4–6 | S |

## Agent-facing facts worth stating prominently

These are true at the audited revision and are the things an agent most often gets wrong:

* Nested case classes must each be registered (`registerAll[(A, B, C)]`); derivation does not
  register them transitively.
* Scala 3 enums need an explicit provider (`EnumValueCodecProvider.forStringEnum[E]` or
  `forOrdinalEnum[E]`); `register[E]` is a compile error by design.
* `None` is written as `null` by default; use `.ignoreNone` to omit.
* `UUID` fields are stored as strings, not Binary; `Option[UUID]` fails with the default registry (F-02).
* `scala.math.BigDecimal`/`BigInt` compile and fail on encode; use `java.math.BigDecimal`.
* `CodecTestKit(registry.get(classOf[T])).assertBson(value, expected)` is the deterministic way to
  check what will be stored — prefer it over reasoning about the macro.

## Status after TASK-007 (2026-12-07, uncommitted)

The audit above describes `v1.0.1`. TASK-007 changed documentation, examples and agent-facing
files only; production code was not touched.

| # | Opportunity | Status |
|---|---|---|
| 1 | Document the silent-failure shapes | **Done.** README footnotes (Float, UUID, collection kinds, map siblings) and Limitations; [docs/TROUBLESHOOTING.md](../TROUBLESHOOTING.md) with the exact messages, reproduced on the published 1.0.1 jar and on `main` |
| 2 | Correct stale statements | **Done** for `given CodecConfig` (`docs/README.md`, `QUICKSTART.md`, `BSON_TYPE_MAPPING.md`), `@BsonEnum` and the `code` fallback (`ENUM_SUPPORT.md`), UUID with a custom codec (O-3), the FAQ's `Option` default advice, the driver-`Macros` description (`MIGRATION.md`), the README's MiMa caveat, the `CONTRIBUTING.md` JDK and Scaladoc path. The deep dives were not re-verified line by line; `docs/README.md` still says so |
| 3 | `AGENTS.md` / `CLAUDE.md` | Done in TASK-001; unchanged. `CONTRIBUTING.md` now states the JDK 21 rule |
| 4 | Compile-checked documentation | **Partly.** `QuickStartExample` runs (no database) and is compiled by `examples/compile`. Every new snippet in the README, `TROUBLESHOOTING.md`, `ENUM_SUPPORT.md`, `MIGRATION.md`, the FAQ and the skill was compiled and run in a scratch project against the published 1.0.1 jar and the working tree (see [BUILD_BASELINE.md § TASK-007](BUILD_BASELINE.md#task-007-verification-documentation-and-agent-material)). There is **no in-repo mechanism** that keeps snippets compiling (no mdoc), and `examples/compile` is still not in CI |
| 5 | `llms.txt` | **Done.** Root `llms.txt`, following https://llmstxt.org/; absolute raw URLs on `main`, plus the `v1.0.1` README |
| 6 | Generated `llms-full.txt` | **Done**, deterministic: `scripts/generate-llms-full.sh` (`--check` detects drift). Sources: README, `QuickStartExample.scala`, `BSON_TYPE_MAPPING.md`, `TROUBLESHOOTING.md`, the current CHANGELOG sections. Not run in CI |
| 7 | Agent Skill | **Done.** `skills/mongodb-scala3/` (Agent Skills format, https://agentskills.io/specification); 1.0.1 APIs only. Frontmatter checked against the spec's rules with a script; the reference validator `skills-ref` was not run |
| 8 | Stable/experimental markers | Not done (needs a maintainer decision on A-12); the README now warns about `BsonCodec.derived` and `MongoFieldMapper` |
| 9 | Machine-readable runtime diagnostics | Not done (code change) |
| 10 | Public evaluation tasks | Not done |
| 11 | Context7 | **Configuration only.** `context7.json` validated against https://context7.com/schema/context7.json. The library is **not registered**, ownership is **not claimed**, and indexing is **not verified**. On 2026-12-07, `https://context7.com/mbannour/mongoscala3codec` returned 404 and the v1 search API returned no results for `mongoscala3codec`. That suggests the library is not indexed, but the check is inconclusive |

Discoverability caveat: none of these files makes any assistant or index consume the
documentation. `llms.txt` is a convention, and Context7 indexes only after submission.
