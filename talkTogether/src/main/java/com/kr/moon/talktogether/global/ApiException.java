package com.kr.moon.talktogether.global;

import org.springframework.http.HttpStatus;

/** 요청을 처리할 수 없을 때 던진다. message 는 그대로 사용자에게 보여주는 문구다. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() { return status; }
}
