package com.tesla.aaprojection.server

import com.tesla.aaprojection.domain.model.CertificateMetadata
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.Extensions
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.pkcs.PKCS10CertificationRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

class AcmeCertificateRenewerTest {

    @Test
    fun needsRenewal_checksTrustHostMatchAndThresholdDays() {
        assertTrue(AcmeCertificateRenewer.needsRenewal(null, "legacy.example.com"))

        val selfSigned = CertificateMetadata(
            subjectCn = "legacy.example.com",
            issuer = "Local",
            expiresAtMs = 2_000_000_000_000L,
            daysRemaining = 365,
            isUserImported = false,
            isBundledAsset = false,
            dnsNames = listOf("legacy.example.com")
        )
        assertTrue(AcmeCertificateRenewer.needsRenewal(selfSigned, "legacy.example.com"))

        val wrongHost = CertificateMetadata(
            subjectCn = "tesla.example.com",
            issuer = "Let's Encrypt",
            expiresAtMs = 2_000_000_000_000L,
            daysRemaining = 80,
            isUserImported = false,
            isBundledAsset = true,
            dnsNames = listOf("tesla.example.com")
        )
        assertTrue(AcmeCertificateRenewer.needsRenewal(wrongHost, "legacy.example.com"))

        val expiringSoon = CertificateMetadata(
            subjectCn = "legacy.example.com",
            issuer = "Let's Encrypt",
            expiresAtMs = 2_000_000_000_000L,
            daysRemaining = 25,
            isUserImported = true,
            isBundledAsset = false,
            dnsNames = listOf("legacy.example.com")
        )
        assertTrue(AcmeCertificateRenewer.needsRenewal(expiringSoon, "legacy.example.com"))

        val healthy = expiringSoon.copy(daysRemaining = 60)
        assertFalse(AcmeCertificateRenewer.needsRenewal(healthy, "legacy.example.com"))
    }

    @Test
    fun derEcdsaToP1363_producesExact64BytesAcrossSignatures() {
        val kp = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val sample = "protected.payload".toByteArray(Charsets.US_ASCII)

        repeat(12) { idx ->
            val der = Signature.getInstance("SHA256withECDSA").apply {
                initSign(kp.private)
                update(sample)
                update(idx.toByte())
            }.sign()
            val p1363 = AcmeCertificateRenewer.derEcdsaToP1363(der, 32)
            assertEquals(64, p1363.size)
        }
    }

    @Test
    fun jwkThumbprintAndDns01Txt_followRfc7638AndRfc8555Encoding() {
        val kp = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val pub = kp.public as ECPublicKey
        val thumbprint = AcmeCertificateRenewer.computeJwkThumbprint(pub)
        val txt = AcmeCertificateRenewer.computeDns01TxtValue("test_token_value", thumbprint)

        assertEquals(43, thumbprint.length)
        assertEquals(43, txt.length)
        assertFalse(thumbprint.contains("="))
        assertFalse(txt.contains("="))
        assertFalse(txt.contains("+"))
        assertFalse(txt.contains("/"))
        assertEquals(thumbprint, AcmeCertificateRenewer.computeJwkThumbprint(pub))
        assertEquals(txt, AcmeCertificateRenewer.computeDns01TxtValue("test_token_value", thumbprint))
    }

    @Test
    fun generateCsrDer_containsExpectedSubjectAndDnsSan() {
        val kp = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val der = AcmeCertificateRenewer.generateCsrDer("LEGACY.EXAMPLE.COM.", kp)
        val csr = PKCS10CertificationRequest(der)
        assertEquals("CN=legacy.example.com", csr.subject.toString())

        val attrs = csr.getAttributes(PKCSObjectIdentifiers.pkcs_9_at_extensionRequest)
        assertEquals(1, attrs.size)
        val extensions = Extensions.getInstance(attrs[0].attrValues.getObjectAt(0))
        val sanExt = extensions.getExtension(Extension.subjectAlternativeName)
        assertNotNull(sanExt)
        val names = GeneralNames.getInstance(sanExt.parsedValue).names
        assertTrue(names.any { it.tagNo == GeneralName.dNSName && it.name.toString() == "legacy.example.com" })
    }
}
