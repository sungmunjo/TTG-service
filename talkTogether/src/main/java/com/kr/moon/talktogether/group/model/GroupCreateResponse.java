package com.kr.moon.talktogether.group.model;

import lombok.Data;

@Data
public class GroupCreateResponse {
    private Long groupId;
    private String groupName;
    private String groupDescription;
    private String groupImagePath;
    // 1시간 동안만 열리는 임시 주소
    private String groupImageUrl;
}
