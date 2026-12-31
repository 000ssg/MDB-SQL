description = "MDB-SQL Integration Tests"

dependencies {
    implementation(project(":mdb-sql-bridge"))
    implementation(project(":mdb-sql-server-impl"))

    implementation("ssg:mdb-server-java:${property("mdbVersion")}")
    implementation("ssg:mdb-distributed-api:${property("mdbVersion")}")
    implementation("ssg:mdb-distributed-core:${property("mdbVersion")}")
    implementation("ssg:mdb-distributed-server:${property("mdbVersion")}")
    implementation("ssg:mdb-stat-core:${property("mdbVersion")}")
    implementation("ssg:lego-flow-service:${property("legoFlowVersion")}")

    // PEX SQL — imported directly by integration tests (not transitively visible)
    implementation("ssg:pex-sql-core:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialects:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-postgresql:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-mysql:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-oracle:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-mssql:${property("pexVersion")}")
}
