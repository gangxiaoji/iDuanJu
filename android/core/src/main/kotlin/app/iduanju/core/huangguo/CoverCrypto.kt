package app.iduanju.core.huangguo

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 黄果 cover obfuscation (iOS CoverCrypto): AI CDN = whole body AES-128-CBC no padding; legacy CDN = first 100 bytes XOR. Public site constants. */
object CoverCrypto {
    enum class Kind { plain, aiAES, legacyXOR }
    private val aiKey = "f5d965df75336270".toByteArray()   // AI site crypto-worker.js media_key
    private val aiIV = "97b60394abc2fbe1".toByteArray()    // media_iv
    private val xorKey = "2019ysapp7527".toByteArray()     // legacy frontend imgKey

    fun kind(url: String): Kind {
        val l = url.lowercase()
        if (l.contains("pic.drleao.cn") || l.contains("drleao.") || l.contains("qnlycc.") || l.contains("gwvoos.") || l.contains("hfdqcn.")
            || (l.contains("//pic.") && l.contains("/upload_01/"))) return Kind.aiAES
        if (l.contains("lkkwip.cn") || (l.contains("/cf") && l.contains("/image/"))) return Kind.legacyXOR
        if (url.startsWith("cf") || url.startsWith("hc")) return Kind.legacyXOR
        return Kind.plain
    }

    /** True when bytes start with a known image signature (JPEG/PNG/GIF/WebP/AVIF/HEIF). */
    fun looksLikeImage(data: ByteArray): Boolean {
        if (data.size >= 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() && data[2] == 0xFF.toByte()) return true
        if (data.size >= 8 && data[0] == 0x89.toByte() && data[1] == 0x50.toByte() && data[2] == 0x4E.toByte() && data[3] == 0x47.toByte()) return true
        if (data.size >= 6 && data[0] == 'G'.code.toByte() && data[1] == 'I'.code.toByte() && data[2] == 'F'.code.toByte()) return true
        if (data.size >= 12 && data[0] == 'R'.code.toByte() && data[1] == 'I'.code.toByte() && data[2] == 'F'.code.toByte() && data[3] == 'F'.code.toByte()) {
            if (String(data.copyOfRange(8, 12), Charsets.US_ASCII) == "WEBP") return true
        }
        if (data.size >= 12 && data[4] == 'f'.code.toByte() && data[5] == 't'.code.toByte() && data[6] == 'y'.code.toByte() && data[7] == 'p'.code.toByte()) {
            val brand = String(data.copyOfRange(8, 12), Charsets.US_ASCII)
            if (brand == "avif" || brand == "avis" || brand == "heic" || brand == "heix" || brand == "mif1" || brand == "msf1") return true
        }
        return false
    }

    /**
     * Resolve fetched cover bytes: plain images pass through; otherwise decrypt per [kind]
     * when that yields a recognisable image. Throws when an encrypted body cannot be decoded
     * as an image (wrong declared transform handled by callers falling back to this).
     */
    fun resolveCoverBytes(data: ByteArray, kind: Kind): ByteArray {
        if (looksLikeImage(data)) return data
        if (kind == Kind.plain) return data
        val d = decrypt(data, kind)
        if (looksLikeImage(d)) return d
        // Encrypted body that still is not an image: return decrypted bytes so the image
        // decoder fails visibly instead of feeding ciphertext as if it were a picture.
        return d
    }

    fun decrypt(data: ByteArray, kind: Kind): ByteArray = when (kind) {
        Kind.plain -> data
        Kind.aiAES -> {
            require(data.size >= 16 && data.size % 16 == 0) { "AI cover length" }
            Cipher.getInstance("AES/CBC/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(aiKey, "AES"), IvParameterSpec(aiIV)) }.doFinal(data)
        }
        Kind.legacyXOR -> data.copyOf().also { b -> for (i in 0 until minOf(100, b.size)) b[i] = (b[i].toInt() xor xorKey[i % xorKey.size].toInt()).toByte() }
    }
}
