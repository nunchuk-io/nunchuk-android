package com.nunchuk.android.core.satochip.virtual

import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.ec.CustomNamedCurves
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.macs.HMac
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.signers.ECDSASigner
import org.bouncycastle.crypto.signers.HMacDSAKCalculator
import java.math.BigInteger

/** BIP32 private derivation and ECDSA on secp256k1, for the virtual card (debug builds only). */
internal object VirtualBip32 {
    private val curveParams = CustomNamedCurves.getByName("secp256k1")
    private val domain = ECDomainParameters(curveParams.curve, curveParams.g, curveParams.n, curveParams.h)
    private val n: BigInteger = curveParams.n
    private const val HARDENED = 0x80000000L

    class ExtendedKey(val privateKey: BigInteger, val chainCode: ByteArray) {
        val publicKey: ByteArray get() = publicKeyOf(privateKey)
    }

    /** BIP39 seed of [mnemonic] and [passphrase] (PBKDF2-HMAC-SHA512, 2048 rounds). */
    fun seedFromMnemonic(mnemonic: String, passphrase: String = ""): ByteArray {
        val generator = PKCS5S2ParametersGenerator(SHA512Digest())
        generator.init(
            mnemonic.toByteArray(Charsets.UTF_8),
            "mnemonic$passphrase".toByteArray(Charsets.UTF_8),
            2048,
        )
        return (generator.generateDerivedParameters(512) as KeyParameter).key
    }

    fun master(seed: ByteArray): ExtendedKey {
        val i = hmacSha512("Bitcoin seed".toByteArray(Charsets.US_ASCII), seed)
        val k = BigInteger(1, i.copyOfRange(0, 32))
        require(k.signum() != 0 && k < n) { "Invalid master key" }
        return ExtendedKey(k, i.copyOfRange(32, 64))
    }

    /** [path] like `m/84'/1'/0'` (`h`/`H` also mean hardened). */
    fun derive(seed: ByteArray, path: String): ExtendedKey =
        parsePath(path).fold(master(seed)) { key, index -> child(key, index) }

    fun parsePath(path: String): List<Long> {
        val parts = path.trim().split('/').filter { it.isNotEmpty() }
        val steps = if (parts.firstOrNull()?.equals("m", ignoreCase = true) == true) parts.drop(1) else parts
        return steps.map { step ->
            val hardened = step.endsWith("'") || step.endsWith("h") || step.endsWith("H")
            val index = step.trimEnd('\'', 'h', 'H').toLong()
            require(index in 0 until HARDENED) { "Invalid path step: $step" }
            if (hardened) index + HARDENED else index
        }
    }

    private fun child(parent: ExtendedKey, index: Long): ExtendedKey {
        val data = if (index >= HARDENED) {
            byteArrayOf(0) + to32Bytes(parent.privateKey) + ser32(index)
        } else {
            parent.publicKey + ser32(index)
        }
        val i = hmacSha512(parent.chainCode, data)
        val il = BigInteger(1, i.copyOfRange(0, 32))
        val k = il.add(parent.privateKey).mod(n)
        require(il < n && k.signum() != 0) { "Invalid child key" }
        return ExtendedKey(k, i.copyOfRange(32, 64))
    }

    /** 33-byte compressed public key. */
    fun publicKeyOf(privateKey: BigInteger): ByteArray = curveParams.g.multiply(privateKey).normalize().getEncoded(true)

    /** Deterministic (RFC 6979) low-S ECDSA signature of [hash], DER-encoded. */
    fun signDer(privateKey: BigInteger, hash: ByteArray): ByteArray {
        require(hash.size == 32) { "Expected a 32-byte hash" }
        val signer = ECDSASigner(HMacDSAKCalculator(SHA256Digest()))
        signer.init(true, ECPrivateKeyParameters(privateKey, domain))
        val (r, s) = signer.generateSignature(hash)
        val lowS = if (s > n.shiftRight(1)) n.subtract(s) else s
        return DERSequence(arrayOf(ASN1Integer(r), ASN1Integer(lowS))).encoded
    }

    private fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray {
        val mac = HMac(SHA512Digest())
        mac.init(KeyParameter(key))
        mac.update(data, 0, data.size)
        return ByteArray(64).also { mac.doFinal(it, 0) }
    }

    private fun ser32(index: Long) = byteArrayOf(
        (index ushr 24).toByte(), (index ushr 16).toByte(), (index ushr 8).toByte(), index.toByte(),
    )

    private fun to32Bytes(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return when {
            bytes.size == 32 -> bytes
            bytes.size > 32 -> bytes.copyOfRange(bytes.size - 32, bytes.size)
            else -> ByteArray(32 - bytes.size) + bytes
        }
    }
}
