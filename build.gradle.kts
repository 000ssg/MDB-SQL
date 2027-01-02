import org.gradle.api.tasks.testing.Test
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication

plugins {
    `java-library`
}

group = "ssg"
version = property("mdbSqlVersion") as String

val junitVersion = property("junitVersion") as String
val junitPlatformVersion = property("junitPlatformVersion") as String
val assertjVersion = property("assertjVersion") as String
val slf4jVersion = property("slf4jVersion") as String

repositories {
    mavenLocal()
    mavenCentral()
    
    maven {
        name = "MDB-Packages"
        url = uri("https://maven.pkg.github.com/000ssg/MDB")
        credentials {
            username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR") ?: "000ssg"
            password = project.findProperty("gpr.key") as String? ?: System.getenv("PACKAGE_PAT") ?: System.getenv("GITHUB_TOKEN")
        }
    }
    maven {
        name = "PEX-Packages"
        url = uri("https://maven.pkg.github.com/000ssg/PEX")
        credentials {
            username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR") ?: "000ssg"
            password = project.findProperty("gpr.key") as String? ?: System.getenv("PACKAGE_PAT") ?: System.getenv("GITHUB_TOKEN")
        }
    }
    maven {
        name = "lego-flow-Packages"
        url = uri("https://maven.pkg.github.com/000ssg/lego-flow")
        credentials {
            username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR") ?: "000ssg"
            password = project.findProperty("gpr.key") as String? ?: System.getenv("PACKAGE_PAT") ?: System.getenv("GITHUB_TOKEN")
        }
    }
}

subprojects {
    apply(plugin = "java-library")

    group = "ssg"
    version = rootProject.version

    java {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(25))
        }
    }

    tasks.withType<JavaCompile> {
        options.encoding = "UTF-8"
        options.release.set(25)
    }

    tasks.withType<Test> {
        useJUnitPlatform {
            excludeTags("integration")
        }
        maxParallelForks = 1
        // Explicit worker heap (Gradle default is 512m — the full suite builds
        // a PEX dialect engine + MDB stores per test and OOMs at the tail under
        // that; mirrors lego-flow `ciTestHeap` / MDB `mdbTestHeap`).
        maxHeapSize = (findProperty("mdbSqlTestHeap") as String?) ?: "1g"
        jvmArgs("-XX:+HeapDumpOnOutOfMemoryError", "-XX:HeapDumpPath=build/")
        dependsOn(tasks.named("jar"))
        // CI build-once design (lego-flow D-33/D-34, hardened): a Test
        // task's results are never stored in OR restored from the build
        // cache — every job (per-platform, coverage gate, interop) runs
        // the suite live. lego-flow leaves Test tasks cacheable, so a
        // warm-cache run restores most results FROM-CACHE instead of
        // running them; this closes that gap by construction. Compile
        // outputs still restore FROM-CACHE from the build-once job.
        // Local UP-TO-DATE (no-clean) behavior is unchanged.
        outputs.cacheIf { false }
    }

    repositories {
        mavenLocal()
        mavenCentral()
        maven {
            name = "MDB-Packages"
            url = uri("https://maven.pkg.github.com/000ssg/MDB")
            credentials {
                username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR") ?: "000ssg"
                password = project.findProperty("gpr.key") as String? ?: System.getenv("PACKAGE_PAT") ?: System.getenv("GITHUB_TOKEN")
            }
        }
        maven {
            name = "PEX-Packages"
            url = uri("https://maven.pkg.github.com/000ssg/PEX")
            credentials {
                username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR") ?: "000ssg"
                password = project.findProperty("gpr.key") as String? ?: System.getenv("PACKAGE_PAT") ?: System.getenv("GITHUB_TOKEN")
            }
        }
        maven {
            name = "lego-flow-Packages"
            url = uri("https://maven.pkg.github.com/000ssg/lego-flow")
            credentials {
                username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR") ?: "000ssg"
                password = project.findProperty("gpr.key") as String? ?: System.getenv("PACKAGE_PAT") ?: System.getenv("GITHUB_TOKEN")
            }
        }
    }

    dependencies {
        "implementation"("org.slf4j:slf4j-api:$slf4jVersion")
        "testImplementation"("org.slf4j:slf4j-simple:$slf4jVersion")
        "testImplementation"("org.junit.jupiter:junit-jupiter:$junitVersion")
        "testImplementation"("org.assertj:assertj-core:$assertjVersion")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher:$junitPlatformVersion")
    }
}


