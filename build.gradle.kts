plugins {
    `java-library`
}

group = "ssg"
version = "1.0.0-SNAPSHOT"

subprojects {
    apply(plugin = "java-library")

    group = "ssg"
    version = rootProject.version

    java {
        toolchain {
            languageVersion = JavaLanguageVersion.of(25)
        }
    }

    tasks.withType<JavaCompile> {
        options.encoding = "UTF-8"
        options.release.set(25)
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        maxParallelForks = 4
    }

    repositories {
        mavenLocal()
        mavenCentral()
    }

    dependencies {
        "testImplementation"("org.junit.jupiter:junit-jupiter:${property("junitVersion")}")
        "testImplementation"("org.assertj:assertj-core:${property("assertjVersion")}")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }
}
