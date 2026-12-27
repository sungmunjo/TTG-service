package com.kr.moon.talktogether.group.model;

import com.kr.moon.talktogether.group.entity.GroupRole;

import java.time.LocalDateTime;

/** 내가 속한 그룹 하나. groupImageUrl 은 1시간 동안만 열리는 임시 주소이고, 이미지가 없으면 null */
public record MyGroupResponse(
        Long groupId,
        String groupName,
        String groupDescription,
        String groupImageUrl,
        GroupRole role,
        long memberCount,
        LocalDateTime joinedAt
) {
}
