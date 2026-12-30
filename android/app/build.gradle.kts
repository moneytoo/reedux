import com.android.build.api.variant.BuildConfigField
import java.time.LocalDate

plugins {
    alias(libs.plugins.android.application)
}

abstract class BuildDate : ValueSource<String, ValueSourceParameters.None> {
    override fun obtain(): String = LocalDate.now().toString()
}

val buildDate = providers.of(BuildDate::class) {}

android {
    namespace = "app.reedux"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.reedux"
        minSdk = 34
        targetSdk = 37
        versionCode = 10
        versionName = "0.$versionCode"
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    onVariants { variant ->
        variant.buildConfigFields?.put("BUILD_DATE", buildDate.map { BuildConfigField("String", "\"$it\"", null) })
    }
}
