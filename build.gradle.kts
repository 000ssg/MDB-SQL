import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.tasks.Jar
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication

plugins {
    `java-library`
}

group = "ssg"
version = "0.1.0-SNAPSHOT"

// Centralize version constants from gradle.properties (using non-deprecated API for Gradle 9.x)
val junitVersion = property("junitVersion") as String
val junitPlatformVersion = property("junitPlatformVersion") as String
val assertjVersion = property("assertjVersion") as String
val slf4jVersion = property("slf4jVersion") as String

repositories {
    mavenLocal()
    mavenCentral()
    
    // GitHub Packages for sibling project dependencies
    maven {
        name = "MDB-Packages"
        url = uri("https://maven.pkg.github.com/000ssg/MDB")
        credentials {
            username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
            password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
        }
    }
    maven {
        name = "PEX-Packages"
        url = uri("https://maven.pkg.github.com/000ssg/PEX")
        credentials {
            username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
            password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
        }
    }
    maven {
        name = "lego-flow-Packages"
        url = uri("https://maven.pkg.github.com/000ssg/lego-flow")
        credentials {
            username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
            password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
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

    // ── Test configuration ─────────────────────────────────────────────
    tasks.withType<Test> {
        useJUnitPlatform {
            excludeTags("integration")
        }
        // ── Disable parallel test execution within each module.
        //    Integration tests use shared server instances not safe for parallel execution.
        maxParallelForks = 1
        dependsOn(tasks.named("jar"))
    }

    repositories {
        mavenLocal()
        mavenCentral()
        // GitHub Packages for sibling project dependencies
        maven {
            name = "MDB-Packages"
            url = uri("https://maven.pkg.github.com/000ssg/MDB")
            credentials {
                username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
                password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
            }
        }
        maven {
            name = "PEX-Packages"
            url = uri("https://maven.pkg.github.com/000ssg/PEX")
            credentials {
                username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
                password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
            }
        }
        maven {
            name = "lego-flow-Packages"
            url = uri("https://maven.pkg.github.com/000ssg/lego-flow")
            credentials {
                username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
                password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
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


// ── Maven Publish — for publishing to local repo or GitHub Packages ──
// Skip benchmarks module (JMH benchmarks, not a library)
val skipPublishProjects = setOf("mdb-sql-benchmarks")

// ArtifactId overrides to avoid conflicts with MDB project packages on GitHub Packages.
// MDB publishes ssg:mdb-sql-bridge, ssg:mdb-sql-server, etc. under the MDB repo.
// These overrides give MDB-SQL unique artifactIds: mdb-sql-project-*, mdb-nosql-project-*
val artifactIdOverrides: Map<String, String> = mapOf(
    "mdb-sql-bridge" to "mdb-sql-project-bridge",
    "mdb-sql-server" to "mdb-sql-project-server",
    "mdb-sql-integration" to "mdb-sql-project-integration",
    "mdb-sql-benchmarks" to "mdb-sql-project-benchmarks",
    "mdb-nosql-bridge" to "mdb-nosql-project-bridge",
    "mdb-nosql-integration" to "mdb-nosql-project-integration"
)

subprojects.forEach { subproject ->
    if (subproject.name in skipPublishProjects) return@forEach
    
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
