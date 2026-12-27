/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.resolve.DirectoryCodeResolver

buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("gg.jte:jte:3.1.16")
    }
}

plugins {
    id("java")
    id("application")
    id("jacoco")
}

group = "forked"
version = "1.0-SNAPSHOT"

application {
    mainClass.set("forked.Main")
}

repositories {
    mavenCentral()
}

val javalinVersion = "7.3.0"
val jteVersion = "3.1.16"
val webauthn4jVersion = "0.28.5.RELEASE"
val swaggerUiWebjarVersion = "5.36.0"
val lombokVersion = "1.18.48"
val postgresqlVersion = "42.7.3"
val hibernateVersion = "7.0.0.Beta1"
val junitVersion = "5.10.3"
val h2Version = "2.3.232"

val jteSourceDir = layout.projectDirectory.dir("src/main/jte")
val jteGeneratedDir = layout.buildDirectory.dir("generated/sources/jte")

dependencies {
    implementation("io.javalin:javalin-bundle:$javalinVersion") {
        exclude(group = "org.eclipse.jetty.toolchain", module = "jetty-jakarta-servlet-api")
    }
    implementation("io.javalin:javalin-rendering-jte:$javalinVersion")
    implementation("gg.jte:jte:$jteVersion")
    implementation("com.webauthn4j:webauthn4j-core:$webauthn4jVersion")
    implementation("org.webjars:swagger-ui:$swaggerUiWebjarVersion")
    compileOnly("org.projectlombok:lombok:$lombokVersion")
    annotationProcessor("org.projectlombok:lombok:$lombokVersion")
    implementation("org.postgresql:postgresql:$postgresqlVersion")
    implementation("com.h2database:h2:$h2Version")
    implementation("org.hibernate.orm:hibernate-core:$hibernateVersion")
    annotationProcessor("org.hibernate.orm:hibernate-jpamodelgen:$hibernateVersion")
    testImplementation(platform("org.junit:junit-bom:$junitVersion"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val generateJte = tasks.register("generateJte") {
    inputs.files(fileTree(jteSourceDir))
    outputs.dir(jteGeneratedDir)
    doLast {
        val srcPath = jteSourceDir.asFile.toPath()
        val outPath = jteGeneratedDir.get().asFile.toPath()
        outPath.toFile().mkdirs()
        if (srcPath.toFile().exists()) {
            val engine = TemplateEngine.create(
                DirectoryCodeResolver(srcPath),
                outPath,
                ContentType.Html,
                null,
                "gg.jte.generated.precompiled"
            )
            engine.setTrimControlStructures(true)
            engine.cleanAll()
            engine.generateAll()
        }
    }
}

sourceSets {
    main {
        java.srcDir(jteGeneratedDir)
    }
}

tasks.processResources {
    from(layout.projectDirectory.file("docs/agent-guide.md")) {
        into("docs")
    }
}

tasks.compileJava {
    dependsOn(generateJte)
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
}

tasks.test {
    useJUnitPlatform()
    extensions.configure(JacocoTaskExtension::class) {
        includes = listOf("forked.*")
    }
    finalizedBy(tasks.jacocoTestReport)
}

jacoco {
    toolVersion = "0.8.13"
}

val jacocoExcludes = listOf(
    "gg/jte/generated/**",
    "forked/RecipeQueries_*.class",
    "forked/models/*_.class"
)

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
    classDirectories.setFrom(
        files(classDirectories.files.map {
            fileTree(it) {
                exclude(jacocoExcludes)
            }
        })
    )
}

tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test)
    classDirectories.setFrom(
        files(classDirectories.files.map {
            fileTree(it) {
                exclude(jacocoExcludes)
            }
        })
    )
    violationRules {
        rule {
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = "0.95".toBigDecimal()
            }
            limit {
                counter = "INSTRUCTION"
                value = "COVEREDRATIO"
                minimum = "0.95".toBigDecimal()
            }
        }
    }
}

tasks.check {
    dependsOn(tasks.jacocoTestCoverageVerification)
}