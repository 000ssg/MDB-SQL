description = "MDB-SQL Bridge — MDB fragment store wired to PEX SQL engine"

dependencies {
    // External ssg artifacts (resolved from Maven local/central)
    implementation("ssg:mdb-api:${property("mdbVersion")}")
    implementation("ssg:mdb-core:${property("mdbVersion")}")
    implementation("ssg:mdb-tx:${property("mdbVersion")}")
    implementation("ssg:mdb-sql-api:${property("mdbVersion")}")
    implementation("ssg:mdb-sql-core:${property("mdbVersion")}")
    // MDB's SQL server (provides SchemaChangeListener used by MdbDdlBridge)
    implementation("ssg:mdb-sql-server:${property("mdbVersion")}")
    implementation("ssg:mdb-distributed-api:${property("mdbVersion")}")
    implementation("ssg:mdb-distributed-core:${property("mdbVersion")}")
    implementation("ssg:mdb-distributed-server:${property("mdbVersion")}")
    implementation("ssg:mdb-stat-core:${property("mdbVersion")}")

    // PEX SQL artifacts
    implementation("ssg:pex-sql-core:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialects:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-postgresql:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-mysql:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-oracle:${property("pexVersion")}")
    implementation("ssg:pex-sql-dialect-mssql:${property("pexVersion")}")
    implementation("ssg:pex-sql-olap:${property("pexVersion")}")
    implementation("ssg:pex-sql-streaming:${property("pexVersion")}")
}
