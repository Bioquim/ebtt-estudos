plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Ícones gerados a partir de icon/icon.b64 (imagem enviada pelo usuário,
// recortada e redimensionada). O conector GitHub só sobe texto, por isso
// os PNGs viajam em base64 e são decodificados aqui, antes do build.
val gerarIcones = tasks.register("gerarIcones") {
    val bundle = rootProject.file("icon/icon.b64")
    val outDir = layout.buildDirectory.dir("generated/icones-res")
    inputs.file(bundle)
    outputs.dir(outDir)
    doLast {
        bundle.readLines().filter { it.isNotBlank() }.forEach { linha ->
            val partes = linha.split(" ", limit = 2)
            val destino = outDir.get().file(partes[0]).asFile
            destino.parentFile.mkdirs()
            destino.writeBytes(java.util.Base64.getDecoder().decode(partes[1]))
        }
    }
}

android {
    namespace = "com.miqueias.ebtt"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.miqueias.ebtt"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    sourceSets {
        getByName("main") {
            res.srcDir(layout.buildDirectory.dir("generated/icones-res"))
        }
    }
}
tasks.named("preBuild") { dependsOn(gerarIcones) }
tasks.configureEach {
    if (name.contains("Resources") || name.startsWith("compile") || name.startsWith("process")) {
        dependsOn(gerarIcones)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3:1.3.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.0")
}
