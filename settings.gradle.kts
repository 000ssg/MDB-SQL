rootProject.name = "mdb-sql"

include(
    "mdb-sql-bridge",
    "mdb-sql-server-impl",
    "mdb-sql-integration",
    "mdb-sql-benchmarks",
    "mdb-nosql-bridge",
    "mdb-nosql-integration"
)
include("mdb-sql-demos")
// Opt-in only — never compiled/run by a plain `./gradlew test`
// (build.gradle.kts gates compileTestJava + Test on -PskipInteropTests=false)
include("mdb-sql-interop-tests")
