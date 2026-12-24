import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Ícones gerados a partir de icon/icon.b64 (imagem enviada pelo usuário,
// recortada e redimensionada nos tamanhos mipmap). O conector GitHub só
// sobe texto, por isso os PNGs viajam em base64 e são decodificados aqui,
// na configuração do projeto, direto para src/main/res.
val iconBundle = rootProject.file("icon/icon.b64")
if (iconBundle.exists()) {
    iconBundle.readLines().filter { it.isNotBlank() }.forEach { linha ->
        val partes = linha.split(" ", limit = 2)
        val destino = file("src/main/res/${partes[0]}")
        destino.parentFile.mkdirs()
        destino.writeBytes(Base64.getDecoder().decode(partes[1]))
    }
}

android {
    namespace = "com.miqueias.ebtt"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.miqueias.ebtt"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.2.0"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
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
