# BSON compatibility policy (PROPOSED)

**Status: PROPOSED.** Nothing in this document is approved. It is the general framework that the
seven decision records in [`decisions/`](decisions/) apply; the records are the canonical source for
each individual decision, and [BSON_COMPATIBILITY_DECISIONS.md](BSON_COMPATIBILITY_DECISIONS.md) is
their index. Written in TASK-005 (MSC-P0-06) against revision `43aeb95` (v1.0.1) plus the uncommitted
TASK-003/TASK-004 fixes.

This policy extends the BSON specification and the MongoDB driver specifications with Scala-level
contracts. It does not redefine BSON: where a rule below concerns a BSON type, the BSON type itself
is as defined at <https://bsonspec.org/spec.html>.

## 1. Compatibility dimensions

Every behavior change is classified on each of these dimensions separately. A change that is safe on
one is not thereby safe on another.

| Dimension | Question | Checked by |
|---|---|---|
| Source | Does existing application code still compile (including under `-Werror`)? | negative-compile tests, `DiagnosticContractSpec` |
| Binary | Does code compiled against 1.0.0 link against the new jar? | MiMa (no filters) |
| Inline / macro | Does recompiled user code generate the same codec behavior? | unit + `compatibility` specs; **MiMa does not see this** |
| Write | Does the same value produce the same BSON? | golden documents in `compatibility/`, `golden/` |
| Backward read | Does the new code read every document earlier versions wrote? | historical fixtures |
| Forward read | Do earlier versions read documents the new code writes? | reasoning + fixtures decoded by the released behavior |
| Query | Do equality/range filters, indexes and unique constraints behave the same on stored data? | integration tests against a server |
| Operational | Can old and new application instances run side by side during a rolling upgrade? | derived from write + forward read |
| Semantic | Does a decoded value have the declared Scala type and the meaning it was written with? | typed assertions (not `toString` comparison) |

## 2. Principles

The candidate principles from the TASK-005 brief, refined against the evidence in the decision
records. Each lists the exceptions the evidence forces.

1. **Successful persisted representations are stable by default.** A value that a released 1.x
   version encoded successfully is encoded identically by later 1.x versions under the same
   configuration. *Evidence:* README "BSON wire compatibility" promise; golden specs.
   *Exception:* none within 1.x. A change requires a major release or an explicit opt-in.
   *Not covered:* encodings that only ever **failed** (no document exists), and representations the
   README declares as owned by a registry codec ("Supported by delegation"), which follow that
   codec.
2. **A scalar has one representation across positions written by derivation, unless an explicit
   policy says otherwise.** Direct field, `Option`, single-level collection element and map value
   use the same BSON type. *Evidence:* F-01 (fixed in TASK-004) and F-02 violate it.
   *Exceptions:* (a) positions the driver writes (nested collections such as `Option[List[T]]`,
   `List[List[T]]`) use the registry's codec for the boxed class, so a registry codec can change
   them, and the library does not control them (observed for `Char`: direct `120`, inside
   `List[List[Char]]` `"x"`); (b) UUID under a configured representation, see ADR-001, where
   changing either side would break principle 1.
3. **A decoded value satisfies its declared Scala type.** No raw element where an `Option` is
   declared (F-03), no collection of a different class than declared (F-11), no value of a sibling
   field's type (F-04, fixed). Violations are defects, not contracts.
4. **Silent data corruption is never a compatibility guarantee.** A historical behavior that returns
   a wrong value without an error (F-05 wrapping) may be replaced by an error in a minor release,
   with a release note. *Exception:* a coercion that is lossless and documented is not corruption
   (Int32 → `Long`, Int64 that fits → `Int`, Double 5.0 → `Int`).
5. **Absence and BSON `null` have stated, per-position meanings.** For an `Option` field both mean
   `None` (README). For a non-`Option` field, absence means "constructor default, else error" and
   `null` means Scala `null` or `0` (README "One sharp edge"). For a collection element `null` is the
   only possible encoding of `None`; for a map value it is the encoding that keeps the key. These
   meanings may differ by position, but each must be written down and tested.
6. **Product-field metadata never applies to map keys.** Map entries are decoded with the map's
   value type only (F-04, fixed). Field-level options (`NoneHandling`, `@BsonProperty`, defaults) do
   not apply to map entries.
7. **Registry codecs have documented precedence, per position.** Today: derivation writes the
   direct field of the built-in scalars (including `UUID`) itself and ignores the registry;
   `Option`/collection/map positions of non-built-in types and every nested position use the
   registry. This is surprising but historical; it must be documented and tested, and changed only
   under principle 1.
8. **Configuration-dependent representations are explicit.** If a stored type depends on a setting
   (`NoneHandling`, a UUID representation), the setting is named in the README next to the type.
9. **Unsupported shapes fail as early as the compatibility promise allows.** New rejections are
   compile errors only in a major release, or for shapes that cannot have produced a stored
   document *and* cannot have compiled into working code. In 1.x, an unsupported shape that
   currently compiles gets a precise runtime diagnostic instead (model, field, type, supported
   alternatives).
