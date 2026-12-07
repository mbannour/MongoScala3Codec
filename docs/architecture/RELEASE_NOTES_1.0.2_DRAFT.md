# MongoScala3Codec 1.0.2 — release notes (DRAFT)

> **DRAFT, not published.** 1.0.2 has not been released, and nothing below is in the published
> 1.0.1 artifact. The version, the date and the final scope are the maintainer's decision. This
> text is proposed for the GitHub release. The release-readiness review (TASK-008, see
> [IMPLEMENTATION_BACKLOG.md](IMPLEMENTATION_BACKLOG.md#task-008-release-readiness-review-mandatory-items))
> is complete locally; GitHub CI on the pushed commit is still outstanding. It is kept under
> `docs/architecture/` so that documentation indexers do not present it as released.

A stabilization patch release. Binary compatible with 1.0.0 (MiMa). No API changes. No change to
any representation that encoded successfully in 1.0.1.

> **Upgrading: do a clean recompilation.** The fixes below are in the codec code that the
> derivation macros generate into *your* classes. Replacing the jar is not enough: rebuild every
> module (and every dependency) that derives codecs, from clean (for example `sbt clean compile`),
> because incremental compilation is not guaranteed to re-expand the macros. Code compiled against
> 1.0.1 keeps 1.0.1 behavior even on the 1.0.2 jar.

| Compatibility | 1.0.2 |
|---|---|
| Binary | Compatible with 1.0.0 and 1.0.1 (MiMa against 1.0.0, no filters) |
| Source | No API change; 1.0.1 code compiles unchanged |
| Macro-generated behavior | Fixes apply only after a clean recompilation; 1.0.1-compiled code keeps 1.0.1 behavior on the 1.0.2 jar |
| Historical BSON | Unchanged for everything 1.0.1 encoded; one stricter decode (an ill-typed map value), see below |

## Fixes

- **`Map[String, V]` decoding** (F-04). A map value whose key equals the name of another field
  of the same model was decoded with that field's type. It failed (`readString can only be called
  when CurrentBSONType is STRING, …`) or produced a value of the wrong runtime type. Every value
  is now decoded as `V`. Encoding is unchanged, and stored documents need no migration.
- **`Float` inside `Option`, collections and `Map` values** (F-01). These positions used to
  fail on the first write with `No codec found for type: float`. They are now stored as a BSON
  double, exactly like a direct `Float` field.
- **Custom `Float` codecs keep their 1.0.1 behavior** (TASK-006). A codec the application
  registered for the primitive `float` class is still used in those positions, with the same
  output and the same errors. Only when the registry reports that it has no such codec is the
  double written. A provider that throws while the codec is looked up still fails the write, as in
  1.0.1, so a configuration error is never stored as a double (TASK-008). A codec registered only
  for `java.lang.Float` affects nested collections and decoding, as before.

## Behavior changes to be aware of

- Writes that failed in 1.0.1 now succeed (the `Float` positions above). Applications that caught
  that failure will see documents written instead.
- A stored map value whose BSON type the map's value type cannot read is now rejected. Before,
  a sibling field's type could accept it, decoding it into an ill-typed value.
- **Recompile to get the fixes.** Both fixes live in the codec code the macros generate into the
  application. Code compiled against 1.0.1 runs unchanged on the 1.0.2 jar and keeps 1.0.1
  behavior, failures included; so does any dependency that derived its codecs against 1.0.1.
- Code compiled against 1.0.2 references no library method that 1.0.1 lacks (it was run on the
  1.0.1 jar with the 1.0.2 behavior). Binary compatible with 1.0.0 (MiMa).

## Tests and verification

- Regression suites for both fixes and for the historical custom-codec behavior. The custom-codec
  suite was compiled against the v1.0.1 sources, the TASK-004 tree and the final tree to show
  which behavior each has.
- Hand-written BSON fixtures for every affected position. The published 1.0.1 jar and the v1.0.1
  tag sources were compared and produce identical output.
- `FloatLookupFailureSpec`: a provider that fails during the `float` lookup, transient failures,
  independent registries and concurrent writes through one codec.
- A two-module consumer compiled against the published 1.0.1 jar and against the candidate, each run
  on both jars: the candidate differs from 1.0.1 only in the F-04 and F-01 cases.
- One integration test against MongoDB 6.0.19 reads the raw stored document back.

## Documentation and AI coding agents

- Corrected documentation for UUID representation by position, `given CodecConfig`, `Option`
  defaults, `@BsonEnum`, collection kinds, `BsonCodec.derived`, registry precedence and migration
  from the driver's `Macros`.
- New: `docs/TROUBLESHOOTING.md`, a runnable `QuickStartExample` (no database), `llms.txt`,
  generated `llms-full.txt`, the `skills/mongodb-scala3` Agent Skill and `context7.json`.

## Known limitations (unchanged in 1.0.2)

Still open, with documented behavior and workarounds:

- UUIDs inside `Option`, collections and maps use the registry's UUID codec, while direct fields
  are strings. A single representation is a PROPOSED decision (ADR-001), not implemented.
- `List[Option[T]]` and `Map[String, Option[T]]` fail on encode (ADR-003, proposed).
- `Byte`/`Short`/`Char` truncate out-of-range values on read (ADR-002, proposed).
- Collection kinds other than `List`/`Seq`/`Vector`/`Set`/`Iterable` do not round-trip (ADR-004,
  proposed).
- An `Option` field's constructor default is not applied on read (ADR-005, proposed).
- `@BsonEnum(nameField)` has no effect on the codec path (ADR-006, proposed).
- `BsonCodec.derived` resolves no registry codecs (ADR-007, proposed). Its Scaladoc now says so.
- `@BsonEnum` has no effect on encoding or decoding; its Scaladoc now says so.
- An `Option[Float]` field, or the first element of a `Float` collection or map field, costs one
  registry lookup per write. It is not cached, like the driver's own handling of a missing codec.
- Also: a nested type sharing the root's simple name breaks decoding, named-argument
  `@BsonProperty(key = …)` crashes the macro, and `MongoFieldMapper` ignores `@BsonId`.

No performance claims are made for this release.

## Upgrade

```scala
libraryDependencies += "io.github.mbannour" %% "mongoscala3codec" % "1.0.2" // once published
```
