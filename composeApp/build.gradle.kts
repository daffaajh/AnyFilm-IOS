plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    jvmToolchain(17)
    jvm("desktop")

    // Kotlin/Native iOS targets can only be built on a macOS host.
    // On Windows the project still configures for the desktop target,
    // and GitHub Actions (macos runner) builds the iOS framework.
    // iosX64 (Intel simulator) is not supported by Compose Multiplatform 1.13+.
    val hostIsMac = System.getProperty("os.name").startsWith("Mac")
    if (hostIsMac) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
            iosTarget.binaries.framework {
                baseName = "ComposeApp"
                isStatic = true
            }
            // Ktor engine per iOS target (avoids depending on the intermediate iosMain source set).
            iosTarget.compilations.getByName("main").defaultSourceSet.dependencies {
                implementation(libs.ktor.client.darwin)
            }
        }
    }

    sourceSets {
        val desktopMain by getting

        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.client.websockets)
            implementation(libs.ktor.serialization.kotlinx.json)
        }
        desktopMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.ktor.client.cio)
        }
        val desktopTest by getting
        desktopTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.anyfilm.app.MainKt"
    }
}
