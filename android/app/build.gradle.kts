plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.paparazzi)
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    // 存量违规由 baseline 冻结，后续批次逐个清掉；新增违规会直接让 CI 失败
    baseline = file("$rootDir/config/detekt/baseline.xml")
    source.setFrom(files("src/main/java", "src/test/java"))
}

// 质量网跑 detektMain / detektTest（带类型解析），不要跑裸 detekt：
// 后者没有 classpath，UnsafeCallOnNullableType、LongParameterList、
// InjectDispatcher、VarCouldBeVal 等需要类型解析的规则会静默跳过，
// 报告全绿但其实什么都没查。

android {
    namespace = "com.gang.piano"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.gang.piano"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // PianoApplication 靠 BuildConfig.DEBUG 决定是否种 Timber DebugTree
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    ndkVersion = "28.2.13676358"

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Paparazzi 靠 layoutlib 渲染，需要真实 Android 资源而非空壳
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.bundles.compose)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(libs.bundles.media3)
    implementation(libs.bundles.room)
    ksp(libs.androidx.room.compiler)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.timber)

    // Coil 2 仍在用；B5 迁移到 Coil 3（libs.coil3.compose），届时删除这一行
    implementation("io.coil-kt:coil-compose:2.7.0")

    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    // 本地单测里 android.jar 的 org.json 是空壳，补真实实现才能解析 pack.json
    testImplementation(libs.org.json)
}
