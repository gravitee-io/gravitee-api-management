/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package fixtures.core.model;

import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.stream.IntStream;
import javax.security.auth.x500.X500Principal;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.ExtensionsGenerator;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequestBuilder;
import org.bouncycastle.util.io.pem.PemReader;

/**
 * Generates CSRs, certificates and keys at run time, so that no key material is committed.
 */
public final class CertificateSigningRequestFixtures {

    private static final X500Principal SUBJECT = new X500Principal("CN=payments.example.test, O=Example, C=CH");
    private static final KeyPair RSA_2048 = rsaKeyPair(2048);

    private CertificateSigningRequestFixtures() {}

    public static String anRsaCsr() {
        return csr(RSA_2048, "SHA256withRSA", 0);
    }

    public static String anRsaCsr(int keySize) {
        return csr(rsaKeyPair(keySize), "SHA256withRSA", 0);
    }

    public static String anEcCsr() {
        try {
            var generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            return csr(generator.generateKeyPair(), "SHA256withECDSA", 0);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** An RSA-4096 CSR with enough subject alternative names to be longer than 4000 characters. */
    public static String aCsrLongerThan4000Characters() {
        return csr(rsaKeyPair(4096), "SHA256withRSA", 60);
    }

    /** A valid RSA-2048 CSR with enough subject alternative names to be longer than 16384 characters. */
    public static String aCsrLongerThan16384Characters() {
        return csr(RSA_2048, "SHA256withRSA", 400);
    }

    /** The DER bytes of a PEM object (a request, a certificate, a key), base64-encoded on one line, as a binary upload is sent. */
    public static String base64Der(String pem) {
        return Base64.getEncoder().encodeToString(der(pem));
    }

    public static byte[] der(String pem) {
        try (var reader = new PemReader(new StringReader(pem))) {
            return reader.readPemObject().getContent();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String aCertificate() {
        try {
            var now = Instant.parse("2026-12-01T00:00:00Z");
            var holder = new JcaX509v3CertificateBuilder(
                SUBJECT,
                BigInteger.ONE,
                Date.from(now),
                Date.from(now.plus(365, ChronoUnit.DAYS)),
                SUBJECT,
                RSA_2048.getPublic()
            ).build(new JcaContentSignerBuilder("SHA256withRSA").build(RSA_2048.getPrivate()));
            return pem(holder);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String aPrivateKey() {
        return pem(RSA_2048.getPrivate());
    }

    public static String aPublicKey() {
        return pem(RSA_2048.getPublic());
    }

    private static String csr(KeyPair keyPair, String signatureAlgorithm, int dnsNames) {
        try {
            var builder = new JcaPKCS10CertificationRequestBuilder(SUBJECT, keyPair.getPublic());
            if (dnsNames > 0) {
                var extensions = new ExtensionsGenerator();
                extensions.addExtension(
                    Extension.subjectAlternativeName,
                    false,
                    new GeneralNames(
                        IntStream.range(0, dnsNames)
                            .mapToObj(i -> new GeneralName(GeneralName.dNSName, "payments-" + i + ".eu-west.example.test"))
                            .toArray(GeneralName[]::new)
                    )
                );
                builder.addAttribute(PKCSObjectIdentifiers.pkcs_9_at_extensionRequest, extensions.generate());
            }
            return pem(builder.build(new JcaContentSignerBuilder(signatureAlgorithm).build(keyPair.getPrivate())));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static KeyPair rsaKeyPair(int keySize) {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(keySize);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String pem(Object object) {
        var out = new StringWriter();
        try (var writer = new JcaPEMWriter(out)) {
            writer.writeObject(object);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return out.toString();
    }
}
