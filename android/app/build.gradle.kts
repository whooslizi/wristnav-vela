import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipInputStream

plugins {
    id("com.android.application")
}

// Xiaomi ships its wearable SDK only inside this demo zip, with no license, so we fetch it instead of committing it.
val xmsAar = file("libs/xms-wearable-lib_1.4_release.aar")
val xmsSha256 = "9c40fd1c5409bb948523d503af71e2978ae522c35636afe7d64f474c0f6bc195"
fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
if (!xmsAar.exists() || sha256(xmsAar.readBytes()) != xmsSha256) {
    val url = "https://cdn.cnbj3-fusion.fds.api.mi-img.com/quickapp-vela/interconnect_dev_test_demo.zip"
    val bytes = ZipInputStream(URI(url).toURL().openStream()).use { zip ->
        generateSequence { zip.nextEntry }.first { it.name.endsWith("libs/" + xmsAar.name) }
        zip.readBytes()
    }
    check(sha256(bytes) == xmsSha256) { "Xiaomi SDK checksum mismatch: ${sha256(bytes)}" }
    xmsAar.parentFile.mkdirs()
    xmsAar.writeBytes(bytes)
}

// The band .rpk must be signed with this same key, so debug and release share it when it's provided.
val keystorePath: String? = System.getenv("WRISTNAV_KEYSTORE")

android {
    namespace = "dev.whooslizi.wristnav"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.whooslizi.wristnav"
        minSdk = 26
        targetSdk = 36
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (findProperty("versionName") as String?) ?: "1.0.0"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("shared") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("WRISTNAV_STORE_PASSWORD")
                keyAlias = System.getenv("WRISTNAV_KEY_ALIAS")
                keyPassword = System.getenv("WRISTNAV_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (keystorePath != null) signingConfig = signingConfigs.getByName("shared")
        }
        release {
            isMinifyEnabled = false
            if (keystorePath != null) signingConfig = signingConfigs.getByName("shared")
        }
    }
}

dependencies {
    implementation(files(xmsAar))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
