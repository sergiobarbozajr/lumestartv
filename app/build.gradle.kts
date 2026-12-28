plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Chave própria do LumeStarTV: a TV só aceita atualizações assinadas com ela.
// O arquivo e as senhas NUNCA ficam no repositório — vêm de segredos do GitHub
// na hora de compilar (STORE_FILE, STORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD).
// Para compilar no PC, aponte STORE_FILE para a sua lumestar.keystore local.
val keystorePath: String? = System.getenv("STORE_FILE")
val temAssinatura = keystorePath != null && file(keystorePath).exists()

android {
    namespace = "com.lumestar.tv"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.lumestar.tv"
        minSdk = 22 // Android 5.1 (Fire TV Stick 2); o 5.0 deixou de receber atualização na Fase 1
        targetSdk = 34
        versionCode = 168
        versionName = "0.16.8"
        // chave padrão do TMDB: vem do segredo TMDB_KEY do GitHub na hora de compilar (nunca fica no código)
        // APK do teste automático no emulador: conta já liberada (pula o login)
        buildConfigField("boolean", "TESTE", if (project.hasProperty("teste")) "true" else "false")
        buildConfigField("String", "TMDB_KEY", "\"" + (System.getenv("TMDB_KEY") ?: "").filter { it.isLetterOrDigit() } + "\"")
        buildConfigField("String", "TMDB_KEY2", "\"" + (System.getenv("TMDB_KEY_2") ?: "").filter { it.isLetterOrDigit() } + "\"")
        // endereço nativo do painel (SERVIDOR_PADRAO no GitHub, ex.: meusite.com:8080); vazio = o app pede na tela oculta até alguém configurar
        buildConfigField("String", "SERVIDOR_PADRAO", "\"" + (System.getenv("SERVIDOR_PADRAO") ?: "").replace("\"", "") + "\"")
        // painel de contas e serviço de erros na nuvem (Cloudflare): o CI lê o endereço na conta da Cloudflare e põe aqui na hora de compilar.
        // Assim o app acha o painel de qualquer rede, sem depender do arquivo do GitHub (repositório privado).
        buildConfigField("String", "PAINEL_NUVEM", "\"" + (System.getenv("PAINEL_NUVEM") ?: "").filter { it.isLetterOrDigit() || it in ":/.-_" } + "\"")
        buildConfigField("String", "ERROS_URL", "\"" + (System.getenv("ERROS_URL") ?: "").filter { it.isLetterOrDigit() || it in ":/.-_" } + "\"")
    }

    // Dois níveis, mesmo pacote (com.lumestar.tv): a atualização passa de um para o outro sem reinstalar e sem perder nada.
    // O painel escolhe pelo que o aparelho consegue (Capacidades): Android 8+ e 64 bits = full; o resto = lite.
    // A versão de teste no emulador (-Pteste) leva também x86_64, porque o emulador não roda as instruções ARM do FFmpeg.
    val abiTeste = if (project.hasProperty("teste")) listOf("x86_64") else emptyList()
    flavorDimensions += "nivel"
    productFlavors {
        create("lite") {
            dimension = "nivel"
            // 32 e 64 bits: sem limite de tamanho; aparelho de 64 bits abaixo do Android 8 roda o nativo de 64 bits
            ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") + abiTeste }
            versionNameSuffix = "-lite"
            buildConfigField("boolean", "TIER_FULL", "false")
        }
        create("full") {
            dimension = "nivel"
            minSdk = 26
            ndk { abiFilters += listOf("arm64-v8a") + abiTeste }
            versionNameSuffix = "-full"
            buildConfigField("boolean", "TIER_FULL", "true")
        }
    }

    signingConfigs {
        if (temAssinatura) {
            create("lumestar") {
                storeFile = file(keystorePath!!)
                storePassword = System.getenv("STORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (temAssinatura) signingConfig = signingConfigs.getByName("lumestar")
        }
        debug {
            // O debug pode rodar sem a chave (testes locais); se houver, usa.
            if (temAssinatura) signingConfig = signingConfigs.getByName("lumestar")
        }
    }
    compileOptions {
        // APIs do Java 8 (Map.putIfAbsent, removeIf...) em aparelhos com Android < 7
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    // Lista toda chamada a recurso que não existe no minSdk (ex.: Android 5.1 do Fire TV Stick 2)
    lint {
        checkOnly.add("NewApi")
        abortOnError = false
        textReport = true
        textOutput = file("build/lint-newapi.txt")
    }
    packaging {
        resources.excludes.add("META-INF/*")
    }
    // TelasTest: abre o app de verdade no computador (Robolectric), navega com o controle e fotografa cada aba
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { t ->
                t.maxHeapSize = "3g"
                // com o app real (-Pteste) cada classe roda num processo próprio: o Compose guarda o relógio da 1ª abertura e a classe seguinte via o app "sair" da tela
                if (project.hasProperty("teste")) t.setForkEvery(1)
                listOf("telas", "temas", "saida", "modo").forEach { k -> project.findProperty("lume.$k")?.let { v -> t.systemProperty("lume.$k", v) } }
            }
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.json:json:20240303")   // org.json de verdade nos testes (o do Android é só um esboço)
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-text")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")

    // conversor nativo: FFmpegKit 6.0 compilado por nós (LGPL, MediaCodec), baixado da release ffmpeg-kit-lume-6.0-1 pelo CI
    implementation(files("libs/ffmpeg-kit-lume.aar"))
    implementation("com.arthenica:smart-exception-java:0.2.1")
    // QR Code do "Controle pelo celular" (só a parte que gera o código, sem câmera)
    implementation("com.google.zxing:core:3.5.3")
    // capas e logos
    implementation("io.coil-kt:coil-compose:2.6.0")
    // reprodutor (HLS, DASH, RTSP e vídeo comum)
    val media3 = "1.3.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-exoplayer-rtsp:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("androidx.media3:media3-datasource-rtmp:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    implementation("androidx.media3:media3-transformer:$media3")   // Baixar em 4K: amplia no chip
    implementation("androidx.media3:media3-session:$media3")
}

// A versão publicada PRECISA ser assinada (a TV só aceita atualização com a chave certa).
// Sem os segredos, gerar o release falha de propósito — mas só na hora de gerar o APK,
// para não travar o debug nem as verificações.
tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }.configureEach {
    doFirst {
        if (!temAssinatura) throw GradleException(
            "Build de release sem chave de assinatura. Defina os segredos " +
            "STORE_FILE, STORE_PASSWORD, KEY_ALIAS e KEY_PASSWORD."
        )
    }
}
