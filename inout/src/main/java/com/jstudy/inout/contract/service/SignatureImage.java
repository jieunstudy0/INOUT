package com.jstudy.inout.contract.service;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.util.Base64;

/** 서명 그림 검사: 화면의 서명칸이 만든 PNG만, 100KB까지. 다른 형식이나 주소(URL)는 받지 않는다 */
final class SignatureImage {

    private static final String PREFIX = "data:image/png;base64,";
    private static final int MAX_BYTES = 100 * 1024;
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    private SignatureImage() {
    }

    static String require(String dataUrl) {
        if (dataUrl == null || !dataUrl.startsWith(PREFIX) || dataUrl.length() > PREFIX.length() + MAX_BYTES * 4 / 3 + 4) {
            throw new InoutException(ErrorCode.INVALID_SIGNATURE);
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(dataUrl.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            throw new InoutException(ErrorCode.INVALID_SIGNATURE);
        }
        if (bytes.length <= PNG.length || !java.util.Arrays.equals(PNG, java.util.Arrays.copyOf(bytes, PNG.length))) {
            throw new InoutException(ErrorCode.INVALID_SIGNATURE);
        }
        return dataUrl;
    }
}
