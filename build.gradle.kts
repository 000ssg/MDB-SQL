import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.tasks.Jar

plugins {
    `java-library`
}

group = "ssg"
version = "0.1.0-SNAPSHOT"

// Centralize version constants from gradle.properties (using non-deprecated API for Gradle 9.x)
val junitVersion = property("junitVersion") as String
val junitPlatformVersion = property("junitPlatformVersion") as String
val assertjVersion = property("assertjVersion") as String

repositories {
    mavenLocal()
    mavenCentral()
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
        useJUnitPlatform()
        // ── Disable parallel test execution within each module.
        //    Integration tests use shared server instances not safe for parallel execution.
        maxParallelForks = 1
        dependsOn(tasks.named("jar"))
    }

    repositories {
        mavenLocal()
        mavenCentral()
    }

    dependencies {
        "testImplementation"("org.junit.jupiter:junit-jupiter:$junitVersion")
        "testImplementation"("org.assertj:assertj-core:$assertjVersion")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher:$junitPlatformVersion")
    }
}
