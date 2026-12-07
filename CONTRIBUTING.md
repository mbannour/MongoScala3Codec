# Contributing to MongoScala3Codec

First off, thank you for considering contributing to MongoScala3Codec! 🎉

It's people like you that make MongoScala3Codec a great tool for the Scala community.

## Table of Contents

- [Code of Conduct](#code-of-conduct)
- [Getting Started](#getting-started)
- [How to Build](#how-to-build)
- [How to Test](#how-to-test)
- [Development Workflow](#development-workflow)
- [Coding Standards](#coding-standards)
- [Submitting Changes](#submitting-changes)
- [Reporting Bugs](#reporting-bugs)
- [Suggesting Enhancements](#suggesting-enhancements)

---

## Code of Conduct

This project and everyone participating in it is governed by a code of conduct. By participating, you are expected to uphold it: be respectful, assume good faith, and keep discussion technical. Please report unacceptable behavior to [med.ali.bennour@gmail.com](mailto:med.ali.bennour@gmail.com).

---

## Getting Started

### Prerequisites

- **JDK 21** for local development (see [AGENTS.md](AGENTS.md#local-java-environment-jdk-21-only)).
  The published artifact still targets JVM 11, and CI covers JDK 11, 17, 19 and 21
- **sbt 1.10+**
- **Scala 3.3.1+** (managed by sbt)
- **MongoDB** (for integration tests - optional, uses Testcontainers)

### Fork and Clone

1. Fork the repository on GitHub
2. Clone your fork locally:
   ```bash
   git clone https://github.com/YOUR_USERNAME/MongoScala3Codec.git
   cd MongoScala3Codec
   ```
3. Add the upstream repository:
   ```bash
   git remote add upstream https://github.com/mbannour/MongoScala3Codec.git
   ```

---

## How to Build

### Compile the Project

```bash
sbt compile
```

### Cross-Compile for Multiple Scala Versions

The project supports Scala 3.3.x (published build: 3.3.9), 3.4.x, 3.5.x, 3.6.x, and 3.7.x:

```bash
# Compile for all Scala versions
sbt +compile

# Compile for specific version
sbt ++3.7.1 compile
```

### Build Documentation

```bash
# Generate ScalaDoc
sbt doc

# Documentation is in target/scala-3.3.9/api/
```

### Documentation for AI coding agents

These files are for agents that *use* the library in other projects. Agents working on this
repository follow [AGENTS.md](AGENTS.md).

| File | Maintained how |
|---|---|
| [`llms.txt`](llms.txt) | by hand; links only to existing pages, absolute URLs on `main` |
| [`llms-full.txt`](llms-full.txt) | **generated**: run `scripts/generate-llms-full.sh` after changing `README.md`, `docs/BSON_TYPE_MAPPING.md`, `docs/TROUBLESHOOTING.md`, `CHANGELOG.md` or `QuickStartExample.scala`; `scripts/generate-llms-full.sh --check` fails if it is stale |
| [`skills/mongodb-scala3/`](skills/mongodb-scala3/SKILL.md) | by hand; must describe only released APIs, and mark *main*-only behavior as such |
| [`context7.json`](context7.json) | by hand; follows https://context7.com/schema/context7.json |

When a release changes documented behavior, update the skill's
`references/compatibility-risks.md` and the version in `SKILL.md` metadata, `llms.txt` and the
README badge, then regenerate `llms-full.txt`.

---

## How to Test

### Run Unit Tests

```bash
# Run all unit tests
sbt test

# Run tests for specific Scala version
sbt ++3.7.1 test

# Run tests for all Scala versions
sbt +test
```

### Run Integration Tests

Integration tests use Testcontainers to spin up a real MongoDB instance:

```bash
# Run integration tests
sbt integrationTests/test

# Note: Docker must be running for integration tests
```

### Run Specific Test Suites

```bash
# Run a specific test file
sbt "testOnly io.github.mbannour.mongo.codecs.PropertyBasedCodecSpec"

# Run tests matching a pattern
sbt "testOnly *CodecSpec"
```

### Check MongoDB Driver Compatibility

The library depends only on the BSON codec layer, so it should work across a range of MongoDB
driver versions. `-Dmongodb.version` overrides the single pair of version literals at the top of
`build.sbt` to prove it:

```bash
# The default driver version - no property needed
sbt test

# One cell of the driver matrix
sbt -Dmongodb.version=5.12.0 clean test
sbt -Dmongodb.version=5.12.0 integrationTests/test

# Confirm what actually resolved
sbt -Dmongodb.version=5.12.0 "show libraryDependencies"
```

CI runs this on the default Scala version only, over the minimum supported, default and newest
validated driver versions. It is deliberately **not** crossed with the Scala matrix: the two stay
additive rather than multiplicative. The tested versions are listed in
[README.md](README.md#supported-mongodb-driver-versions).

### Check Binary Compatibility

The library is checked against a published baseline so a release cannot accidentally remove or
change a public JVM symbol that existing applications are already linked against:

```bash
# Check the current build against the published baseline
sbt mimaReportBinaryIssues
```

The baseline is the single `binaryCompatibilityBaseline` value at the top of `build.sbt`, and CI
runs this check on every pull request.

**Before 1.0.0:** the baseline is the latest 0.x release, and the check is an engineering guard
only - 0.x makes no compatibility promise.

**After 1.0.0 is published:** set `binaryCompatibilityBaseline` to `"1.0.0"` and leave it there for
the whole 1.x line, so every later release is checked against 1.0.0 rather than against its
immediate predecessor. A symbol dropped in 1.2 would otherwise never be reported again.

If a change genuinely has to break binary compatibility, add a narrow entry to
`mimaBinaryIssueFilters` naming the exact symbol, with a comment saying why - never a package-wide
or problem-class-wide filter, which would silence unrelated breakage for good.

Note what this check does *not* cover: MiMa reasons about JVM symbols, so it says nothing about
`inline` and macro entry points (`register[T]`, `MongoPath.of`, `EnumValueCodecProvider.forStringEnum`
and friends compile away at the call site and leave no symbol to compare), nor about given/implicit
resolution or type inference. Source compatibility needs its own tests.

---

### Code Coverage

```bash
# Run tests with coverage
sbt clean coverage test coverageReport

# View coverage report
open target/scala-3.7.1/scoverage-report/index.html
```

**Coverage Goal:** ≥85% for core modules

---

## Development Workflow

### 1. Create a Feature Branch

```bash
git checkout -b feature/your-feature-name
```

Use descriptive branch names:
- `feature/add-bigint-support`
- `fix/option-encoding-issue`
- `docs/improve-quickstart`

### 2. Make Your Changes

- Write clear, concise code
- Follow existing code style (enforced by Scalafmt)
- Add tests for new features
- Update documentation as needed

### 3. Format Your Code

```bash
# Format all code
sbt scalafmtAll

# Check formatting
sbt scalafmtCheckAll
```

### 4. Run Scalafix

```bash
# Apply linting rules
sbt scalafixAll

# Check for issues
sbt "scalafixAll --check"
```

### 5. Run Tests

```bash
# Run unit tests
sbt test

# Run integration tests (if applicable)
sbt integrationTests/test
```

### 6. Commit Your Changes

Write clear commit messages following [Conventional Commits](https://www.conventionalcommits.org/):

```bash
git add .
git commit -m "feat: add support for BigInt codec"
git commit -m "fix: resolve Option[T] encoding with NoneHandling.Ignore"
git commit -m "docs: add examples for enum usage"
```

**Commit Message Format:**
```
<type>: <subject>

[optional body]

[optional footer]
```

**Types:**
- `feat`: New feature
- `fix`: Bug fix
- `docs`: Documentation changes
- `test`: Adding or updating tests
- `refactor`: Code refactoring
- `perf`: Performance improvements
- `chore`: Maintenance tasks

### 7. Push and Create Pull Request

```bash
git push origin feature/your-feature-name
```

Then create a Pull Request on GitHub.

---

## Coding Standards

### Scala Style

The project uses **Scalafmt** for consistent formatting. Configuration is in `.scalafmt.conf`.

**Key conventions:**
- **Indentation:** 2 spaces (no tabs)
- **Max line length:** 140 characters
- **Scala 3 syntax:** Use new syntax (`given`, `extension`, etc.)
- **Optional braces:** Enabled (use when appropriate)

### Code Quality

- **No unused imports:** Automatically removed by Scalafix
- **No vars:** Use immutable values (`val`) unless absolutely necessary
- **Explicit types:** For public APIs and complex expressions
- **Documentation:** All public APIs must have ScalaDoc comments

### Testing Standards

- **Test everything:** New features must include tests
- **Property-based tests:** Use ScalaCheck for codec round-trip tests
- **Golden tests:** Verify BSON structure for critical types
- **BSON compatibility tests:** Add to `src/test/scala/io/github/mbannour/mongo/codecs/compatibility/` when freezing the wire format for a supported model shape (simple/nested case classes, `Option`, defaults, ADTs, etc.) — a failure there signals a wire-format break, not a test to "fix" by updating the expected BSON
- **Integration tests:** Add for MongoDB driver interactions

**Test naming convention:**
```scala
"ComponentName" should "do something specific" in {
  // test code
}
```

---

## Submitting Changes

### Pull Request Checklist

Before submitting your PR, ensure:

- [ ] Code compiles without errors
- [ ] All tests pass (`sbt test`)
- [ ] Code is formatted (`sbt scalafmtAll`)
- [ ] Scalafix checks pass (`sbt "scalafixAll --check"`)
- [ ] New tests added for new features
- [ ] Documentation updated (if applicable)
- [ ] CHANGELOG.md updated (for significant changes)
- [ ] Commit messages follow Conventional Commits

### Pull Request Description

Provide a clear description of your changes:

```markdown
## Description
Brief description of what this PR does

## Motivation
Why is this change needed?

## Changes
- Change 1
- Change 2
- Change 3

## Testing
How has this been tested?

## Checklist
- [x] Tests pass
- [x] Documentation updated
- [x] Code formatted
```

### Code Review Process

1. **Automated checks:** GitHub Actions will run tests
2. **Maintainer review:** A maintainer will review your code
3. **Feedback:** Address any requested changes
4. **Approval:** Once approved, your PR will be merged

**Response time:** We aim to respond to PRs within 3-5 business days.

---

## Reporting Bugs

### Before Reporting

1. **Check existing issues:** Search [GitHub Issues](https://github.com/mbannour/MongoScala3Codec/issues)
2. **Try latest version:** Ensure you're using the latest release
3. **Check documentation:** Review [FAQ](docs/FAQ.md) and guides

### Bug Report Template

Use this template when reporting bugs:

```markdown
**Describe the bug**
A clear description of the bug.

**To Reproduce**
Steps to reproduce:
1. Define case class: `case class Foo(...)`
2. Register codec: `registry.register[Foo]`
3. See error: `...`

**Expected behavior**
What you expected to happen.

**Actual behavior**
What actually happened.

**Environment:**
- MongoScala3Codec version: [e.g., 0.0.6]
- Scala version: [e.g., 3.7.1]
- MongoDB version: [e.g., 6.0]
- JDK version: [e.g., 17]

**Code sample**
```scala
// Minimal reproducible example
case class Example(...)
```

**Error messages**
```
Full error message or stack trace
```

**Additional context**
Any other relevant information.
```

---

## Suggesting Enhancements

We welcome feature suggestions! Before suggesting:

1. **Check roadmap:** Review existing milestones and issues
2. **Check documentation:** Ensure feature doesn't already exist
3. **Be specific:** Provide clear use cases and examples

### Enhancement Template

```markdown
**Feature description**
Clear description of the proposed feature.

**Use case**
Why is this feature needed? What problem does it solve?

**Proposed API**
```scala
// Example of how the feature would be used
case class Example(...)
registry.newFeature[Example]()
```

**Alternatives considered**
Other ways to achieve the same goal.

**Additional context**
Any other relevant information.
```

---

## Project Structure

```
MongoScala3Codec/
├── src/
│   ├── main/scala/          # Source code
│   │   └── io/github/mbannour/
│   │       ├── bson/macros/ # BSON reader/writer macros
│   │       ├── fields/      # Field resolution
│   │       └── mongo/codecs/ # Codec generation
│   └── test/scala/          # Unit tests
├── integration/
│   └── src/test/scala/      # Integration tests
├── docs/                    # Documentation
├── examples/                # Example projects
└── project/                 # sbt configuration
```

---

## Development Tips

### REPL Development

Test your changes interactively:

```bash
sbt console

scala> import io.github.mbannour.mongo.codecs._
scala> case class Test(name: String)
scala> // test your code here
```

### Debugging Macros

Enable macro debugging:

```scala
// Add to build.sbt temporarily
scalacOptions += "-Xprint:typer"
```

### Running Specific Tests

```bash
# Run one test
sbt "testOnly *PropertyBasedCodecSpec"

# Run with specific test name
sbt "testOnly *PropertyBasedCodecSpec -- -z 'round-trip'"
```

### Continuous Testing

Watch mode for continuous testing:

```bash
sbt ~test
```

---

## Getting Help

- **Documentation:** Check [docs/](docs/) directory
- **GitHub Discussions:** Ask questions in [Discussions](https://github.com/mbannour/MongoScala3Codec/discussions)
- **Issues:** Report bugs in [Issues](https://github.com/mbannour/MongoScala3Codec/issues)
- **Email:** Contact maintainers at [med.ali.bennour@gmail.com](mailto:med.ali.bennour@gmail.com)

---

## Recognition

Contributors will be recognized in:
- **README.md** - Contributors section
- **Release notes** - Acknowledging contributions
- **GitHub insights** - Automatic contribution tracking

---

## License

By contributing to MongoScala3Codec, you agree that your contributions will be licensed under the Apache License 2.0.

---

Thank you for contributing! 🚀

