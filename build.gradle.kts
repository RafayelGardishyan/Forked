/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 * Copyright (C) 2026 Rafayel Gardishyan
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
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

val javalinVersion = "6.3.0"
val jteVersion = "3.1.16"
val webauthn4jVersion = "0.28.5.RELEASE"
val lombokVersion = "1.18.48"
val postgresqlVersion = "42.7.3"
val hibernateVersion = "7.0.0.Beta1"
val junitVersion = "5.10.3"
val h2Version = "2.3.232"

val jteSourceDir = layout.projectDirectory.dir("src/main/jte")
val jteGeneratedDir = layout.buildDirectory.dir("generated/sources/jte")

dependencies {
    implementation("io.javalin:javalin-bundle:$javalinVersion")
    implementation("io.javalin:javalin-rendering:$javalinVersion")
    implementation("gg.jte:jte:$jteVersion")
    implementation("com.webauthn4j:webauthn4j-core:$webauthn4jVersion")
    compileOnly("org.projectlombok:lombok:$lombokVersion")
    annotationProcessor("org.projectlombok:lombok:$lombokVersion")
    implementation("org.postgresql:postgresql:$postgresqlVersion")
    implementation("org.hibernate.orm:hibernate-core:$hibernateVersion")
    annotationProcessor("org.hibernate.orm:hibernate-jpamodelgen:$hibernateVersion")
    testImplementation(platform("org.junit:junit-bom:$junitVersion"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("com.h2database:h2:$h2Version")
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

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
    classDirectories.setFrom(
        files(classDirectories.files.map {
            fileTree(it) {
                exclude(
                    "gg/jte/generated/**",
                    "forked/RecipeQueries_*.class"
                )
            }
        })
    )
}