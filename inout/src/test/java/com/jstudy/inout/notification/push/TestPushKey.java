package com.jstudy.inout.notification.push;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.HexFormat;

/** 테스트마다 새로 만드는 열쇠. openssl이 만드는 PKCS#8 모양(개인 키 뒤에 공개 키)과 같다 */
final class TestPushKey {

    private TestPushKey() {
    }

    static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            return generator.generateKeyPair();
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String opensslBase64(KeyPair pair) {
        String der = "308187020100301306072a8648ce3d020106082a8648ce3d030107046d306b0201010420"
                + hex(((ECPrivateKey) pair.getPrivate()).getS()) + "a144034200" + HexFormat.of().formatHex(point(pair));
        return Base64.getEncoder().encodeToString(HexFormat.of().parseHex(der));
    }

    /** 65바이트 공개 키: 04 + x + y */
    static byte[] point(KeyPair pair) {
        var w = ((ECPublicKey) pair.getPublic()).getW();
        return HexFormat.of().parseHex("04" + hex(w.getAffineX()) + hex(w.getAffineY()));
    }

    private static String hex(BigInteger value) {
        return String.format("%064x", value);
    }
}
