plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    // 如果 Kotlin 版本 >= 2.0，使用下面这行替代上面的 kotlin.android
    // id("org.jetbrains.kotlin.plugin.compose") version "2.0.0"
}

android {
    namespace = "com.customerarchive.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.customerarchive.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    // 如果 Kotlin 版本 < 2.0，保留这个 composeOptions 块
    // 如果 Kotlin 版本 >= 2.0 并使用 Compose Compiler Gradle 插件，则删除此块
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.activity:activity-compose:1.9.2")

    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("io.coil-kt:coil-compose:2.6.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
