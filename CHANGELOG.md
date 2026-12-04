# Changelog

All notable changes to MongoScala3Codec will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.1] - 2026-11-30

Dependency maintenance release. No API changes; binary compatible with 1.0.0 (MiMa now checks
against the 1.0.0 baseline).

### Changed
- Compiled and published against the native Scala 3 `mongo-scala-bson_3` **5.16.0** (was 5.12.0).
  The integration suite uses `mongo-scala-driver_3` 5.15.0. 5.12.0 joins the CI driver matrix;
  the minimum stays 5.7.0.
- Built with Scala **3.3.9** (3.3 LTS); the artifact still works from any Scala 3.3.1 or later.
- MiMa baseline moved from 0.0.11 to **1.0.0**, and the two 0.0.11-only exclusions were removed.
- Test and build tooling: scalacheck 1.20.0, sbt-scalafmt 2.6.2, sbt-scalafix 0.14.10,
  sbt-ci-release 1.12.1, sbt-pgp 2.3.2, sbt-mima-plugin 1.2.1, sbt-jmh 0.4.9.
- sbt 1.12.15 (was 1.11.7); sbt-scalafmt 2.6.2 requires sbt 1.12.9+.

## [1.0.0] - 2026-10-02

The first stable release. The 1.x compatibility promises described below take effect from this
version: MiMa checks every 1.x release against 1.0.0.

### Added
- `@BsonId` maps a constructor parameter to MongoDB's `_id` field. At most one per model; combining
  it with `@BsonIgnore` is a compile error.
- `@BsonIgnore` leaves a field out of the document. The field must have a constructor default, or it
  is a compile error. The mapping is deliberately lossy: decoding restores the default.
- `@BsonDiscriminator("value")` sets a sealed subtype's persisted discriminator value. Duplicate
  effective values and empty values are compile errors.
- Recursive models: a self-referential case class whose recursion passes through `Option` derives,
  encodes and decodes.
- `CodecTestKit` — `encode`, `decode`, `assertBson`, `assertDecode`, `assertRoundTrip` — for
  asserting a codec against documents you write by hand, with no database and no test-framework
  dependency.
- Golden BSON fixtures freezing the exact document for every supported model feature.
- Property-based tests over generated values, including `Double` NaN, signed zero and the `Int64`
  boundaries.
- Schema-evolution fixtures: documents written by one model version, read by the next.
- A MongoDB driver compatibility matrix in CI, and `-Dmongodb.version=X` to run the suite against
  another driver version locally.
- A Scala compiler compatibility matrix in CI.
- MiMa binary-compatibility checking on every build.

### Changed
- Documentation rewritten for the 1.0 product identity, and corrected against the test suite. The
  BSON type mapping, the supported-type contract, the schema-evolution guidance and both
  compatibility matrices now reflect measured behaviour. Notable corrections: `UUID` is stored as a
  **String** (not Binary subtype 4), `Char` as an **Int32** code point (not a string), and
  `Map` keys must be `String` (there is no array-of-pairs fallback).
- The obsolete positioning — that the official MongoDB Scala driver has no Scala 3 support — has
  been removed. MongoDB publishes a native Scala 3 driver build as of 5.7.0; MongoScala3Codec is a
  compile-time safety layer on the official BSON/codec APIs, not a replacement for the driver.

### Breaking
- **Depends on the native Scala 3 `mongo-scala-bson_3`** (5.12.0) instead of the Scala 2.13 artifact
  through `CrossVersion.for3Use2_13`. Combining the library with the native `mongo-scala-driver_3`
  no longer fails resolution with conflicting cross-version suffixes. The minimum driver is now
  **5.7.0**, the first release with a `_3` artifact.
- The published license metadata is now **Apache-2.0**, matching the `LICENSE` file. 0.x
  releases declared MIT in their POM.
- Scala 3.6.4 is no longer in the tested matrix (a `typeCheckErrors` compiler quirk, not a codec
  defect; 3.6.3 covers the 3.6 line). 3.7.4 and 3.8.0 were added.
- `RegistryBuilder.from` and `newBuilder` take a `(using CodecConfig)` clause. This is source-compatible
  but binary-incompatible with 0.0.11.

### Fixed
- The published artifact is compiled with Scala 3.3.8 (3.3 LTS) instead of 3.7.x. A Scala 3 library
  can only be used from the same or a newer compiler minor version, so 0.0.x releases built with 3.7
  could not be used from Scala 3.3 to 3.6 at all. 1.0.0 works from any Scala 3.3.1 or later.
- `CodecConfig.discriminatorStrategy` now takes effect. `SimpleName`, `FullyQualifiedName` and
  `Custom(map)` control the discriminator value written and read by both the sealed-hierarchy
  codec and a subtype codec. `@BsonDiscriminator` still overrides it per subtype. The default
  (`SimpleName`) output is byte-identical to before.
- A `given CodecConfig` in scope now configures `RegistryBuilder.from` and `newBuilder`. It was
  silently ignored before, so `None` was written as `null` despite a declared
  `NoneHandling.Ignore`. `configure` and `withConfig` still override it.
- `CaseClassMapper` now emits a clear compile-time error for types that are neither case classes nor sealed traits/classes, instead of silently generating an empty discriminator map.
- Decoding of Scala 3 enums nested in an `object` or class.
- Sealed-trait discriminator placement is now asserted as the first key, at the root and inside
  nested documents.

