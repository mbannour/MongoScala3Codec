# ADR-005 — `Option` fields with constructor defaults

* **Identifier:** ADR-005 (decision D-05, finding F-12)
* **Status:** PROPOSED — not approved; only the maintainer can approve.
* **Date:** 2026-12-06 (TASK-005)
* **Policy principles applied:** 1, 5, 8 of [BSON_COMPATIBILITY_POLICY.md](../BSON_COMPATIBILITY_POLICY.md)

## Context

`case class User(email: Option[String] = Some("unknown"))`: what does a document without `email`
decode to? Non-`Option` fields with a default use the default when the field is absent. `Option`
fields currently never do.

## Confirmed current behavior

Probe lines `D05` ([evidence](evidence/task-005/probe-output.txt)), identical under `encodeNone`
(default) and `ignoreNone`:

| Model / document | `{}` | `{"o": null}` | `{"o": 7}` | `{"o": "x"}` |
|---|---|---|---|---|
| `o: Option[Int] = Some(5)` | `None` | `None` | `Some(7)` | error `Invalid numeric type, found: STRING` |
| `o: Option[Int] = None` | `None` | `None` | `Some(7)` | error |
| `o: Option[Int]` (no default) | `None` | `None` | `Some(7)` | error |
| `n: Int = 5` | `5` | **`0`** | — | error |
| `n: Int` (no default) | error `Missing field: n` | **`0`** | — | error |
| `s: String = …`, `{"s": null}` | — | Scala `null` | — | — |
| nested `inner: InnerDef` with `InnerDef(o: Option[Int] = Some(5))`, `{"inner": {}}` | `OuterDef(InnerDef(None))` | | | |

Encoding `OptDefSome(None)`: `{"o": null}` under `encodeNone`, `{}` under `ignoreNone`. **Both
round-trip to `None` today.**

