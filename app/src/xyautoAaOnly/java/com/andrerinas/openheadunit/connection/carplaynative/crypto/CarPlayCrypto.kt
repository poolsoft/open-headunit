package com.andrerinas.openheadunit.connection.carplaynative.crypto

/**
 * CarPlay-free (`xyautoAaOnly`) build stub so BouncyCastle (`bcprov-jdk18on`) is excluded
 * from the APK and DEX footprint.
 */
object CarPlayCrypto {
    const val TAG_SIZE = 16

    class KeyPair(val privateKey: ByteArray, val publicKey: ByteArray)

    private fun unsupported(): Nothing =
        throw UnsupportedOperationException("CarPlay bu varyantta devre disi")

    fun x25519Generate(): KeyPair = unsupported()
    fun x25519Shared(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray = unsupported()
    fun ed25519Generate(): KeyPair = unsupported()
    fun ed25519Public(seed: ByteArray): ByteArray = unsupported()
    fun ed25519Sign(seed: ByteArray, data: ByteArray): ByteArray = unsupported()
    fun ed25519Verify(publicKey: ByteArray, data: ByteArray, signature: ByteArray): Boolean = false
    fun hkdfSha512(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray = unsupported()
    fun sha1(vararg parts: ByteArray): ByteArray = unsupported()
    fun sha256(vararg parts: ByteArray): ByteArray = unsupported()
    fun sha512(vararg parts: ByteArray): ByteArray = unsupported()
    fun aesCtr128(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray = unsupported()
    fun chachaSeal(key: ByteArray, nonce: ByteArray, plain: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray = unsupported()
    fun chachaOpen(key: ByteArray, nonce: ByteArray, sealed: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray? = null

    class ChaChaOpener(key: ByteArray) {
        fun open(counter: Long, sealed: ByteArray, sealedLength: Int, aad: ByteArray, out: ByteArray): Int? = null
        fun open(nonce: ByteArray, sealed: ByteArray, sealedLength: Int, aad: ByteArray, out: ByteArray): Int? = null
    }
}
