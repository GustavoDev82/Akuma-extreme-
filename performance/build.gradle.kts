import java.io.File

plugins {
  alias(libs.plugins.android.library)
}

val sdkRoot = System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME") ?: ""
val hasNativeToolchain =
  sdkRoot.isNotEmpty() &&
    File(sdkRoot, "ndk").let { it.exists() && (it.list()?.isNotEmpty() == true) } &&
    File(sdkRoot, "cmake").let { it.exists() && (it.list()?.isNotEmpty() == true) }

android {
  namespace = "com.example.performance"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    minSdk = 24
    consumerProguardFiles("consumer-rules.pro")

    if (hasNativeToolchain) {
      externalNativeBuild {
        cmake {
          cppFlags("-std=c++20", "-fvisibility=hidden", "-O2", "-fno-exceptions", "-fno-rtti")
          arguments("-DANDROID_STL=c++_static")
        }
      }
      ndk {
        abiFilters += listOf("arm64-v8a")
      }
    }
  }

  if (hasNativeToolchain) {
    externalNativeBuild {
      cmake {
        path = file("src/main/cpp/CMakeLists.txt")
        version = "3.22.1"
      }
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
}

dependencies {
  implementation(libs.androidx.core.ktx)
  testImplementation(libs.junit)
}
