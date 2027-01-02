# MDB-SQL — Release Procedure

This document describes the step-by-step process for releasing a new version of MDB-SQL to GitHub Packages and creating a GitHub Release.

---

## Critical Dependency Note

MDB-SQL depends on artifacts from **three sibling projects**:
- **MDB** — `mdb-api`, `mdb-core`, `mdb-tx`, `mdb-sql-*`, `mdb-server-java`, `mdb-distributed-*`, `mdb-stat-*`
- **PEX** — `pex-sql-core`, `pex-sql-dialects`, `pex-sql-olap`, `pex-sql-streaming`, `pex-nosql-*`
- **lego-flow** — `lego-flow-service`

**All three sibling projects must be released first** and have their artifacts available
in GitHub Packages before MDB-SQL can be successfully built and published.

---

## Pre-Release Checklist

### 0. Verify Tree Is Clean
- [ ] `git status --short` shows no uncommitted or untracked content
- [ ] No tracked junk — the scan must return nothing:
  ```bash
  git ls-files | grep -E '\.DS_Store|Thumbs\.db|\.log$|\.class$|/target/|node_modules|\.sw[px]$|\.agent-work/|\.hermes/|\.agentbridge/'
  ```
  If anything is found: remove it in a dedicated commit (`git rm -r <path>`) that lands BEFORE the release commit, and add the pattern to `.gitignore`. Agent workspace content and OS metadata (`.DS_Store`) must never be tracked.


### 1. Verify Sibling Dependencies
- [ ] MDB is released and published to GitHub Packages
- [ ] PEX is released and published to GitHub Packages
- [ ] lego-flow is released and published to GitHub Packages
- [ ] Verify `pom.xml` `mdb.version`, `pex.version`, and `lego-flow.version` properties match the released versions
- [ ] Verify `gradle.properties` `mdbVersion`, `pexVersion`, `legoFlowVersion` match

### 2. Verify Code State
- [ ] All tests pass: `./gradlew clean test --rerun-tasks`
- [ ] Maven build succeeds: `mvn clean install`
- [ ] Root `pom.xml` version reflects the target release version
- [ ] `build.gradle.kts` root `version` matches the target release version
- [ ] Artifact ID overrides in `build.gradle.kts` are correct (unique names to avoid conflicts)

### 3. Prepare Version
- [ ] Update root `pom.xml` `<version>` to the release version (e.g., `0.1.0`)
- [ ] Update `build.gradle.kts` root `version` to the release version
- [ ] Verify all child `pom.xml` files use `${project.version}`
- [ ] Update `README.md` version badge to match
- [ ] Update `README.md` test count if changed

### 4. Verify Release Workflow
- [ ] `.github/workflows/release.yml` has `permissions: contents: write` and `packages: write`
- [ ] Workflow uses `PACKAGE_PAT` secret for publishing
- [ ] Workflow clones sibling projects from the matching tag (not `master`)
- [ ] No YAML multi-line command folding bugs

### 5. Pre-Release Build
```bash
./gradlew clean build --parallel --no-daemon -x :mdb-sql-benchmarks:test

# Verify publish works locally
./gradlew publishToMavenLocal --parallel --no-daemon -x :mdb-sql-benchmarks:test
```

---

## Release Steps

### Step 1: Tag and Push
```bash
git tag -a v0.1.0 -m "Release v0.1.0"
git push origin v0.1.0
```

### Step 2: Monitor GitHub Actions
- Watch the "Build & Publish" workflow at `https://github.com/000ssg/MDB-SQL/actions`
- Verify the following steps succeed in order:
  1. Checkout repository
  2. Set up JDK 25
  3. **Install MDB dependencies** (clones sibling, builds, publishes to local)
  4. **Install PEX dependencies** (clones sibling, builds, publishes to local)
  5. **Install lego-flow dependencies** (clones sibling, builds, publishes to local)
  6. Build & test (excluding benchmarks)
  7. Publish to GitHub Packages
  8. Create GitHub Release

### Step 3: Verify Published Artifacts
```bash
# Published artifact IDs use unique suffixes to avoid conflicts
mvn dependency:get -Dartifact=ssg:mdb-sql-project-bridge:0.1.0 \
  -DremoteRepositories=https://maven.pkg.github.com/000ssg/MDB-SQL

mvn dependency:get -Dartifact=ssg:mdb-sql-project-server:0.1.0 \
  -DremoteRepositories=https://maven.pkg.github.com/000ssg/MDB-SQL

mvn dependency:get -Dartifact=ssg:mdb-nosql-project-bridge:0.1.0 \
  -DremoteRepositories=https://maven.pkg.github.com/000ssg/MDB-SQL
```