// ── JaCoCo coverage (unify_0_2_0 Phase 3 — lego-flow pattern) ────────
// The jacoco plugin attaches ONLY with -PenableCoverage=true (CI coverage
// runs + local measurement), so normal builds pay zero instrumentation cost.
// Local:  ./gradlew test -PenableCoverage=true jacocoTestReport jacocoCoverageGate
val enableCoverage = findProperty("enableCoverage")?.toString() == "true"

if (enableCoverage) {
    subprojects.forEach { subproject ->
        subproject.apply(plugin = "jacoco")
        subproject.extensions.configure<org.gradle.testing.jacoco.plugins.JacocoPluginExtension> {
            toolVersion = "0.8.14"
        }
        subproject.tasks.withType<Test> {
            configure<org.gradle.testing.jacoco.plugins.JacocoTaskExtension> {
                includes = listOf("ssg.mdb.*")
            }
        }
        subproject.tasks.withType<org.gradle.testing.jacoco.tasks.JacocoReport> {
            reports.xml.required = true
            classDirectories.setFrom(
                subproject.fileTree(subproject.layout.buildDirectory.dir("classes/java/main"))
            )
        }
        // CI warm-cache priming: the agent jar is resolved lazily at test
        // EXECUTION — build-once never runs tests, so resolve it here or
        // the first test-running job would download it on the Maven
        // Central 429 surface (lego-flow D-33/D-34).
        subproject.tasks.register("primeJacocoAgent") {
            group = "build"
            description = "Resolve (download) this module's JaCoCo agent jar — CI warm-cache priming"
            val cfg = subproject.configurations.named("jacocoAgent")
            inputs.files(cfg)
            doLast {
                logger.lifecycle("primeJacocoAgent: ${subproject.path} -> ${cfg.get().files.size} artifact(s)")
            }
        }
    }
    tasks.register("primeJacocoAgent") {
        group = "build"
        description = "Resolve every module's JaCoCo agent jar — CI warm-cache priming"
        dependsOn(subprojects.map { it.tasks.named("primeJacocoAgent") })
    }
}

// ── CI warm-cache priming: download every test-RUNTIME dependency ─────
// `classes testClasses` resolves only the COMPILE classpaths. The
// testRuntimeOnly dependencies (junit-platform-launcher, slf4j-simple)
// are not pulled by any compile task — the first job that RUNS tests
// would download them, in parallel across jobs, on the Maven Central
// HTTP 429 surface (lego-flow run 130410383915: the ssh-tests job 429'd
// three times on junit-platform-launcher while the warm cache held
// everything else). The build-once job runs the root resolveTestRuntime
// aggregator (serialized — a parallel multi-module resolve burst trips
// the limit) so the warm cache holds every test-time artifact before
// any test job starts (lego-flow D-33/D-34).
subprojects {
    tasks.register("resolveTestRuntime") {
        group = "build"
        description = "Resolve (download) this module's test runtime classpath — CI warm-cache priming"
        val cfg = configurations.named("testRuntimeClasspath")
        inputs.files(cfg)
        doLast {
            logger.lifecycle("resolveTestRuntime: ${project.path} -> ${cfg.get().files.size} artifact(s)")
        }
    }
}
tasks.register("resolveTestRuntime") {
    group = "build"
    description = "Resolve every module's test runtime classpath — CI warm-cache priming"
    dependsOn(subprojects.map { it.tasks.named("resolveTestRuntime") })
}

