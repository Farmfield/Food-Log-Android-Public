plugins { id("com.android.application") }

android {
    namespace = "se.farmfield.foodlog"
    compileSdk = 35
    defaultConfig {
        applicationId = "se.farmfield.foodlog.public"
        minSdk = 34
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }
    signingConfigs {
        // Distributed releases are signed with a persistent repository keystore supplied by CI secrets.
        val releaseKeystore = System.getenv("FOODLOG_KEYSTORE_PATH")
        if (!releaseKeystore.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("FOODLOG_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FOODLOG_KEY_ALIAS")
                keyPassword = System.getenv("FOODLOG_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    buildFeatures { buildConfig = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric fetches its Android runtime jar itself; the Google-hosted Maven Central
            // mirror is less prone to rate limiting on shared CI runners than repo1.maven.org.
            it.systemProperty("robolectric.dependency.repo.id", "google-maven-central")
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation("androidx.core:core:1.15.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("com.nimbusds:nimbus-jose-jwt:9.40")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("org.robolectric:robolectric:4.16.1")
}

android.sourceSets.getByName("main").java.srcDir(rootProject.file("android-ui-shared"))
