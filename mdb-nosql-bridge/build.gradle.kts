description = "MDB NoSQL Bridge — MDB fragment store wired to PEX NoSQL engine"

dependencies {
    implementation("ssg:mdb-api:${property("mdbVersion")}")
    implementation("ssg:mdb-core:${property("mdbVersion")}")
    implementation("ssg:mdb-tx:${property("mdbVersion")}")
    implementation("ssg:pex-nosql-core:${property("pexVersion")}")
    implementation("ssg:pex-nosql-dialects:${property("pexVersion")}")
    implementation("ssg:pex-nosql-dialect-mongodb:${property("pexVersion")}")
    implementation("ssg:pex-nosql-dialect-cassandra:${property("pexVersion")}")
    // InMemoryFragmentStore for in-module tests (lives in MDB's server module)
    testImplementation("ssg:mdb-server-java:${property("mdbVersion")}")
}
