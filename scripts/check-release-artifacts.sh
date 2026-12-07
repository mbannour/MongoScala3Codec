#!/usr/bin/env bash
# Check release artifacts of io.github.mbannour:mongoscala3codec_3 before they are uploaded.
#
# Usage:
#   scripts/check-release-artifacts.sh <dir> <version> [--bundle]
#
# <dir> holds mongoscala3codec_3-<version>{.jar,-sources.jar,-javadoc.jar,.pom}: either
# target/scala-3.3.9 after `sbt package packageSrc packageDoc makePom`, or, with --bundle, the
# sbt-sonatype staging directory target/sonatype-staging/<version> after `sbt publishSigned`.
# With --bundle the script also requires a signature for every artifact and rejects any other
# module in the bundle.
#
# Checks: coordinates, version (no SNAPSHOT), Apache-2.0 licence, the Scala 3.3.9 compiler
# (scala3-library_3 dependency and TASTy header), JVM 11 bytecode (class major version 55).
# Reads local files only; never contacts a repository.
set -euo pipefail

dir=${1:?usage: check-release-artifacts.sh <dir> <version> [--bundle]}
version=${2:?usage: check-release-artifacts.sh <dir> <version> [--bundle]}
bundle=${3:-}

group_path=io/github/mbannour
artifact=mongoscala3codec_3
scala=3.3.9
fail() { echo "FAIL: $*" >&2; exit 1; }

[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "version '$version' is not a plain release version"
[[ -d "$dir" ]] || fail "no directory $dir"
dir=$(cd "$dir" && pwd)

if [[ "$bundle" == "--bundle" ]]; then
  modules=$(find "$dir" -mindepth 4 -maxdepth 4 -type d -path "*/$group_path/*" | sed "s#^$dir/##" | sort)
  [[ "$modules" == "$group_path/$artifact" ]] || fail "bundle must hold exactly $group_path/$artifact, found: ${modules:-nothing}"
  others=$(find "$dir" -type f | grep -v -e "/$group_path/$artifact/$version/" \
    -e "/$group_path/$artifact/maven-metadata\.xml\(\.md5\|\.sha1\)\?$" || true)
  [[ -z "$others" ]] || fail "unexpected files in bundle: $others"
  files_dir="$dir/$group_path/$artifact/$version"
else
  files_dir="$dir"
fi

base="$files_dir/$artifact-$version"
for f in "$base.jar" "$base-sources.jar" "$base-javadoc.jar" "$base.pom"; do
  [[ -s "$f" ]] || fail "missing $f"
  if [[ "$bundle" == "--bundle" ]]; then [[ -s "$f.asc" ]] || fail "missing signature $f.asc"; fi
done

pom="$base.pom"
grep -q "<groupId>io.github.mbannour</groupId>" "$pom" || fail "POM groupId"
grep -q "<artifactId>$artifact</artifactId>" "$pom" || fail "POM artifactId"
grep -q "<version>$version</version>" "$pom" || fail "POM version"
grep -q "<name>Apache-2.0</name>" "$pom" || fail "POM licence is not Apache-2.0"
grep -A1 "<artifactId>scala3-library_3</artifactId>" "$pom" | grep -q "<version>$scala</version>" ||
  fail "POM does not depend on scala3-library_3 $scala (built with another Scala version?)"
! grep -q "SNAPSHOT" "$pom" || fail "POM mentions SNAPSHOT"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
(cd "$work" && unzip -q "$base.jar")

tasty=$(find "$work" -name '*.tasty' | head -n 1)
[[ -n "$tasty" ]] || fail "no TASTy files in the jar"
tooling=$(grep -a -o -m 1 'Scala 3\.[0-9]*\.[0-9]*' "$tasty" | head -n 1)
[[ "$tooling" == "Scala $scala" ]] || fail "TASTy produced by '$tooling', expected 'Scala $scala'"

classes=$(find "$work" -name '*.class')
[[ -n "$classes" ]] || fail "no classes in the jar"
majors=$(echo "$classes" | xargs javap -v 2>/dev/null | sed -n 's/.*major version: //p' | sort -u | tr '\n' ' ')
[[ "$majors" == "55 " ]] || fail "class file major versions '$majors', expected only 55 (JVM 11)"

echo "OK: $artifact $version — Apache-2.0, $tooling, class major version 55, $(echo "$classes" | wc -l) classes"