### Not in 1.0
- `Either[L, R]` — outside the supported-type contract. Use a sealed trait.
- Typed filters and updates (`MongoFilter`, `MongoUpdate`) — planned for 1.1.
- `CodecTestKit` as a separate published artifact — it ships in the main artifact for 1.0.

## [0.0.11] - 2026-03-14

### Changed
- Updated all documentation to reference version 0.0.11

## [0.0.10] - 2026-02-20

### Fixed
- **Sealed trait discriminator missing on direct subtype encoding**: When using `Updates.set` (or any operation that encodes a concrete sealed subtype directly via `registry.get(classOf[ConcreteSubtype])`), the generated BSON document now correctly includes the discriminator field (`_type` by default). Previously the discriminator was omitted, causing `BsonInvalidOperationException: Missing discriminator field '_type'` when the stored document was later decoded as the sealed trait type.

## [0.0.9] - 2026-02-14

### Changed
- Updated all documentation to reference version 0.0.9

## [0.0.8] - 2026-01-07

### Added
- Comprehensive README improvements with best practices
- Enhanced documentation structure with table of contents
- Architecture diagram in README
- Roadmap section detailing future plans
- Support & Community section with all resources
- Missing documentation files (CHANGELOG, CODE_OF_CONDUCT, SECURITY)

### Changed
- Updated all documentation to reference version 0.0.8
- Improved documentation consistency across all files
- Enhanced getting started flow with clearer paths
- Updated ENUM_SUPPORT.md to reflect sealed trait support availability

### Fixed
- Version inconsistencies across documentation files
- Test count discrepancies in documentation
- License reference in CONTRIBUTING.md (now consistently MIT)
- Date references in documentation

## [0.0.8-M1] - 2025-12-15

### Added
- Sealed trait and sealed class support with `registerSealed[T]`
- Batch sealed trait registration with `registerSealedAll[(T1, T2, ...)]`
- Automatic discriminator field handling (default: `_type`, configurable)
- Polymorphic codec generation for entire sealed hierarchies
- Support for sealed trait, sealed class, and sealed abstract class
- Collections of sealed types (List[Animal], Vector[Shape], etc.)
- Nested sealed traits as case class fields
- Custom discriminator field configuration

### Changed
- Improved compile-time error messages for sealed traits
- Enhanced documentation with sealed trait examples
- Updated FAQ with sealed trait troubleshooting

### Fixed
- Sealed trait codec generation edge cases
- Discriminator field handling in nested structures

## [0.0.7] - 2025-11

### Added
- RegistryBuilder enhancements with convenience methods
- `just[T]` - single type registration with immediate build
- `registerAll[(T1, T2, ...)]` - efficient batch registration
- `registerIf[T](condition)` - conditional registration
- `withTypes[(T1, T2, ...)]` - batch and build in one call
- Builder composition with `++` operator
- State inspection methods: `currentConfig`, `providerCount`, `codecCount`, `isEmpty`
- `hasCodecFor[T]` and `tryGetCodec[T]` for codec availability checks
- `summary` method for debugging builder state
- `ignoreNone` and `encodeNone` fluent API methods

### Changed
- Significant performance improvements for batch registration
- Efficient caching in RegistryBuilder (O(N) instead of O(N²))
- Cleaner configuration API

### Fixed
- Registry build performance issues with multiple registrations

## [0.0.6] - 2025-10

### Added
- Default parameter value support
- Compile-time field inspection
- Annotation processing improvements
- Enhanced error messages with suggestions

### Changed
- Improved macro expansion performance
- Better type resolution for nested structures

### Fixed
- Default value resolution for optional fields
- Annotation extraction edge cases

## [0.0.5] - 2025-09

### Added
- Scala 3 enum support via `EnumValueCodecProvider`
- String-based enum encoding
- Ordinal-based enum encoding
- Custom field enum encoding with `@BsonEnum`
- Collections support (List, Set, Vector, Map)
- UUID and primitive type support (Byte, Short, Char, Float)
- Type-safe field path extraction with `MongoPath`
- Testing utilities with `CodecTestKit`

### Changed
- Improved None handling configuration
- Better BSON type mapping documentation

### Fixed
- Option[T] encoding with NoneHandling.Ignore
- Collection codec resolution

## [0.0.4] - 2025-08

### Added
- Initial public release
- Automatic BSON codec generation for case classes
- Compile-time safe codec derivation
- Support for nested case classes
- Option[T] handling with configurable strategies
- Custom field names via `@BsonProperty`
- Opaque type support
- Basic documentation and examples

### Changed
- Improved codec generation performance
- Better error messages for unsupported types

### Fixed
- Nested case class codec resolution
- Option field encoding edge cases

## [0.0.3] - 2025-07

### Added
- Enhanced RegistryBuilder API
- Support for custom codec providers
- MongoDB interoperability improvements

## [0.0.2] - 2025-06

### Added
- Initial codec generation framework
- Basic type support
- Preliminary documentation

## [0.0.1] - 2025-05

### Added
- Project initialization
- Core macro infrastructure
- Basic build configuration

---

## Links

- [GitHub Releases](https://github.com/mbannour/MongoScala3Codec/releases)
- [GitHub Repository](https://github.com/mbannour/MongoScala3Codec)
- [Documentation](docs/README.md)
- [Migration Guide](docs/MIGRATION.md)

## Legend

- **Added**: New features
- **Changed**: Changes in existing functionality
- **Deprecated**: Soon-to-be removed features
- **Removed**: Removed features
- **Fixed**: Bug fixes
- **Security**: Security vulnerability fixes
