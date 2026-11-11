plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "Yu.code.toolbox"
    compileSdk = 36

    defaultConfig {
        applicationId = "Yu.code.toolbox"
        minSdk = 30
        targetSdk = 36
        versionCode = 125
        versionName = "1.4.1"

        val apiBaseUrl = (project.findProperty("TOOLBOX_API_BASE_URL") as String?)
            ?: "https://muyuns.top/toolbox/api/v1"
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.jvmArgs("--add-opens=java.base/java.net=ALL-UNNAMED") }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    
    lint {
        disable += "AppLinkUrlError"
    }
}

dependencies {

    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.constraintlayout)
    implementation(libs.lifecycle.livedata.ktx)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.navigation.fragment)
    implementation(libs.navigation.ui)
    implementation(libs.gson)
    implementation(libs.recyclerview)
    implementation(libs.fragment)
    implementation(libs.android.image.cropper)
    
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}

// HttpURLConnection rejects PATCH; CloudApiClient sets the method by
// reflection, which needs java.net opened to the unit-test JVM.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    jvmArgs("--add-opens=java.base/java.net=ALL-UNNAMED")
}
