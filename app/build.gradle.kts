import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

/**
 * 发布签名从 local.properties 读取（不进仓库）：
 * TRANSSYNC_STORE_FILE / TRANSSYNC_STORE_PASSWORD / TRANSSYNC_KEY_ALIAS / TRANSSYNC_KEY_PASSWORD
 * 没配时回落到 debug 签名，保证任何人 clone 下来都能直接 assembleRelease 出可安装包。
 */
val signingProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        runCatching { file.inputStream().use { stream -> load(stream) } }
    }
}
val releaseStoreFile = signingProps.getProperty("TRANSSYNC_STORE_FILE")?.let { rootProject.file(it) }
val hasReleaseSigning = releaseStoreFile?.exists() == true

android {
    namespace = "com.kuangru52.transsync"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kuangru52.TransSync"
        minSdk = 24
        targetSdk = 35
        versionCode = 501
        versionName = "5.01"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = signingProps.getProperty("TRANSSYNC_STORE_PASSWORD")
                keyAlias = signingProps.getProperty("TRANSSYNC_KEY_ALIAS")
                keyPassword = signingProps.getProperty("TRANSSYNC_KEY_PASSWORD")
            }
        }
    }

    applicationVariants.all {
        outputs.all {
            val outputImpl = this as? com.android.build.gradle.internal.api.BaseVariantOutputImpl
            if (buildType.name == "release") {
                outputImpl?.outputFileName = "TransSync-$versionName.apk"
            } else {
                outputImpl?.outputFileName = "TransSync-$versionName-${buildType.name}.apk"
            }
        }
    }

    buildTypes {
        release {
            // 开 R8 与资源压缩：release 包体积、反编译成本、启动时的解释执行开销都会明显下降。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    lint {
        // release 也跑 lint，并把 error 级别当失败；warning 仍然只报告不阻断，避免历史告警挡住发布。
        checkReleaseBuilds = true
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = false
    }

    testOptions {
        unitTests {
            // 客户端拦截器里会打 android.util.Log，JVM 单测里返回默认值即可，
            // 否则网络层契约测试会直接抛 "not mocked"。
            isReturnDefaultValues = true
        }
    }

    buildFeatures {
        viewBinding = true
        compose = true
        buildConfig = true
    }


    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.cardview)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.runtime.livedata)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.gson)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
