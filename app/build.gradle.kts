import java.io.File
import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.meowlish.stickerkeyboard"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.meowlish.stickerkeyboard"
        minSdk = 24
        targetSdk = 34
        versionCode = 16
        versionName = "3.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
    }

    // File .b64 chỉ là nguồn để giải mã lúc build, không đóng gói vào APK
    // (kẻo APK phình thêm ~7MB file .b64 cũ/mới).
    androidResources {
        ignoreAssetsPattern = "*.b64"
    }

    sourceSets {
        getByName("main") {
            // Sticker giải mã từ base64 (xem task decodeBundledStickers).
            assets.srcDir("build/generated/stickerAssets")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // Tải ảnh thumbnail KLIPY
    implementation("com.github.bumptech.glide:glide:4.16.0")
    // Tách nền chủ thể kiểu iMessage (cần Google Play Services trên máy).
    // Subject segmentation chỉ có bản unbundled qua Play Services, KHÔNG có
    // artifact com.google.mlkit:subject-segmentation (bản đó không tồn tại).
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    // Dịch trên máy (ML Kit Translate, không API key): gói ngôn
    // ngữ tải lần đầu khi user bấm Dịch, sau đó dịch offline.
    implementation("com.google.mlkit:translate:17.0.3")
}

// Sticker có sẵn được lưu dạng base64 trong repo vì snapshot push GitHub
// không nhận file nhị phân. Task này giải mã ra WebP trước khi build,
// thành assets/stickers/*.webp (nguồn duy nhất — đừng để file thật ở
// src/main/assets/stickers/ kẻo trùng asset lúc merge).
val decodeBundledStickers by tasks.registering {
    val srcDir = layout.projectDirectory.dir("src/main/assets/stickers-b64")
    val outDir = layout.buildDirectory.dir("generated/stickerAssets/stickers")
    val previewSrcDir =
        layout.projectDirectory.dir("src/main/assets/pack-previews-b64")
    val previewOutDir =
        layout.buildDirectory.dir("generated/stickerAssets/pack-previews")
    inputs.dir(srcDir)
    inputs.dir(previewSrcDir)
    outputs.dir(outDir)
    outputs.dir(previewOutDir)
    doLast {
        val src = srcDir.asFile
        // Allowlist cứng: CHỈ giải mã pack30_<biểu cảm>_*.webp.b64
        // (bộ v3.0 phân loại theo biểu cảm, 384px). Snapshot push
        // không xóa file trên remote nên remote vẫn còn pack28_*
        // (255 sticker v2.8) + meo_*/pack_* cũ; tiền tố pack30_
        // riêng của v3.0 khiến mọi file cũ sót đó không khớp
        // allowlist, tuyệt đối không bị giải mã quay lại APK.
        val files = src.listFiles()?.filter {
            it.name.startsWith("pack30_") &&
                it.name.endsWith(".webp.b64")
        } ?: emptyList()
        require(files.isNotEmpty()) {
            "Không tìm thấy sticker base64 ở ${src.path}"
        }
        // Xóa outputs cũ trước khi ghi: file generated sót từ lần build
        // trước (vd sticker đã loại) không được lọt vào APK.
        val out = outDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        files.forEach { f ->
            // Trong script Kotlin DSL, `java` là tên extension của plugin Java
            // nên không viết java.util/java.io trực tiếp được — dùng import ở đầu file.
            // File .b64 được tạo ra có xuống dòng sau mỗi 76 ký tự nên phải dùng
            // MimeDecoder (bỏ qua ký tự xuống dòng) thay vì decoder chuẩn.
            val bytes = Base64.getMimeDecoder().decode(f.readText().trim())
            File(out, f.name.removeSuffix(".b64")).writeBytes(bytes)
        }
        // Ảnh xem trước bộ sticker tải thêm (v3.0 bổ sung): chỉ
        // prev_<bộ>_<n>.webp.b64 ở assets/pack-previews-b64 giải
        // mã thành assets/pack-previews/*.webp để danh sách bộ
        // hiện xem trước thật ngay cả khi chưa tải bộ/chưa có mạng.
        val previewSrc = layout.projectDirectory
            .dir("src/main/assets/pack-previews-b64").asFile
        val previewOut = File(out.parentFile, "pack-previews")
        previewOut.deleteRecursively()
        previewOut.mkdirs()
        val previews = previewSrc.listFiles()?.filter {
            it.name.startsWith("prev_") &&
                it.name.endsWith(".webp.b64")
        } ?: emptyList()
        previews.forEach { f ->
            val bytes = Base64.getMimeDecoder().decode(f.readText().trim())
            File(previewOut, f.name.removeSuffix(".b64"))
                .writeBytes(bytes)
        }
    }
}

tasks.named("preBuild") { dependsOn(decodeBundledStickers) }
