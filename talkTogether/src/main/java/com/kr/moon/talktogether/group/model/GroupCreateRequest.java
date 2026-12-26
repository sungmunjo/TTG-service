package com.kr.moon.talktogether.group.model;

import lombok.Data;

@Data
public class GroupCreateRequest {
    private String groupName;
    private String groupDescription;
    // POST /v1/files/images 가 돌려준 path (선택)
    private String groupImagePath;
}
