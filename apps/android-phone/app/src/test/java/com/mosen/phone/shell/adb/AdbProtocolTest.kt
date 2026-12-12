package com.mosen.phone.shell.adb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import javax.crypto.AEADBadTagException

class AdbProtocolTest {
    @Test
    fun ed25519BasePointRoundTrip() {
        val encoded = EdPoint.BASE.encode()
        assertEquals(32, encoded.size)
        val decoded = EdPoint.decode(encoded)
        assertNotNull(decoded)
        assertEquals(EdPoint.BASE, decoded)
    }

    @Test
    fun spake2ConstantsMatchSeedDerivation() {
        assertEquals(Spake2.M, Spake2.derivePoint(Spake2.SEED_M))
        assertEquals(Spake2.N, Spake2.derivePoint(Spake2.SEED_N))
    }

    @Test
    fun spake2AndPairingAuthAgreeOnSharedSecret() {
        val pw = "123456-tls-export".toByteArray()
        val seedA = ByteArray(64) { (it + 7).toByte() }
        val seedB = ByteArray(64) { (it * 3 + 11).toByte() }

        val client = PairingAuth.client(pw, seedA)
        val server = PairingAuth.server(pw, seedB)
        client.initCipher(server.message)
        server.initCipher(client.message)

        val plain = "mosen-peer-info-payload".toByteArray()
        val sealed = client.encrypt(plain)
        assertArrayEquals(plain, server.decrypt(sealed))

        // Wrong password must fail AES-GCM authentication tag check.
        val badServer = PairingAuth.server("999999-tls-export".toByteArray(), seedB)
        val client2 = PairingAuth.client(pw, seedA)
        client2.initCipher(badServer.message)
        badServer.initCipher(client2.message)
        var failed = false
        try {
            badServer.decrypt(client2.encrypt(plain))
        } catch (_: AEADBadTagException) {
            failed = true
        }
        assertTrue("Expected AEADBadTagException for wrong pairing code", failed)
    }

    @Test
    fun adbMessageRoundTripAndChecksum() {
        val payload = "host::\u0000".toByteArray(Charsets.US_ASCII)
        val original = AdbMessage(AdbMessage.CNXN, AdbMessage.VERSION, AdbMessage.MAX_PAYLOAD, payload)
        val encoded = original.encode()
        val decoded = AdbMessage.read(DataInputStream(ByteArrayInputStream(encoded)), verifyChecksum = true)
        assertNotNull(decoded)
        assertEquals(AdbMessage.CNXN, decoded!!.command)
        assertEquals(AdbMessage.VERSION, decoded.arg0)
        assertEquals(AdbMessage.MAX_PAYLOAD, decoded.arg1)
        assertArrayEquals(payload, decoded.data)
    }

    @Test
    fun adbHostsAllowsOnlyLocalAddresses() {
        assertNotNull(AdbHosts.ownAddress("127.0.0.1"))
        assertNotNull(AdbHosts.ownAddress(" 127.0.0.1 "))
        assertNotNull(AdbHosts.ownAddress("localhost"))
        assertNotNull(AdbHosts.ownAddress("::1"))
        assertNull(AdbHosts.ownAddress("8.8.8.8"))
        assertNull(AdbHosts.ownAddress("example.com"))
        assertNull(AdbHosts.ownAddress("127.0.0.1 2"))
    }

    @Test
    fun adbIdentityRsa2048AndSelfSignedCert() {
        val id = AdbIdentity.generate("mosen@TestPhone")
        assertEquals(AdbPublicKey.SIZE, AdbPublicKey.encode(id.publicKey).size)
        assertTrue(id.adbPublicKey.endsWith(" mosen@TestPhone"))
        assertEquals("CN=Mosen", id.certificate.subjectX500Principal.name)

        val reloaded = AdbIdentity.fromPkcs8(id.keyPair.private.encoded, "mosen@TestPhone")
        assertEquals(id.adbPublicKey, reloaded.adbPublicKey)
        assertNotEquals("", reloaded.certificate.sigAlgName)
    }
}
