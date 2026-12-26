package com.kr.moon.talktogether.auth.exception;

import org.springframework.http.HttpStatus;

/** 인증 API 의 실패. message 는 그대로 사용자에게 보여주는 문구다. */
public class AuthException extends RuntimeException {

    private final HttpStatus status;

    public AuthException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() { return status; }
}
