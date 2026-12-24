import com.android.build.gradle.BaseExtension
import com.lagradost.cloudstream3.gradle.CloudstreamExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

buildscript {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
    dependencies {
        classpath("com.android.tools.build:gradle:7.4.2")
        // Cloudstream gradle plugin (الإصدار الصحيح)
        classpath("com.github.recloudstream:gradle:-SNAPSHOT")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.1.0")
    }
}

allprojects {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

fun Project.cloudstream(block: CloudstreamExtension.() -> Unit) =
    extensions.configure(CloudstreamExtension::class.java, block)

fun Project.android(block: BaseExtension.() -> Unit) =
    extensions.configure(BaseExtension::class.java, block)

subprojects {
    apply(plugin = "com.android.library")
    apply(plugin = "kotlin-android")
    apply(plugin = "com.lagradost.cloudstream3.gradle")

    cloudstream {
        repository = "https://github.com/montaderfaiq29-lab/TestPlugins"
    }

    android {
        compileSdkVersion(33)
        defaultConfig {
            minSdk = 21
            targetSdk = 33
        }
        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_11
            targetCompatibility = JavaVersion.VERSION_11
        }
    }

    tasks.withType<KotlinJvmCompile> {
        kotlinOptions {
            jvmTarget = "11"
            freeCompilerArgs += listOf(
                "-Xno-call-assertions",
                "-Xno-param-assertions",
                "-Xno-receiver-assertions"
            )
        }
    }

    dependencies {
        "compileOnly"("com.lagradost:cloudstream3:pre-release")
        "compileOnly"("org.jspecify:jspecify:1.0.0")
        "implementation"("org.jetbrains.kotlin:kotlin-stdlib:2.1.0")
        "implementation"("com.github.Blatzar:NiceHttp:0.3.4")
        "implementation"("org.jsoup:jsoup:1.17.2")
        "implementation"("com.fasterxml.jackson.module:jackson-module-kotlin:2.15.2")
    }
}

tasks.register<Delete>("clean") {
    delete(rootProject.buildDir)
}
