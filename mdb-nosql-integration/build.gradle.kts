description = "MDB NoSQL Integration Tests"

dependencies {
    implementation(project(":mdb-nosql-bridge"))

    implementation("ssg:mdb-api:${property("mdbVersion")}")
    implementation("ssg:mdb-core:${property("mdbVersion")}")
    implementation("ssg:mdb-server-java:${property("mdbVersion")}")
    implementation("ssg:pex-nosql-core:${property("pexVersion")}")
    implementation("ssg:pex-nosql-dialects:${property("pexVersion")}")
    implementation("ssg:pex-nosql-dialect-mongodb:${property("pexVersion")}")
    implementation("ssg:pex-nosql-dialect-cassandra:${property("pexVersion")}")

}
