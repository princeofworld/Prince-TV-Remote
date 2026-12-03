plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")\n    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.princeofworld.tvremote"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.princeofworld.tvremote"
        minSdk = 26
        targetSdk = 32
        versionCode = 1
        versionName = "1.0.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }\n    buildFeatures { compose = true }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/versions/**",
                "META-INF/OSGI-INF/**",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES"
            )
        }
    }
}
dependencies {\n    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")\n    implementation(composeBom)\n    implementation("androidx.activity:activity-compose:1.10.0")\n    implementation("androidx.compose.ui:ui")\n    implementation("androidx.compose.ui:ui-graphics")\n    implementation("androidx.compose.ui:ui-tooling-preview")\n    implementation("androidx.compose.material3:material3")\n    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.78.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
