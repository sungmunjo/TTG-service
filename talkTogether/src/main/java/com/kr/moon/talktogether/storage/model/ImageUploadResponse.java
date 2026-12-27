package com.kr.moon.talktogether.storage.model;

/** path 는 버킷 안의 위치다. 전체 URL 이 아니므로 버킷이나 도메인이 바뀌어도 그대로 쓸 수 있다. */
public record ImageUploadResponse(String path) { }
