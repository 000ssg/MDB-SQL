description = "MDB-SQL Server — PostgreSQL wire protocol server"

dependencies {
    api(project(":mdb-sql-bridge"))

    implementation("ssg:mdb-server-java:${property("mdbVersion")}")
    implementation("ssg:mdb-distributed-api:${property("mdbVersion")}")
    implementation("ssg:mdb-distributed-core:${property("mdbVersion")}")
    implementation("ssg:mdb-distributed-server:${property("mdbVersion")}")
    implementation("ssg:mdb-stat-core:${property("mdbVersion")}")
    implementation("ssg:lego-flow-service:${property("legoFlowVersion")}")

    // PEX SQL — imported directly by PgWireSession, MdbSqlServer etc.
    // (not transitively visible from :mdb-sql-bridge's implementation scope)
    implementation("ssg:pex-sql-core:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialects:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-postgresql:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-mysql:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-oracle:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-mssql:${property("pexVersion")}")
}