Generic models (`GenDef[A](o: Option[A] = None, …)`) do not derive at all ("Expected a ValDef for
field A"); generic models are documented as unsupported. Custom codecs: not probed. By the code path, a non-`Option` field of any type, including one decoded
by a registry codec, takes the non-`Option` branch (absent → default), and an `Option` of such a
type takes the `Option` branch (absent → `None`). Mechanism: the `Option` branch in
`CaseClassFactory.scala:59-66` maps a missing key and `null` to `None` without consulting
`defaultValueOpt`. The non-`Option` branches (`:150-169`) use it.

## Historical persisted representation

Unchanged by this decision; it concerns decoding. However, **the meaning of absence differs by
writer configuration**. Under `ignoreNone` this library writes `None` *as* an absent field, so
existing collections contain absent fields that mean `None`. Under `encodeNone` absence can only
mean "written before the field existed" or "written by another tool".

## Existing documented contract

* README "`Option` and `None`": "a missing field and a stored `null` are both read as `None`. So
  switching this setting is safe for readers; it changes only what new writes look like." This is
  unconditional.
* README "Schema evolution": "Add an `Option` field (with or without `= None`) — compatible —
  historical documents read as `None`."; "Add a field with a constructor default — compatible —
  the default fills in." Together these cover `= None` and non-`Option` fields; `= Some(x)` is not
  stated.

## Existing tested behavior

* `OptionCompatibilitySpec.scala:38-52`: `None` → `null`; an absent field decodes to `None`.
* `ConstructorDefaultCompatibilitySpec.scala:28`: absent non-`Option` field → default.
* `FindingRegressionSpec` "F-12 [REFERENCE]": absent non-`Option` → default. "F-12
  [DECISION_REQUIRED]" (pending) asserts candidate B (`Some(5)`).

## Official driver behavior

Not applicable. Defaults are a Scala concept, so this is an application-level contract.

## Options considered

* **A. Absent `Option` field → `None`, always.** This is current behavior.
* **B. Absent → declared default if any, else `None`; `null` → `None`.** This is the brief's
  preliminary preference.
* **C. Absent and `null` → declared default.**
* **D. Configurable** (a `CodecConfig` flag, default A).

## Recommended option

**A: freeze and document current behavior** for 1.x. **D** is acceptable later, as opt-in only, if
users ask for it. **B and C are rejected for 1.x.** This **challenges the preliminary preference**;
the evidence follows.

## Rationale

The preference lists five rules. Four already hold today: no-default absent → `None`; `null` →
`None`; valid → `Some`; malformed → error, never a substituted default. Only the first rule differs:
absent with a `Some` default.

1. **B breaks the round trip under `ignoreNone`.** `OptDefSome(None)` encodes to `{}` (probe). Under
   B, `{}` decodes to `Some(5)`. A value the application wrote as `None` comes back as `Some(5)`, with
   no error. That is silent corruption of a value this library wrote itself, the outcome policy
   principle 4 forbids.
2. **B silently changes the meaning of existing documents.** Every stored document without the field
   that currently reads `None` would read `Some(default)`. The documents remain *readable*, but their
   *decoded meaning* changes. The brief asks to distinguish these two things, and only the second is
   at stake here, so read compatibility hides the problem rather than solving it.
3. **B contradicts a documented guarantee.** The README states that switching between `encodeNone`
   and `ignoreNone` "is safe for readers". Under B it is not, for any field with a `Some` default.
4. **Absence is ambiguous, so a decoder cannot fix it.** For non-`Option` fields absence has one
   possible meaning (never written), so applying the default is sound. For `Option` fields under
   `ignoreNone`, absence is also the stored form of `None`. The decoder cannot tell the two apart.
   That is why non-`Option` and `Option` fields legitimately differ. It is an asymmetry in what the
   BSON can say, not an inconsistency in the library.
5. **The schema-evolution use case behind B has a safe alternative.** An application adding
   `email: Option[String] = Some("unknown")` and wanting old documents to read as `Some("unknown")`
   can backfill the field (`updateMany({email: {$exists: false}}, {$set: {email: "unknown"}})`), or
   use a non-`Option` field with a default.

C is rejected for the same reasons and more: it also overrides an explicit `null` written by
`encodeNone`.

D could be offered as an opt-in flag, `applyOptionDefaultsWhenAbsent`, valid only with
`encodeNone`. Combining it with `ignoreNone` would have to be rejected when the registry is built.
That is new API and new configuration surface for a case no user has reported, so it is not
recommended now.

## Compatibility analysis (A)

| Dimension | Effect |
|---|---|
| Source / binary | none |
| Write | none |
| Backward read | none (current behavior) |
| Forward read | none |
| Query | none |
| Operational | none |
| Semantic | unchanged. The documentation must state that a `Some` default on an `Option` field is **not** applied by decoding (it still applies when Scala code constructs the value) |

Under B, for comparison: backward read **semantic break** (absent → `Some(default)`); round-trip
break under `ignoreNone`; a README promise withdrawn. That is major by policy §4.

## Migration requirements

None for A. Documentation only.

## Risks

* Users may expect B. Mitigated by an explicit README row and a compile-time *note* in the
  documentation (not a warning: a new warning breaks `-Werror` builds).
* The pending F-12 test asserts B and must be rewritten to assert A when this decision is approved.
  It must not be "fixed" by implementing B.

## Open questions

1. Should D (opt-in, `encodeNone` only) be added to the backlog as P3? The recommendation is to
   record it as a deferred option and do nothing.
2. The related non-`Option` behavior (`{"n": null}` → `0` even with a default) is a documented sharp
   edge outside this decision. Should it become its own decision record? The recommendation is yes,
   later, as D-08.

## Implementation scope (when approved)

* README: a row in "Schema evolution" ("Add an `Option` field with a `Some` default → historical
  documents read as `None`; the default is not applied by decoding") and a sentence under
  "`Option` and `None`".
* Tests: convert the F-12 pending test to a frozen `compatibility/` assertion of A, under both
  `NoneHandling` values, direct and nested.
* Non-goals: any code change; the `null` → `0` behavior.

## Required regression tests

* `OptionDefaultCompatibilitySpec` (new, `compatibility/`): `{}` and `{"o": null}` → `None` for
  `= Some(5)`, `= None` and no default, under `encodeNone` and `ignoreNone`; nested model; a round
  trip of `None` under `ignoreNone` (the case B would break).
* `{"o": "x"}` remains an error.

## Acceptance criteria

* The README states the rule, and a frozen test enforces it.
* No production change.

## Proposed release classification

**Patch** (documentation and tests only).
