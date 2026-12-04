package com.victormanuel.nozzlecast.core.network

import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class WebPushKeyPair(
    val privateKeyPkcs8Base64Url: String,
    val p256dhBase64Url: String,
    val authBase64Url: String,
)

/**
 * Pure-JVM RFC 8291 (Web Push Message Encryption) + RFC 8188 (`aes128gcm`) implementation for
 * end-to-end encrypted UnifiedPush notifications.
 */
object WebPushCrypto {
    private const val CURVE_NAME = "secp256r1"
    private const val P256_POINT_SIZE = 65
    private const val AUTH_SECRET_SIZE = 16
    private const val SALT_SIZE = 16
    private const val HEADER_PREFIX_SIZE = 16 + 4 + 1
    private const val GCM_TAG_BYTES = 16
    private const val RECORD_DELIMITER_MID: Byte = 0x01
    private const val RECORD_DELIMITER_FINAL: Byte = 0x02

    private val KEY_INFO_PREFIX = "WebPush: info\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val CEK_INFO = "Content-Encoding: aes128gcm\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val NONCE_INFO = "Content-Encoding: nonce\u0000".toByteArray(StandardCharsets.US_ASCII)

    private val urlEncoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()
    private val urlDecoder: Base64.Decoder = Base64.getUrlDecoder()
    private val secureRandom = SecureRandom()

