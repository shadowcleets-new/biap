pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "biap"
include(":app")
include(":baselineprofile")

// Security floors from Dependabot. None of these libraries are declared here; other libraries
// and the build plugins (AGP, Firebase, Spotless) pull them in. Wherever one turns up - in the
// app, the build classpath or the tests - it is raised to at least the patched version. Remove
// a line once the library that pulls it in ships the fix by itself.
val securityFloors = mapOf(
    "com.google.guava:guava" to "33.7.2", // CompactHashMap deserialization (alert 11)
    "org.bouncycastle:bcprov-jdk18on" to "1.85", // name constraints, ASN.1 depth (alerts 9, 10)
    "org.bouncycastle:bcpkix-jdk18on" to "1.85", // risky crypto (alert 5); kept with bcprov
    "org.bouncycastle:bcutil-jdk18on" to "1.85", // kept with bcprov
    "com.squareup.wire:wire-runtime" to "6.4.5", // decoder integer overflow (alert 8)
    "org.bitbucket.b_c:jose4j" to "0.9.6", // compressed JWE DoS (alert 4)
    "org.jdom:jdom2" to "2.0.6.1", // XXE (alert 3)
    "org.apache.commons:commons-lang3" to "3.18.0", // uncontrolled recursion (alert 2)
    "org.apache.httpcomponents:httpclient" to "4.5.14" // XSS (alert 1)
)

fun raiseToFloor(details: DependencyResolveDetails) {
    val floor = securityFloors["${details.requested.group}:${details.requested.name}"] ?: return
    val requested = details.requested.version ?: return
    // Guava carries its flavour in the version (-android / -jre); keep the flavour.
    // A bare old Guava request (e.g. 18.0) predates the flavours and gets the -jre one.
    val flavour = requested.substringAfter('-', "").let {
        if (it.isNotEmpty()) {
            "-$it"
        } else if (details.requested.name == "guava") {
            "-jre"
        } else {
            ""
        }
    }
    val number = requested.substringBefore('-')
    if (compareVersions(number, floor) < 0) details.useVersion(floor + flavour)
}

fun compareVersions(a: String, b: String): Int {
    val x = a.split('.').map { it.toIntOrNull() ?: 0 }
    val y = b.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) {
        val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
        if (d != 0) return d
    }
    return 0
}

gradle.allprojects {
    buildscript.configurations.configureEach { resolutionStrategy.eachDependency { raiseToFloor(this) } }
    configurations.configureEach { resolutionStrategy.eachDependency { raiseToFloor(this) } }
}
