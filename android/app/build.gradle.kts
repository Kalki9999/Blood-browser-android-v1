plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}
android {
    namespace = "com.blood.browser"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "dev.blood.browser"
        minSdk = 28
        ndk { abiFilters += "arm64-v8a" }
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
    }
    sourceSets["main"].res.srcDir("../res")
    packaging { jniLibs.keepDebugSymbols += "**/*.so" }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.webkit:webkit:1.13.0")
}

val notices = tasks.register<Sync>("copyNotices") {
    from("../..") {
        include("LICENSE", "THIRD-PARTY.md", "UNICODE-LICENSE.txt", "packaging/blood-notices.md",
                "pkg/webcrypto/LICENSE", "pkg/fonts/OFL.txt")
    }
    into(layout.buildDirectory.dir("generated/assets/licenses"))
}
android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/assets"))
tasks.named("preBuild").configure { dependsOn(notices) }
tasks.matching { it.name.endsWith("JniLibFolders") }.configureEach {
    doFirst {
        for (library in listOf("blood_browser", "dock")) {
            check(file("src/main/jniLibs/arm64-v8a/lib$library.so").isFile) {
                "Run build/android_ndk.sh first"
            }
        }
    }
}