    private val ecParameterSpec: ECParameterSpec by lazy {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(CURVE_NAME), secureRandom)
        (kpg.generateKeyPair().public as ECPublicKey).params
    }

    fun generateKeyPair(): WebPushKeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(CURVE_NAME), secureRandom)
        val kp = kpg.generateKeyPair()
        val pub = encodeUncompressedPoint(kp.public as ECPublicKey)
        val auth = ByteArray(AUTH_SECRET_SIZE).also { secureRandom.nextBytes(it) }
        return WebPushKeyPair(
            privateKeyPkcs8Base64Url = urlEncoder.encodeToString(kp.private.encoded),
            p256dhBase64Url = urlEncoder.encodeToString(pub),
            authBase64Url = urlEncoder.encodeToString(auth),
        )
    }

    fun keyPairFromRawPrivateKey(
        rawPrivateKeyBase64Url: String,
        p256dhBase64Url: String,
        authBase64Url: String,
    ): WebPushKeyPair {
        val rawPriv = urlDecoder.decode(rawPrivateKeyBase64Url)
        val s = BigInteger(1, rawPriv)
        val kf = KeyFactory.getInstance("EC")
        val priv = kf.generatePrivate(ECPrivateKeySpec(s, ecParameterSpec)) as ECPrivateKey
        return WebPushKeyPair(
            privateKeyPkcs8Base64Url = urlEncoder.encodeToString(priv.encoded),
            p256dhBase64Url = p256dhBase64Url,
            authBase64Url = authBase64Url,
        )
    }

    fun looksLikePlaintextJson(bytes: ByteArray): Boolean {
        for (b in bytes) {
            when (b.toInt().toChar()) {
                ' ', '\t', '\n', '\r' -> continue
                '{' -> return true
                else -> return false
            }
        }
        return false
    }

    fun encryptAes128Gcm(
        plaintext: ByteArray,
        recipientP256dhBase64Url: String,
        recipientAuthBase64Url: String,
        salt: ByteArray? = null,
        senderRawPrivateKeyBase64Url: String? = null,
        recordSize: Int = 4096,
    ): ByteArray {
        require(recordSize >= 18) { "recordSize must be >= 18" }
        val uaPubBytes = urlDecoder.decode(recipientP256dhBase64Url)
        val authBytes = urlDecoder.decode(recipientAuthBase64Url)
        require(uaPubBytes.size == P256_POINT_SIZE && uaPubBytes[0] == 0x04.toByte()) {
            "Invalid p256dh public key"
        }
        require(authBytes.size == AUTH_SECRET_SIZE) { "Invalid auth secret length" }

        val saltBytes = salt?.copyOf() ?: ByteArray(SALT_SIZE).also { secureRandom.nextBytes(it) }
        require(saltBytes.size == SALT_SIZE) { "Salt must be 16 bytes" }

        val (asPriv, asPubBytes) = if (senderRawPrivateKeyBase64Url != null) {
            val rawPriv = urlDecoder.decode(senderRawPrivateKeyBase64Url)
            val s = BigInteger(1, rawPriv)
            val kf = KeyFactory.getInstance("EC")
            val priv = kf.generatePrivate(ECPrivateKeySpec(s, ecParameterSpec))
            val point = multiplyGenerator(s)
            val pub = kf.generatePublic(ECPublicKeySpec(point, ecParameterSpec)) as ECPublicKey
            priv to encodeUncompressedPoint(pub)
        } else {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec(CURVE_NAME), secureRandom)
            val kp = kpg.generateKeyPair()
            kp.private to encodeUncompressedPoint(kp.public as ECPublicKey)
        }

        val uaPub = decodeUncompressedPoint(uaPubBytes)
        val ecdhSecret = computeEcdhSecret(asPriv, uaPub)
        val (cek, baseNonce) = deriveContentKeyAndNonce(
            ecdhSecret = ecdhSecret,
            authBytes = authBytes,
            uaPubBytes = uaPubBytes,
            asPubBytes = asPubBytes,
            saltBytes = saltBytes,
        )

        val header = ByteArray(HEADER_PREFIX_SIZE + P256_POINT_SIZE)
        System.arraycopy(saltBytes, 0, header, 0, SALT_SIZE)
        header[16] = ((recordSize ushr 24) and 0xFF).toByte()
        header[17] = ((recordSize ushr 16) and 0xFF).toByte()
        header[18] = ((recordSize ushr 8) and 0xFF).toByte()
        header[19] = (recordSize and 0xFF).toByte()
        header[20] = asPubBytes.size.toByte()
        System.arraycopy(asPubBytes, 0, header, 21, asPubBytes.size)

        val maxPlainChunk = recordSize - 1 - GCM_TAG_BYTES
        val chunks = mutableListOf(header)
        var offset = 0
        var seq = 0L
        do {
            val end = minOf(plaintext.size, offset + maxPlainChunk)
            val isLast = end >= plaintext.size
            val chunkLen = end - offset
            val padded = ByteArray(chunkLen + 1)
            System.arraycopy(plaintext, offset, padded, 0, chunkLen)
            padded[chunkLen] = if (isLast) RECORD_DELIMITER_FINAL else RECORD_DELIMITER_MID

            val iv = xorNonceSeq(baseNonce, seq)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, iv))
            chunks += cipher.doFinal(padded)

            offset = end
            seq++
        } while (offset < plaintext.size)

        val totalSize = chunks.sumOf { it.size }
        val result = ByteArray(totalSize)
        var cursor = 0
        for (part in chunks) {
            System.arraycopy(part, 0, result, cursor, part.size)
            cursor += part.size
        }
        return result
    }

    fun decryptAes128Gcm(ciphertext: ByteArray, keyPair: WebPushKeyPair): ByteArray {
        require(ciphertext.size > HEADER_PREFIX_SIZE) { "Ciphertext too short" }
        val saltBytes = ciphertext.copyOfRange(0, SALT_SIZE)
        val recordSize =
            ((ciphertext[16].toLong() and 0xFFL) shl 24) or
                ((ciphertext[17].toLong() and 0xFFL) shl 16) or
                ((ciphertext[18].toLong() and 0xFFL) shl 8) or
                (ciphertext[19].toLong() and 0xFFL)
        require(recordSize >= 18L) { "Invalid record size: $recordSize" }
        val keyIdLen = ciphertext[20].toInt() and 0xFF
        val headerLen = HEADER_PREFIX_SIZE + keyIdLen
        require(keyIdLen == P256_POINT_SIZE && ciphertext.size > headerLen + GCM_TAG_BYTES) {
            "Invalid RFC 8188 header"
        }

        val asPubBytes = ciphertext.copyOfRange(HEADER_PREFIX_SIZE, headerLen)
        val asPub = decodeUncompressedPoint(asPubBytes)

        val uaPubBytes = urlDecoder.decode(keyPair.p256dhBase64Url)
        val authBytes = urlDecoder.decode(keyPair.authBase64Url)
        require(uaPubBytes.size == P256_POINT_SIZE && uaPubBytes[0] == 0x04.toByte()) {
            "Invalid recipient p256dh"
        }
        require(authBytes.size == AUTH_SECRET_SIZE) { "Invalid recipient auth" }

        val privBytes = urlDecoder.decode(keyPair.privateKeyPkcs8Base64Url)
        val uaPriv = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(privBytes))
        val ecdhSecret = computeEcdhSecret(uaPriv, asPub)

        val (cek, baseNonce) = deriveContentKeyAndNonce(
            ecdhSecret = ecdhSecret,
            authBytes = authBytes,
            uaPubBytes = uaPubBytes,
            asPubBytes = asPubBytes,
            saltBytes = saltBytes,
        )

        val plainChunks = mutableListOf<ByteArray>()
        var pos = headerLen
        var seq = 0L
        var sawFinal = false
        while (pos < ciphertext.size) {
            val end = minOf(ciphertext.size.toLong(), pos.toLong() + recordSize).toInt()
            val recordLen = end - pos
            require(recordLen >= 1 + GCM_TAG_BYTES) { "Truncated aes128gcm record" }
            val record = ciphertext.copyOfRange(pos, end)
            val iv = xorNonceSeq(baseNonce, seq)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, iv))
            val padded = cipher.doFinal(record)

            var delimIdx = padded.size - 1
            while (delimIdx >= 0 && padded[delimIdx] == 0.toByte()) {
                delimIdx--
            }
            require(delimIdx >= 0) { "Missing record padding delimiter" }
            val delim = padded[delimIdx]
            val isLast = end >= ciphertext.size
            require((isLast && delim == RECORD_DELIMITER_FINAL) || (!isLast && delim == RECORD_DELIMITER_MID)) {
                "Unexpected record delimiter: $delim"
            }
            sawFinal = delim == RECORD_DELIMITER_FINAL
            plainChunks += padded.copyOfRange(0, delimIdx)
            pos = end
            seq++
        }

        require(sawFinal) { "Missing final record delimiter" }
        val total = plainChunks.sumOf { it.size }
        val out = ByteArray(total)
        var cursor = 0
        for (chunk in plainChunks) {
            System.arraycopy(chunk, 0, out, cursor, chunk.size)
            cursor += chunk.size
        }
        return out
    }

    private fun computeEcdhSecret(privateKey: PrivateKey, publicKey: ECPublicKey): ByteArray {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(privateKey)
        ka.doPhase(publicKey, true)
        return ka.generateSecret()
    }

    private fun deriveContentKeyAndNonce(
        ecdhSecret: ByteArray,
        authBytes: ByteArray,
        uaPubBytes: ByteArray,
        asPubBytes: ByteArray,
        saltBytes: ByteArray,
    ): Pair<ByteArray, ByteArray> {
        val keyInfo = ByteArray(KEY_INFO_PREFIX.size + uaPubBytes.size + asPubBytes.size)
        System.arraycopy(KEY_INFO_PREFIX, 0, keyInfo, 0, KEY_INFO_PREFIX.size)
        System.arraycopy(uaPubBytes, 0, keyInfo, KEY_INFO_PREFIX.size, uaPubBytes.size)
        System.arraycopy(asPubBytes, 0, keyInfo, KEY_INFO_PREFIX.size + uaPubBytes.size, asPubBytes.size)

        val prkKey = hkdfExtract(authBytes, ecdhSecret)
        val ikm = hkdfExpand(prkKey, keyInfo, 32)
        val prk = hkdfExtract(saltBytes, ikm)
        val cek = hkdfExpand(prk, CEK_INFO, 16)
        val nonce = hkdfExpand(prk, NONCE_INFO, 12)
        return cek to nonce
    }

    private fun hkdfExtract(salt: ByteArray, ikm: ByteArray): ByteArray {
        val key = if (salt.isEmpty()) ByteArray(32) else salt
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(ikm)
    }

    private fun hkdfExpand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArray(length)
        var prev = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.reset()
            mac.update(prev)
            mac.update(info)
            mac.update(counter.toByte())
            prev = mac.doFinal()
            val take = minOf(prev.size, length - offset)
            System.arraycopy(prev, 0, out, offset, take)
            offset += take
            counter++
        }
        return out
    }

    private fun xorNonceSeq(nonce: ByteArray, seq: Long): ByteArray {
        val out = nonce.copyOf()
        var n = seq
        var idx = out.size - 1
        while (idx >= 0 && n > 0L) {
            out[idx] = (out[idx].toInt() xor (n and 0xFFL).toInt()).toByte()
            n = n ushr 8
            idx--
        }
        return out
    }

    private fun encodeUncompressedPoint(pub: ECPublicKey): ByteArray {
        val x = toFixedUnsignedBytes(pub.w.affineX, 32)
        val y = toFixedUnsignedBytes(pub.w.affineY, 32)
        val out = ByteArray(P256_POINT_SIZE)
        out[0] = 0x04
        System.arraycopy(x, 0, out, 1, 32)
        System.arraycopy(y, 0, out, 33, 32)
        return out
    }

    private fun decodeUncompressedPoint(bytes: ByteArray): ECPublicKey {
        require(bytes.size == P256_POINT_SIZE && bytes[0] == 0x04.toByte()) {
            "Expected 65-byte uncompressed P-256 point"
        }
        val x = BigInteger(1, bytes.copyOfRange(1, 33))
        val y = BigInteger(1, bytes.copyOfRange(33, 65))
        return KeyFactory.getInstance("EC")
            .generatePublic(ECPublicKeySpec(ECPoint(x, y), ecParameterSpec)) as ECPublicKey
    }

    private fun toFixedUnsignedBytes(value: BigInteger, length: Int): ByteArray {
        val raw = value.toByteArray()
        val out = ByteArray(length)
        val srcPos = maxOf(0, raw.size - length)
        val copyLen = minOf(length, raw.size)
        val dstPos = length - copyLen
        System.arraycopy(raw, srcPos, out, dstPos, copyLen)
        return out
    }

    private fun multiplyGenerator(scalar: BigInteger): ECPoint {
        val curve = ecParameterSpec.curve
        val p = (curve.field as java.security.spec.ECFieldFp).p
        val a = curve.a
        var result: ECPoint = ECPoint.POINT_INFINITY
        var addend: ECPoint = ecParameterSpec.generator
        val bitLen = scalar.bitLength()
        for (i in 0 until bitLen) {
            if (scalar.testBit(i)) {
                result = ecAdd(result, addend, p, a)
            }
            addend = ecAdd(addend, addend, p, a)
        }
        return result
    }

    private fun ecAdd(p1: ECPoint, p2: ECPoint, p: BigInteger, a: BigInteger): ECPoint {
        if (p1 == ECPoint.POINT_INFINITY) return p2
        if (p2 == ECPoint.POINT_INFINITY) return p1
        if (p1.affineX == p2.affineX) {
            return if (p1.affineY != p2.affineY) ECPoint.POINT_INFINITY else ecDouble(p1, p, a)
        }
        val dx = p2.affineX.subtract(p1.affineX).mod(p)
        val dy = p2.affineY.subtract(p1.affineY).mod(p)
        val lambda = dy.multiply(dx.modInverse(p)).mod(p)
        val rx = lambda.multiply(lambda).subtract(p1.affineX).subtract(p2.affineX).mod(p)
        val ry = lambda.multiply(p1.affineX.subtract(rx)).subtract(p1.affineY).mod(p)
        return ECPoint(rx, ry)
    }

    private fun ecDouble(pt: ECPoint, p: BigInteger, a: BigInteger): ECPoint {
        if (pt == ECPoint.POINT_INFINITY || pt.affineY == BigInteger.ZERO) return ECPoint.POINT_INFINITY
        val three = BigInteger.valueOf(3)
        val two = BigInteger.valueOf(2)
        val num = three.multiply(pt.affineX.multiply(pt.affineX)).add(a).mod(p)
        val den = two.multiply(pt.affineY).mod(p)
        val lambda = num.multiply(den.modInverse(p)).mod(p)
        val rx = lambda.multiply(lambda).subtract(two.multiply(pt.affineX)).mod(p)
        val ry = lambda.multiply(pt.affineX.subtract(rx)).subtract(pt.affineY).mod(p)
        return ECPoint(rx, ry)
    }
}
