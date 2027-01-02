description = "MDB-SQL Benchmarks"

dependencies {
    implementation(project(":mdb-sql-bridge"))
    implementation("ssg:mdb-server-java:${property("mdbVersion")}")

    // PEX SQL — imported directly by benchmark tests (not transitively visible)
    implementation("ssg:pex-sql-core:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialects:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-postgresql:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-mysql:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-oracle:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-mssql:${property("pexVersion")}")
}

tasks.withType<Test> {
    jvmArgs(
        "--enable-preview",
        "-XX:+FlightRecorder",
        "-Xmx1500m",
        "-Xms256m"
    )
    include("**/*Benchmark.class")
    testLogging {
        showStandardStreams = true
    }
}
