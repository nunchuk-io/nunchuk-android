package com.nunchuk.android.core.satochip.virtual

import org.bouncycastle.crypto.digests.RIPEMD160Digest
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.ec.CustomNamedCurves
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECPublicKeyParameters
import org.bouncycastle.crypto.signers.ECDSASigner
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.ASN1Sequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class VirtualBip32Test {
    // BIP32 test vector 1.
    private val seed = "000102030405060708090a0b0c0d0e0f".hexToBytes()

    @Test
    fun `master key matches BIP32 test vector 1`() {
        val key = VirtualBip32.derive(seed, "m")
        assertEquals("0339a36013301597daef41fbe593a02cc513d0b55527ec2df1050e2e8ff49c85c2", key.publicKey.toHex())
        assertEquals("873dff81c02f525623fd1fe5167eac3a55a049de3d314bb42ee227ffed37d508", key.chainCode.toHex())
    }

    @Test
    fun `hardened and normal children match BIP32 test vector 1`() {
        val hardened = VirtualBip32.derive(seed, "m/0'")
        assertEquals("035a784662a4a20a65bf6aab9ae98a6c068a81c52e4b032c0fb5400c706cfccc56", hardened.publicKey.toHex())
        assertEquals("47fdacbd0f1097043b78c63c20c34ef4ed9a111d980047ad16282c7ae6236141", hardened.chainCode.toHex())

        val normal = VirtualBip32.derive(seed, "m/0h/1")
        assertEquals("03501e454bf00751f24b1b489aa925215d66af2234e3891c3b21a52bedb3cd711c", normal.publicKey.toHex())
        assertEquals("2a7857631386ba23dacac34180dd1983734e444fdbf774041578e9b6adb37c19", normal.chainCode.toHex())
    }

    @Test
    fun `test mnemonic has the BIP39 vector fingerprint`() {
        val seed = VirtualBip32.seedFromMnemonic(VirtualSatochipCard.TEST_MNEMONIC)
        assertEquals("73c5da0a", fingerprint(VirtualBip32.derive(seed, "m").publicKey))
    }

    @Test
    fun `signature is low-S DER and verifies against the derived public key`() {
        val key = VirtualBip32.derive(seed, "m/84'/1'/0'/0/0")
        val hash = ByteArray(32) { it.toByte() }
        val der = VirtualBip32.signDer(key.privateKey, hash)

        val sequence = ASN1Sequence.getInstance(der)
        val r = (sequence.getObjectAt(0) as ASN1Integer).value
        val s = (sequence.getObjectAt(1) as ASN1Integer).value
        val params = CustomNamedCurves.getByName("secp256k1")
        assertTrue(s <= params.n.shiftRight(1))

        val verifier = ECDSASigner()
        val domain = ECDomainParameters(params.curve, params.g, params.n, params.h)
        verifier.init(false, ECPublicKeyParameters(params.curve.decodePoint(key.publicKey), domain))
        assertTrue(verifier.verifySignature(hash, r, s))
        // Deterministic (RFC 6979).
        assertEquals(der.toHex(), VirtualBip32.signDer(key.privateKey, hash).toHex())
        assertTrue(!verifier.verifySignature(ByteArray(32), r, s))
        assertTrue(r > BigInteger.ZERO)
    }

    @Test
    fun `depth-4 hardened path matches BIP32 test vector 1`() {
        val key = VirtualBip32.derive(seed, "m/0h/1/2h/2")
        assertEquals("02e8445082a72f29b75ca48748a914df60622a609cacfce8ed0e35804560741d29", key.publicKey.toHex())
        assertEquals("cfb71883f01676f587d023cc53a35bc7f88f724b1f8c2892ac1275ac822a3edd", key.chainCode.toHex())
    }

    @Test
    fun `test mnemonic matches the BIP84 test vector`() {
        val seed = VirtualBip32.seedFromMnemonic(VirtualSatochipCard.TEST_MNEMONIC)
        assertEquals(
            "0330d54fd0dd420a6e5f8d3624f5f3482cae350f79d5f0753bf5beef9c2d91af3c",
            VirtualBip32.derive(seed, "m/84h/0h/0h/0/0").publicKey.toHex(),
        )
    }

    /**
     * Multisig account xpubs (`m/48h/1h/<n>h/2h`) at any account: the wallet derives its addresses
     * from the xpub alone, so public child derivation from it must give the keys the card signs with.
     */
    @Test
    fun `multisig account xpubs derive the same children as the card at accounts 0 and 1`() {
        val seed = VirtualBip32.seedFromMnemonic(VirtualSatochipCard.TEST_MNEMONIC)
        val accounts = (0..1).map { account ->
            val xpub = VirtualBip32.derive(seed, "m/48h/1h/${account}h/2h")
            for (child in listOf("0/0", "1/5")) {
                val (change, index) = child.split("/").map { it.toLong() }
                val fromXpub = publicChild(publicChild(xpub.publicKey to xpub.chainCode, change), index)
                val privateChild = VirtualBip32.derive(seed, "m/48h/1h/${account}h/2h/$child")
                assertEquals(privateChild.publicKey.toHex(), fromXpub.first.toHex())
            }
            xpub.publicKey.toHex()
        }
        assertTrue(accounts[0] != accounts[1])
    }

    @Test
    fun `second test card has its own fingerprint`() {
        val seed = VirtualBip32.seedFromMnemonic(VirtualSatochipCard.SECOND_TEST_MNEMONIC)
        assertEquals(SECOND_CARD_XFP, fingerprint(VirtualBip32.derive(seed, "m").publicKey))
    }

    @Test
    fun `path parsing`() {
        assertEquals(listOf(0x80000054L, 0x80000001L, 0L), VirtualBip32.parsePath("m/84'/1h/0"))
        assertEquals(emptyList<Long>(), VirtualBip32.parsePath("m"))
    }

    companion object {
        const val SECOND_CARD_XFP = "3f635a63"

        /** BIP32 CKDpub: non-hardened child of a (public key, chain code) pair. */
        fun publicChild(parent: Pair<ByteArray, ByteArray>, index: Long): Pair<ByteArray, ByteArray> {
            val mac = org.bouncycastle.crypto.macs.HMac(org.bouncycastle.crypto.digests.SHA512Digest())
            mac.init(org.bouncycastle.crypto.params.KeyParameter(parent.second))
            val data = parent.first + byteArrayOf((index shr 24).toByte(), (index shr 16).toByte(), (index shr 8).toByte(), index.toByte())
            mac.update(data, 0, data.size)
            val i = ByteArray(64).also { mac.doFinal(it, 0) }
            val params = CustomNamedCurves.getByName("secp256k1")
            val point = params.g.multiply(BigInteger(1, i.copyOfRange(0, 32))).add(params.curve.decodePoint(parent.first))
            return point.normalize().getEncoded(true) to i.copyOfRange(32, 64)
        }

        fun fingerprint(publicKey: ByteArray): String {
            val sha = ByteArray(32).also { SHA256Digest().run { update(publicKey, 0, publicKey.size); doFinal(it, 0) } }
            val ripe = ByteArray(20).also { RIPEMD160Digest().run { update(sha, 0, sha.size); doFinal(it, 0) } }
            return ripe.copyOfRange(0, 4).toHex()
        }
    }
}
