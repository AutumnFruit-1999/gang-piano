import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.paparazzi)
    id("com.google.dagger.hilt.android")
    jacoco
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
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
        versionCode = 2
        versionName = "2.0.0"

        val localProps =
            run {
                val f = rootProject.file("local.properties")
                if (f.exists()) {
                    Properties().also { p -> f.reader().use { p.load(it) } }
                } else {
                    Properties()
                }
            }
        buildConfigField("String", "SENTRY_DSN", "\"${localProps.getProperty("sentry.dsn", "")}\"")
        buildConfigField("String", "DEFAULT_SERVER_URL", "\"${localProps.getProperty("server.url", "")}\"")

        externalNativeBuild {
            cmake {
                arguments("-DANDROID_STL=c++_shared")
            }
        }
    }

    buildTypes {
        debug {
            // 让 testDebugUnitTest 产出 jacoco 执行数据，domainCoverage 任务要用
            enableUnitTestCoverage = true
        }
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
        prefab = true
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

// Paparazzi changes Android platform detection inside the test JVM. Use OkHttp's
// JVM artifact so network tests do not try to load Android's Conscrypt classes.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("com.squareup.okhttp3:okhttp-android"))
            .using(module("com.squareup.okhttp3:okhttp-jvm:5.5.1"))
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
    implementation(libs.sentry.android)
    implementation(libs.oboe)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.androidx.navigation.compose)
    ksp(libs.hilt.compiler)

    implementation(libs.coil3.compose)

    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.okhttp.mockwebserver)
}

/**
 * domain 层覆盖率报告。
 *
 * 只统计 com/gang/piano/domain 包：domain 是纯 Kotlin、零 Android 依赖，
 * 目标是 100%。ui / data 层的覆盖率等 B4 之后再说。
 */
tasks.register<JacocoReport>("domainCoverage") {
    group = "verification"
    description = "domain 包的 JaCoCo 覆盖率报告"
    dependsOn("testDebugUnitTest")

    reports {
        xml.required.set(true)
        html.required.set(true)
    }

    // Kotlin 产物在 built_in_kotlinc 下，Java 产物在 javac 下，两处都要扫
    val classDirs =
        listOf(
            layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"),
            layout.buildDirectory.dir("intermediates/javac/debug/classes"),
        )
    classDirectories.setFrom(
        classDirs.map { dir ->
            fileTree(dir) { include("com/gang/piano/domain/**") }
        },
    )
    sourceDirectories.setFrom(files("src/main/java"))
    executionData.setFrom(
        fileTree(layout.buildDirectory) {
            include("outputs/unit_test_code_coverage/**/*.exec")
            include("jacoco/**/*.exec")
        },
    )
}