// Per-module LINE coverage floors. 80 % default; modules below 80 % in the
// unify_0_2_0 baseline get a ratcheted baseline floor (next lower 5 % step)
// that leaves room to climb toward the 80 % uniform target. Raise an entry
// here once the module's coverage climbs. Override any floor:
// -PcoverageFloorOverride=0.90
// Scope: Java modules only — `mdb-sql-benchmarks` (performance measurements,
// not correctness tests) and `mdb-sql-demos` (usage examples) are out of
// scope. History: doc/plans/coverage/WIP_COVERAGE.md.
val coverageFloors: Map<String, Double> = mapOf(
    "mdb-sql-bridge" to 0.70,             // coverage climb #2: 70.1 % with in-module distributed/predicate/DDL-bridge tests
    "mdb-sql-server-impl" to 0.70,        // coverage climb #1: 73.9 % with in-module wire tests (scripted channel + real socket)
    "mdb-nosql-bridge" to 0.90            // coverage climb #3: 92.1 % with in-module serializer/tracking/factory tests
)
// Aggregate floor over the in-scope modules (bridge + server-impl +
// nosql-bridge); raise toward 0.80 as module floors climb.
val coverageAggregateFloor = 0.75
val coverageFloorOverride = findProperty("coverageFloorOverride")?.toString()?.toDoubleOrNull()

tasks.register("jacocoCoverageGate") {
    group = "verification"
    description = "Fail if any module's line coverage is below its per-module floor"
    if (enableCoverage) {
        dependsOn(subprojects.map { it.tasks.named("jacocoTestReport") })
    }
    doLast {
        val lineCounter = Regex("<counter type=\"LINE\" missed=\"(\\d+)\" covered=\"(\\d+)\"")
        var totalM = 0L
        var totalC = 0L
        var analyzed = 0
        val failures = mutableListOf<String>()
        val missing = mutableListOf<String>()
        logger.lifecycle("Per-module line coverage (floors; 80 % default, baseline floors in coverageFloors):")
        subprojects.sortedBy { it.path }.forEach { p ->
            // Out of scope: benchmarks (performance) + demos (usage examples).
            if (p.name in setOf("mdb-sql-benchmarks", "mdb-sql-demos")) return@forEach
            val xml = p.layout.buildDirectory.file("reports/jacoco/test/jacocoTestReport.xml").get().asFile
            val resultsDir = p.layout.buildDirectory.file("test-results/test").get().asFile
            val anyResults = resultsDir.listFiles()?.any { f -> f.name.startsWith("TEST-") } ?: false
            val mainDir = p.layout.buildDirectory.dir("classes/java/main").get().asFile
            val anyClasses = mainDir.listFiles()?.any { it.isDirectory || it.name.endsWith(".class") } ?: false
            // No LINE counter in the report: classify the skip.
            //  - no production classes: test-only module (mdb-sql-integration,
            //    mdb-nosql-integration) — its tests cover OTHER modules' code,
            //    which is measured in those modules' own in-module runs
            //  - no in-module tests: production code tested from another
            //    module (none currently — mdb-nosql-bridge gained its
            //    in-module suite in coverage climb #3)
            //  - otherwise: exec wiring broke — hard-fail
            fun classifyAndSkip(): Boolean {
                when {
                    !anyClasses -> logger.lifecycle("${p.path.padEnd(40)}  SKIPPED — test-only module (no production classes)")
                    !anyResults -> logger.lifecycle("${p.path.padEnd(40)}  SKIPPED — no in-module tests (suite lives in mdb-nosql-integration)")
                    else -> {
                        missing.add(p.path)
                        logger.lifecycle("${p.path.padEnd(40)}  NO REPORT — exec data missing")
                    }
                }
                return true
            }
            if (!xml.exists()) {
                classifyAndSkip()
                return@forEach
            }
            // the LAST LINE counter in the document is the root (module total)
            var root: MatchResult? = null
            for (m in lineCounter.findAll(xml.readText())) root = m
            if (root == null) {
                classifyAndSkip()
                return@forEach
            }
            val missed = root.groupValues[1].toLong()
            val covered = root.groupValues[2].toLong()
            if (missed + covered == 0L) return@forEach
            val rate = covered.toDouble() / (missed + covered)
            val floor = coverageFloorOverride ?: (coverageFloors[p.name] ?: 0.80)
            totalM += missed
            totalC += covered
            analyzed++
            val ok = rate + 1e-9 >= floor
            if (!ok) failures.add("${p.path} (${String.format("%.1f", rate * 100)} % < floor ${String.format("%3.0f", floor * 100)} %)")
            logger.lifecycle("${p.path.padEnd(40)}  ${String.format("%6.1f", rate * 100)} %   floor ${String.format("%3.0f", floor * 100)} %   ${if (ok) "ok" else "BELOW"}")
        }
        val inScope = subprojects.filter { it.name !in setOf("mdb-sql-benchmarks", "mdb-sql-demos") }.size
        val aggRate = if (totalM + totalC > 0) totalC.toDouble() / (totalM + totalC) else 0.0
        val aggFloor = coverageFloorOverride ?: coverageAggregateFloor
        logger.lifecycle("${"AGGREGATE (${analyzed} of $inScope modules)".padEnd(40)}  ${String.format("%6.1f", aggRate * 100)} %   floor ${String.format("%3.0f", aggFloor * 100)} %   ${if (aggRate + 1e-9 >= aggFloor) "ok" else "BELOW"}")
        if (analyzed == 0) throw GradleException("coverage-gate: no module reports found — run with -PenableCoverage=true and exec files in place")
        if (missing.isNotEmpty()) {
            throw GradleException("coverage-gate: exec data missing for ${missing.size} module(s): " + missing.joinToString(", "))
        }
        if (failures.isNotEmpty() || aggRate + 1e-9 < aggFloor) {
            throw GradleException("coverage gate failed: " + failures.joinToString("; ") + if (aggRate + 1e-9 < aggFloor) " aggregate ${String.format("%.1f", aggRate * 100)} % < ${String.format("%3.0f", aggFloor * 100)} %" else "")
        }
        logger.lifecycle("coverage-gate: PASS")
    }
}

