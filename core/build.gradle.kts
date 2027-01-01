plugins { id("org.jetbrains.kotlin.jvm") }

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies { testImplementation("junit:junit:4.13.2") }

// A sample for scripts/check-split-page.mjs.
tasks.test {
    val sample = layout.buildDirectory.file("split-sample.txt")
    outputs.file(sample)
    systemProperty("wally.sample", sample.get().asFile.path)
}
