// Top-level build file where you can add configuration options common to all sub-projects/modules.

import com.diffplug.spotless.extra.wtp.EclipseWtpFormatterStep

buildscript {
    val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

    // group:name:minimum version. Advisories: Bouncy Castle GHSA-9pwp-9qqc-pr26 and GHSA-qp49-qgx5-5m26
    // (1.85), GHSA-wg6q-6289-32hp (1.84); jose4j GHSA-3677-xxcr-wjqv; jdom2 GHSA-2363-cqg2-863c;
    // commons-lang3 GHSA-j288-q9x7-2f5v; httpclient GHSA-7r82-7xv7-xcpj; guava GHSA-xxph-c9ww-hj94;
    // freemarker GHSA-27j2-h3m2-8237 (the Kover coverage plugin brings it in).
    val toolingFloors = listOf(
        "org.bouncycastle:bcprov-jdk18on:1.87",
        "org.bouncycastle:bcpkix-jdk18on:1.87",
        "org.bouncycastle:bcutil-jdk18on:1.87",
        "org.bitbucket.b_c:jose4j:0.9.6",
        "org.jdom:jdom2:2.0.6.1",
        "org.apache.commons:commons-lang3:3.18.0",
        "org.apache.httpcomponents:httpclient:4.5.14",
        "com.google.guava:guava:33.7.2-jre",
        "org.freemarker:freemarker:2.3.35",
    )
    extra.set("toolingFloors", toolingFloors)
    extra.set("TRANSLATIONS_ONLY", System.getenv("TRANSLATIONS_ONLY")?.trim())
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath(libs.findLibrary("kotlin-gradle-plugin").get())
        classpath(libs.findLibrary("ksp-gradle-plugin").get())

        // Minimum versions for libraries that the Android Gradle plugin (and its lint) bring in at
        // versions with known vulnerabilities. They are build tools: nothing here is in the APK. A
        // constraint only raises a version, it adds no library. Drop an entry once the plugin itself
        // ships a fixed version (.github/workflows/security.yml says which tool brings in what).
        constraints {
            toolingFloors.forEach { add("classpath", it) }
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.dynamic.feature) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt.android) apply false
    // Loaded here (and applied in :app) so that the constraints above also reach the plugin's own libraries.
    alias(libs.plugins.kover) apply false
    alias(libs.plugins.spotless)
}

subprojects {
    buildscript {
        repositories {
            google()
            mavenCentral()
        }
    }
}

allprojects {
    repositories {
        mavenLocal()
        google()
        mavenCentral()
    }
}

// The same floors for the tool classpaths of the modules: Android lint, KSP and the annotation
// processors (Hilt's compiler brings an old guava). Never the runtime classpaths, so the libraries
// that go into the APK are exactly what the dependencies declare.
@Suppress("UNCHECKED_CAST")
val toolingFloors = extra.get("toolingFloors") as List<String>
subprojects {
    configurations
        .matching {
            it.name == "androidLintTool" ||
                it.name.contains("kspClasspath", ignoreCase = true) ||
                (it.name.startsWith("ksp") && it.name.endsWith("ProcessorClasspath")) ||
                it.name.contains("AnnotationProcessor", ignoreCase = true)
        }.configureEach {
            toolingFloors.forEach { floor -> project.dependencies.constraints.add(name, floor) }
        }
}

// Spotless downloads google-java-format into a configuration of its own, which the constraints above do
// not reach. Version 1.28.0 asks for guava 32.1.3-jre (GHSA-xxph-c9ww-hj94), so say here which guava it
// gets. Only the formatter changes; guava is not in the APK.
dependencies {
    components {
        withModule("com.google.googlejavaformat:google-java-format") {
            allVariants {
                withDependencies {
                    filter { it.group == "com.google.guava" && it.name == "guava" }
                        .forEach { it.version { require("33.7.2-jre") } }
                }
            }
        }

        // The same for logback, which only ktlint's CLI module asks for (ktlint 1.8.0 pins logback-classic
        // 1.3.16, the Java 8 line, which has no fixes). Spotless resolves that module but never runs the CLI, and
        // the build JDK is 17, so the 1.5 line is safe. Advisories, all in logback-core: GHSA-qqpg-mvqg-649v
        // (fixed in 1.5.25), GHSA-p47f-322f-whfh (1.5.33), GHSA-jhq6-gfmj-v8fx (1.5.34). Drop this once a ktlint
        // release asks for logback 1.5.34 or later itself. Only the formatter changes; logback is not in the APK.
        withModule("com.pinterest.ktlint:ktlint-cli") {
            allVariants {
                withDependencies {
                    filter { it.group == "ch.qos.logback" }
                        .forEach { it.version { require("1.5.34") } }
                }
            }
        }
    }
}

// Shelldon-written files that sit in an upstream package because they test an upstream class.
val shelldonOwnedOutsideItsPackage = "app/src/test/kotlin/org/connectbot/data/PubkeyRepositoryVaultTest.kt"

spotless {
    // Local runs only look at files changed since main. CI passes -PspotlessFull and checks everything.
    if (!providers.gradleProperty("spotlessFull").isPresent) {
        ratchetFrom = "origin/main"
    }

    java {
        target("app/src/main/java/org/connectbot/**/*.java")
        importOrder()
        removeUnusedImports()
        googleJavaFormat()
        licenseHeaderFile("spotless/license-header.txt")
    }

    // One ktlint run over all Kotlin, upstream and Shelldon code alike. Spotless allows only one
    // kotlin block, so it carries no licence header; the headers come from the two blocks below.
    kotlin {
        target("app/src/**/*.kt", "build-logic/src/**/*.kt", "ctap2/src/**/*.kt", "ctap2-android/src/**/*.kt")
        ktlint("1.8.0")
            .customRuleSets(listOf("io.nlopez.compose.rules:ktlint:0.6.8"))
    }

    // Licence headers, one block per owner. The delimiter lets a file start with @file: annotations.
    format("upstreamKotlinHeader") {
        target("app/src/**/*.kt", "build-logic/src/**/*.kt", "ctap2/src/**/*.kt", "ctap2-android/src/**/*.kt")
        // Project-owned code carries the Shelldon header instead (next block).
        targetExclude("app/src/**/org/connectbot/shelldon/**", shelldonOwnedOutsideItsPackage)
        licenseHeaderFile("spotless/license-header.txt", "(package |@file|import )")
    }

    // Shelldon-owned Kotlin files: their own licence header.
    format("shelldonKotlin") {
        target("app/src/**/org/connectbot/shelldon/**/*.kt", shelldonOwnedOutsideItsPackage)
        licenseHeaderFile("spotless/shelldon-license-header.txt", "(package |@file|import )")
        trimTrailingWhitespace()
        endWithNewline()
    }

    kotlinGradle {
        target("**/*.gradle.kts")
        ktlint("1.8.0")
    }

    format("xml") {
        target("**/*.xml")
        targetExclude("**/.idea/**/*.xml", "**/build/**/*.xml")
        trimTrailingWhitespace()
        endWithNewline()
    }

    yaml {
        target(".github/**/*.yml", ".github/**/*.yaml")
        trimTrailingWhitespace()
        endWithNewline()
    }

    format("toml") {
        target("**/*.toml")
        trimTrailingWhitespace()
        endWithNewline()
    }

    format("misc") {
        target(listOf("**/*.md", "**/.gitignore", "**/.gitattributes", "**/.editorconfig"))
        trimTrailingWhitespace()
        endWithNewline()
    }
}

tasks.named("check") {
    dependsOn(gradle.includedBuild("build-logic").task(":check"))
}
