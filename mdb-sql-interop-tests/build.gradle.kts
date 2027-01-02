// mdb-sql-interop-tests — PEX ↔ MDB ↔ MDB-SQL interoperability (in-process)
//
// BUILD POLICY: this module is NOT part of the normal build. A plain
// `./gradlew test` never compiles or runs it. Opt-in only:
//     ./gradlew :mdb-sql-interop-tests:test -PskipInteropTests=false [-Pinterop.group=interop-sql]
// The dependency list below is a MIRROR of mdb-sql-interop-tests/pom.xml —
// adding an interop cell requires updating BOTH files.

val interopEnabled = findProperty("skipInteropTests") == "false"
val interopGroup = findProperty("interop.group")?.toString()

dependencies {
    // Mirror of pom.xml — the MDB-SQL module under test + the sibling APIs it exercises
    "testImplementation"(project(":mdb-sql-bridge"))
    "testImplementation"("ssg:mdb-api:${property("mdbVersion")}")
    "testImplementation"("ssg:mdb-server-java:${property("mdbVersion")}")
    "testImplementation"("ssg:pex-sql-core:${property("pexVersion")}")
    "testImplementation"("ssg:pex-sql-dialects:${property("pexVersion")}")
    "testImplementation"("ssg:pex-sql-dialect-postgresql:${property("pexVersion")}")
    "testImplementation"("ssg:pex-sql-dialect-mysql:${property("pexVersion")}")
    "testImplementation"("ssg:pex-sql-dialect-oracle:${property("pexVersion")}")
    "testImplementation"("ssg:pex-sql-dialect-mssql:${property("pexVersion")}")
    // junit + assertj + slf4j come from the root subprojects block
}

tasks.named("compileTestJava") { enabled = interopEnabled }

tasks.withType<Test> {
    enabled = interopEnabled
    if (interopGroup != null) {
        useJUnitPlatform { includeTags(interopGroup) }
    }
    systemProperty("interop.group", interopGroup ?: "")
}

// Test-only module — no artifact (mirrors the Maven install/deploy skip)
tasks.withType<Jar> { enabled = false }