10. **Read compatibility is not query compatibility.** Decoding two representations of the same
    value does not make an equality filter match both. MongoDB compares across numeric BSON types
    but not across type brackets: "all numeric types are considered equivalent in comparisons", and
    String and BinData are different entries in the comparison order
    (<https://www.mongodb.com/docs/manual/reference/bson-type-comparison-order/>). Any decision that
    admits two representations of one value must state the query consequence.
11. **Binary compatibility is not data compatibility.** MiMa can stay green while the BSON changes,
    and generated codecs are inline macro output that MiMa never sees.
12. **Every guarantee is backed by a deterministic test.** Golden BSON for writes, hand-written
    historical documents for reads, typed assertions for semantics, server-backed tests for query
    claims. Claims without a test are labeled as such.

## 3. Error-handling conventions (as observed)

Used by the decision records when they propose a new failure. Observed in the probes
([evidence](decisions/evidence/task-005/probe-output.txt)):

| Failure | Exception type today | Source |
|---|---|---|
| Value cannot be converted (range, precision, wrong numeric BSON type) | `org.bson.BsonInvalidOperationException` | driver `NumberCodecHelper` / `ByteCodec`; library `readFloat` (`CaseClassCodecGenerator.scala:277-286`) |
| Missing required field | `RuntimeException("Missing field: x")` | `CaseClassFactory.scala:169` |
| Declared collection type not constructible | `RuntimeException("Error casting field …")` | `CaseClassFactory` |
| No registry codec in a derived position | `IllegalArgumentException("No codec found for type: …")` wrapping `CodecConfigurationException` | `CaseClassBsonWriter.scala:200-220` |

New value-conversion failures should therefore be `BsonInvalidOperationException`, which is what the
driver throws for the same situation, so existing `catch` clauses keep working. Today no decode error
names the model or field; adding that context is recommended where the generated reader knows it, as
message text, without changing the exception type.

## 4. Release classification rules

The project declares Semantic Versioning (`CHANGELOG.md` header; `versionScheme := "early-semver"`
in `build.sbt`, which for 1.x is SemVer). The README promises that a BSON representation change "is
handled as a breaking change — documented, and released accordingly". From that:

| Kind of change | Release |
|---|---|
| Documentation, tests, scaladoc | patch |
| Fix: a shape that always failed (encode or decode) starts to work, no successful behavior changes | patch-eligible; minor if it introduces a new stored representation |
| Fix: a decode that returned a corrupt or ill-typed value now fails or returns the correct type | **minor**, with a "Behavior change" CHANGELOG entry (an application that read such documents without crashing now gets an exception) |
| Deprecation (`@deprecated`) | minor (it is a new warning; `-Werror` users must act) |
| New opt-in configuration | minor |
| Change of a successful write representation or successful decode meaning, default on | **major** |
| New compile-time rejection of a shape that compiles and works for some values today | **major** |
| Removal of public API | major |

Patch-eligible means SemVer would allow a patch; whether to bundle it with a minor release is a
release-planning choice.

## 5. Release strategy (proposed)

See also the per-decision "Proposed release classification" sections.

1. **Next patch (1.0.2):** the already-fixed F-04 and F-01 (CHANGELOG `[Unreleased]`), including
   the TASK-006 repair that keeps a registered primitive-`float` codec in use, plus documentation
   that describes current behavior without committing to a decision (see the proposed v1.0.2 scope
   in [IMPLEMENTATION_BACKLOG.md](IMPLEMENTATION_BACKLOG.md#proposed-v102-scope-task-006)). No
   behavior change beyond F-04/F-01. Declaring a behavior *frozen* (D-05) needs ADR-005 accepted
   first.
2. **Reader milestone, minor N (for example 1.1.0), read-side correctness:** D-02 range checks
   (ADR-002), D-03 decoding (ADR-003), D-04 `IndexedSeq` and precise diagnostics (ADR-004). D-02,
   D-03 decoding and D-04 `IndexedSeq` are implemented for 1.1.0 (the D-04 diagnostic is deferred). These
   change no write. Shipping readers first means that, in a rolling upgrade, every instance can
   read whatever the next step writes.
3. **Writer milestone, a later minor N+1 or after (for example 1.2.0), write-side additions:** D-03
   encoding of `Option` elements (ADR-003), the UUID container fallback (ADR-001),
   `BsonCodec.derived` registry (ADR-007), `@BsonEnum` deprecation (ADR-006). Each only makes
   previously failing writes succeed. Applications must have deployed step 2 on every instance that
   reads the data before any instance runs step 3: versions before step 2 decode `[1, null]` in a
   `List[Option[Int]]` ill-typed (they do not reject it). This also bounds rollback: after an
   instance on step 3 has written these shapes, rolling back below step 2 brings the ill-typed
   reads back.
4. **2.0 (not scheduled):** compile-time rejection of unsupported collection kinds and
   `Option[Option[T]]`, any change of a successful default representation (UUID binary by default,
   if ever wanted), removal of `@BsonEnum`.

**Correction (TASK-006).** An earlier version of this section allowed steps 2 and 3 to ship
together in one minor, relying on a release note. That is withdrawn for D-03: when the reader and
the writer arrive in the same artifact, the first upgraded instance writes `[1, null]` while
instances not yet upgraded still read it ill-typed, so the release note would ask users to do the
impossible (upgrade everything at once). Steps 2 and 3 are separate releases, and neither ships in
a patch.

The only way to put the writer into the same release as the reader is an **opt-in write policy**:
the new shapes are written only when the application turns them on, and the default stays the
step-2 behavior (the encode keeps failing as today). Users enable it after every reader runs step
2. That needs a new public configuration switch, which is an API decision for the maintainer under
ADR-003, and it is not proposed here: separate releases achieve the same ordering with no new API.
Neither the rollout mechanism nor any switch is implemented.
