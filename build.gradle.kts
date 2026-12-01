// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.spotless)
}

// One format for every Kotlin file, enforced: `gradlew spotlessApply` fixes, `spotlessCheck`
// fails the build on drift. Rules live in .editorconfig; the why is in docs/CODE_STYLE.md.
// The same rules as .editorconfig (which the IDE reads), passed explicitly so the build and the
// IDE can never disagree.
val houseStyle = mapOf(
    "ktlint_code_style" to "android_studio",
    "ktlint_function_naming_ignore_when_annotated_with" to "Composable",
    "ktlint_standard_max-line-length" to "disabled",
    "ktlint_standard_comment-wrapping" to "disabled",
    "ktlint_standard_kdoc" to "disabled"
)

spotless {
    // LF everywhere, so a Windows checkout and the Linux CI agree (see .gitattributes).
    lineEndings = com.diffplug.spotless.LineEnding.UNIX
    kotlin {
        target("app/src/**/*.kt", "baselineprofile/src/**/*.kt")
        ktlint("1.8.0").editorConfigOverride(houseStyle)
    }
    kotlinGradle {
        target("*.gradle.kts", "app/*.gradle.kts", "baselineprofile/*.gradle.kts")
        ktlint("1.8.0").editorConfigOverride(houseStyle)
    }
}
