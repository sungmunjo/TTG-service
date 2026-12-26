package com.kr.moon.talktogether.storage;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** 올릴 수 있는 이미지 형식. 파일명이나 Content-Type 은 속일 수 있어서 파일 앞부분의 바이트로 판별한다. */
enum ImageType {
    JPG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp");

    final String extension;
    final String contentType;

    ImageType(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    private static final byte[] JPG_SIGNATURE = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    /** 지원하지 않는 형식이면 null */
    static ImageType detect(byte[] data) {
        if (startsWith(data, JPG_SIGNATURE)) return JPG;
        if (startsWith(data, PNG_SIGNATURE)) return PNG;
        // WebP: "RIFF" + 크기 4바이트 + "WEBP"
        if (data.length >= 12
                && "RIFF".equals(new String(data, 0, 4, StandardCharsets.ISO_8859_1))
                && "WEBP".equals(new String(data, 8, 4, StandardCharsets.ISO_8859_1))) return WEBP;
        return null;
    }

    private static boolean startsWith(byte[] data, byte[] signature) {
        return data.length >= signature.length
                && Arrays.equals(data, 0, signature.length, signature, 0, signature.length);
    }
}
