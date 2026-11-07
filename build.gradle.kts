// All Kotlin and Android plugins are declared once here (apply false) so :core and :app share
// one plugin classloader. The Kotlin Android plugin must see the Android Gradle Plugin's classes,
// so AGP has to live in the same (root) classloader. google-services stays in :app only.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