### Step 4: Bump to Next Development Version
```bash
# Update pom.xml: 0.1.0 → 0.2.0-SNAPSHOT
# Update build.gradle.kts: version = "0.1.0" → "0.2.0-SNAPSHOT"
# Update README.md badge
# Update sibling version properties in pom.xml and gradle.properties if needed
git add pom.xml build.gradle.kts gradle.properties README.md
git commit -m "Bump version to 0.2.0-SNAPSHOT post-release"
git push origin master
```

---

## Known Issues & Findings

### Version Not Bumped Post-Release (v0.1.0)
After the v0.1.0 release, the `pom.xml` version was **not bumped** from `0.1.0` to
`0.2.0-SNAPSHOT`. This must be corrected before the next development cycle. The sibling
project references in `pom.xml` (`mdb.version`, `pex.version`, `lego-flow.version`)
correctly point to `0.2.0-SNAPSHOT`, but the project's own version is stale at `0.1.0`.

### Artifact ID Overrides
Published artifacts use unique names to avoid conflicts on GitHub Packages (all projects
share `groupId=ssg`):
- `mdb-sql-bridge` → `mdb-sql-project-bridge`
- `mdb-sql-server-impl` → `mdb-sql-project-server`
- `mdb-sql-integration` → `mdb-sql-project-integration`
- `mdb-nosql-bridge` → `mdb-nosql-project-bridge`
- `mdb-nosql-integration` → `mdb-nosql-project-integration`

### Sibling Project Cloning in CI
The release workflow clones sibling projects using `--depth 1 --branch ${{ github.ref_name }}`.
This means the tag name must exist in all sibling repositories. If a sibling project's
version doesn't match the tag, the build will fail.

### Gradle vs. Maven Version Sources
- Gradle reads its own version from `build.gradle.kts` root `version`
- Gradle reads sibling versions from `gradle.properties`
- Maven reads its own version from `pom.xml` root `<version>`
- Maven reads sibling versions from `pom.xml` properties (`mdb.version`, etc.)
- **Both must be kept in sync manually**

### Benchmark Module Exclusion
`mdb-sql-benchmarks` is excluded from tests in the release workflow and skipped from
publishing. It uses `-x :mdb-sql-benchmarks:test` in both build and publish steps.

### NoSQL Module Test Count
The NoSQL integration module (`mdb-nosql-integration`) has 118 tests covering MongoDB,
Cassandra, compliance, persistence, and benchmarks. This count is included in the total
of 411 tests.

---

## Troubleshooting

### "Could not resolve dependency" for MDB/PEX/lego-flow
→ Sibling projects are not published at the expected version. Verify their release status
in GitHub Packages.

### Gradle build fails with version mismatch
→ Check that `gradle.properties` versions (`mdbVersion`, `pexVersion`, `legoFlowVersion`)
match the actual published versions in GitHub Packages.

### 401/403 on publish
→ Check `PACKAGE_PAT` secret and `packages: write` permission.

### Sibling clone fails in CI
→ The tag referenced by `${{ github.ref_name }}` doesn't exist in the sibling repo.
Ensure all sibling repos have matching tags.

### YAML folding bug
→ Never use backslash continuations in GitHub Actions `run:` blocks.

---

## Release Order

**Always release in this order:**
1. **lego-flow** (no external deps)
2. **PEX** (no external deps, can be parallel with lego-flow)
3. **MDB** (no external deps, can be parallel with lego-flow and PEX)
4. **MDB-SQL** (depends on all three above)

---

**Last Updated**: 2026-08-11

---

## Hotfix Workflow (On-Demand Patch Releases)

The `release-v0.1.0-fix` branch accumulates fixes for the 0.1.x line. Fixes and dependency
bumps are applied **without** MDB-SQL's own version bump. When ready, publish as 0.1.1, etc.

### Applying a Fix or Dependency Bump

```bash
git checkout release-v0.1.0-fix

# MDB-SQL-specific fix
git cherry-pick <commit-hash>

# Upstream dependency update (e.g. MDB 0.1.1 published)
# Edit gradle.properties: mdbVersion=0.1.1
# Edit pom.xml: <mdb.version>0.1.1</mdb.version>
git commit -am "deps: bump MDB to 0.1.1"
```

Multiple changes accumulate freely. Version only changes at publish time.

### Publishing a Hotfix

1. **Bump MDB-SQL version** on `release-v0.1.0-fix`:
   - `pom.xml`: `0.1.0` → `0.1.1`
   - `build.gradle.kts`: `version = "0.1.0"` → `version = "0.1.1"`
   - Commit: `git commit -am "release: bump to 0.1.1"`

2. **Push the branch**: `git push origin release-v0.1.0-fix`

3. **Trigger the hotfix workflow**:
   ```bash
   gh workflow run publish-hotfix.yml \
     -f branch=release-v0.1.0-fix \
     -f version=0.1.1 \
     -f tag_name=v0.1.1
   ```
   The workflow clones sibling projects at the latest hotfix tags (v0.1.x).

4. The workflow builds, tests, publishes to GitHub Packages, creates the tag, and pushes.
