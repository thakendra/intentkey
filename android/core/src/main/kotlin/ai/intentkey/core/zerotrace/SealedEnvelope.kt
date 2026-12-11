package ai.intentkey.core.zerotrace

import kotlinx.serialization.Serializable
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Wire form of a sealed Zero-Trace request. */
@Serializable
data class SealedRequest(val v: Int = 1, val keyId: String, val epk: String, val iv: String, val ct: String)

@Serializable
data class SealedResponse(val iv: String, val ct: String)

/**
 * Zero-Trace sealing ("IKSEAL1"): the request body is encrypted to the IntentKey server's P-256
 * key on top of TLS, so proxies, load balancers and request logs in between never see the text.
 *
 * ECDH(ephemeral, server) → HKDF-SHA256(salt = ephemeral public key, info = "intentkey-zero-trace-v1",
 * 64 bytes) → request key ‖ response key → AES-256-GCM with fixed associated data per direction.
 * A new ephemeral key per request means one leaked request key reveals nothing else.
 */
class SealedEnvelope private constructor(
    private val requestKey: ByteArray,
    private val responseKey: ByteArray,
    val ephemeralPublic: ByteArray,
    private val random: SecureRandom,
) {

    fun sealRequest(keyId: String, plaintext: ByteArray, iv: ByteArray = randomIv()): SealedRequest {
        val ct = aes(Cipher.ENCRYPT_MODE, requestKey, iv, REQUEST_AAD, plaintext)
        return SealedRequest(keyId = keyId, epk = b64(ephemeralPublic), iv = b64(iv), ct = b64(ct))
    }

    fun openResponse(response: SealedResponse): ByteArray =
        aes(Cipher.DECRYPT_MODE, responseKey, unb64(response.iv), RESPONSE_AAD, unb64(response.ct))

    private fun randomIv() = ByteArray(12).also(random::nextBytes)

    companion object {
        private const val INFO = "intentkey-zero-trace-v1"
        private val REQUEST_AAD = "intentkey-zt-req".toByteArray()
        private val RESPONSE_AAD = "intentkey-zt-res".toByteArray()

        /** Creates an envelope for one request to the server key published in the service config. */
        fun create(serverPublicKey: String, random: SecureRandom = SecureRandom()): SealedEnvelope {
            val generator = KeyPairGenerator.getInstance("EC")
            generator.initialize(ECGenParameterSpec("secp256r1"), random)
            return fromKeyPair(generator.generateKeyPair(), serverPublicKey, random)
        }

        /** Deterministic construction for test vectors. */
        fun fromEphemeralScalar(scalarHex: String, ephemeralPublic: ByteArray, serverPublicKey: String): SealedEnvelope {
            val params = (decodePublic(serverPublicKey) as ECPublicKey).params
            val privateKey = KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(BigInteger(scalarHex, 16), params))
            val publicKey = decodePublicBytes(ephemeralPublic, params)
            return fromKeyPair(KeyPair(publicKey, privateKey), serverPublicKey, SecureRandom())
        }

        private fun fromKeyPair(pair: KeyPair, serverPublicKey: String, random: SecureRandom): SealedEnvelope {
            val server = decodePublic(serverPublicKey)
            val agreement = KeyAgreement.getInstance("ECDH")
            agreement.init(pair.private as PrivateKey)
            agreement.doPhase(server, true)
            val shared = agreement.generateSecret()
            val ephemeral = encodePublic(pair.public as ECPublicKey)
            val okm = hkdf(shared, ephemeral, INFO.toByteArray(), 64)
            return SealedEnvelope(okm.copyOfRange(0, 32), okm.copyOfRange(32, 64), ephemeral, random)
        }

        fun encodePublic(key: ECPublicKey): ByteArray {
            fun fixed(value: BigInteger): ByteArray {
                val raw = value.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
                return ByteArray(32 - raw.size) + raw
            }
            return byteArrayOf(4) + fixed(key.w.affineX) + fixed(key.w.affineY)
        }

        private fun decodePublic(base64: String): PublicKey {
            val bytes = unb64(base64)
            // Borrow the curve parameters from a generated key; the JDK has no named-curve lookup API.
            val generator = KeyPairGenerator.getInstance("EC")
            generator.initialize(ECGenParameterSpec("secp256r1"))
            val params = (generator.generateKeyPair().public as ECPublicKey).params
            return decodePublicBytes(bytes, params)
        }

        private fun decodePublicBytes(bytes: ByteArray, params: java.security.spec.ECParameterSpec): PublicKey {
            require(bytes.size == 65 && bytes[0] == 4.toByte()) { "Expected an uncompressed P-256 point" }
            val point = ECPoint(BigInteger(1, bytes.copyOfRange(1, 33)), BigInteger(1, bytes.copyOfRange(33, 65)))
            return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, params))
        }

        internal fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(salt, "HmacSHA256"))
            val prk = mac.doFinal(ikm)
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            val out = java.io.ByteArrayOutputStream()
            var previous = ByteArray(0)
            var counter = 1
            while (out.size() < length) {
                mac.update(previous)
                mac.update(info)
                mac.update(counter.toByte())
                previous = mac.doFinal()
                out.write(previous)
                counter++
            }
            return out.toByteArray().copyOf(length)
        }

        private fun aes(mode: Int, key: ByteArray, iv: ByteArray, aad: ByteArray, input: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad)
            return cipher.doFinal(input)
        }

        fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        fun unb64(value: String): ByteArray = Base64.getUrlDecoder().decode(value)
    }
}