// ── Maven Publish ──
val nonPublishedProjects = setOf("mdb-sql-benchmarks", "mdb-sql-demos", "mdb-sql-interop-tests")

// ArtifactId overrides: published artifacts use unique names to avoid conflicts
// with sibling projects on GitHub Packages (all share groupId "ssg").
// Project names follow sibling conventions (ssg:artifactId); published names differ.
val artifactIdOverrides: Map<String, String> = mapOf(
    "mdb-sql-bridge" to "mdb-sql-project-bridge",
    "mdb-sql-server-impl" to "mdb-sql-project-server",
    "mdb-sql-integration" to "mdb-sql-project-integration",
    "mdb-sql-benchmarks" to "mdb-sql-project-benchmarks",
    "mdb-nosql-bridge" to "mdb-nosql-project-bridge",
    "mdb-nosql-integration" to "mdb-nosql-project-integration"
)

subprojects.forEach { subproject ->
    if (subproject.name in nonPublishedProjects) return@forEach
    
    subproject.plugins.apply("maven-publish")
    
    subproject.configure<PublishingExtension> {
        publications.create("maven", MavenPublication::class.java) {
            from(subproject.components.getByName("java"))
            
            groupId = subproject.group.toString()
            artifactId = artifactIdOverrides[subproject.name] ?: subproject.name
            version = subproject.version.toString()
            
            pom {
                name.set(subproject.name)
                description.set(subproject.description ?: "MDB-SQL ${subproject.name} module")
                url.set("https://github.com/000ssg/MDB-SQL")
                
                licenses {
                    license {
                        name.set("MIT")
                        url.set("https://opensource.org/licenses/MIT")
                    }
                }
                developers {
                    developer {
                        id.set("000ssg")
                        name.set("Sergey Sidorov")
                    }
                }
                scm {
                    connection.set("scm:git:git@github.com:000ssg/MDB-SQL.git")
                    developerConnection.set("scm:git:git@github.com:000ssg/MDB-SQL.git")
                    url.set("https://github.com/000ssg/MDB-SQL")
                }
            }
        }
        
        repositories {
            maven {
                name = "GitHubPackages"
                url = uri("https://maven.pkg.github.com/000ssg/MDB-SQL")
                credentials {
                    username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR") ?: "000ssg"
                    password = project.findProperty("gpr.key") as String? ?: System.getenv("PACKAGE_PAT") ?: System.getenv("GITHUB_TOKEN")
                }
            }
        }
    }
}
