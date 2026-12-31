// MDB-SQL Demos — usage examples and scenario demonstrations
// Excluded from Maven publish lifecycle; for reference only.

val slf4jVersion = "2.0.16"

plugins { `java-library` }

group = "ssg"
version = rootProject.version

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(25)
}

afterEvaluate {
    plugins.withId("maven-publish") {
        // Remove the maven-publish plugin to exclude demos from publishing
    }
}

tasks.register<JavaExec>("runDemos") {
    group = "verification"
    description = "Run all MDB-SQL demos"
    mainClass = "ssg.mdb.sql.demo.DemoRunner"
    classpath = sourceSets["main"].runtimeClasspath
}

dependencies {
    // MDB-SQL modules
    api(project(":mdb-sql-bridge"))
    api(project(":mdb-sql-server-impl"))
    api(project(":mdb-nosql-bridge"))

    // PEX SQL (transitive through mdb-sql-bridge but not declared as api there)
    api("ssg:pex-sql-dialects:${property("pexVersion")}")
    api("ssg:pex-sql-dialect-postgresql:${property("pexVersion")}")
    api("ssg:pex-sql-dialect-mysql:${property("pexVersion")}")
    api("ssg:pex-sql-dialect-oracle:${property("pexVersion")}")
    api("ssg:pex-sql-dialect-mssql:${property("pexVersion")}")
    api("ssg:pex-nosql-dialect-mongodb:${property("pexVersion")}")
    api("ssg:pex-nosql-dialect-cassandra:${property("pexVersion")}")
    api("ssg:pex-sql-core:${property("pexVersion")}")
    api("ssg:pex-base:${property("pexVersion")}")

    // PEX NoSQL (needed for NoSQL bridge demo)
    api("ssg:pex-nosql-core:${property("pexVersion")}")
    api("ssg:pex-nosql-dialects:${property("pexVersion")}")

    // MDB (transitive through mdb-sql-bridge but not declared as api there)
    api("ssg:mdb-api:${property("mdbVersion")}")
    api("ssg:mdb-server-java:${property("mdbVersion")}")
    api("ssg:mdb-tx:${property("mdbVersion")}")
    api("ssg:mdb-distributed-api:${property("mdbVersion")}")

    implementation("org.slf4j:slf4j-api:$slf4jVersion")
    implementation("org.slf4j:slf4j-simple:$slf4jVersion")
}

tasks.register<JavaExec>("runAllDemos") {
    description = "Run all MDB-SQL demos"
    group = "verification"
    mainClass = "ssg.mdb.sql.demo.DemoRunner"
    classpath = sourceSets["main"].runtimeClasspath
}
