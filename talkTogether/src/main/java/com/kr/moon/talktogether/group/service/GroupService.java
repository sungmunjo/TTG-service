package com.kr.moon.talktogether.group.service;

import com.kr.moon.talktogether.global.ApiException;
import com.kr.moon.talktogether.group.entity.Group;
import com.kr.moon.talktogether.group.entity.GroupMember;
import com.kr.moon.talktogether.group.entity.GroupRole;
import com.kr.moon.talktogether.group.model.GroupCreateRequest;
import com.kr.moon.talktogether.group.model.GroupCreateResponse;
import com.kr.moon.talktogether.group.model.MyGroupResponse;
import com.kr.moon.talktogether.group.repository.GroupMemberRepository;
import com.kr.moon.talktogether.group.repository.GroupRepository;
import com.kr.moon.talktogether.storage.StorageService;
import com.kr.moon.talktogether.user.entity.Users;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class GroupService {

    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final StorageService storageService;

    /** 그룹을 만들고, 만든 사람을 OWNER 로 등록한다. */
    @Transactional
    public GroupCreateResponse createGroup(GroupCreateRequest request, Users creator) {
        String name = request.getGroupName();
        String description = request.getGroupDescription();
        String imagePath = StringUtils.hasText(request.getGroupImagePath()) ? request.getGroupImagePath() : null;

        if (!StringUtils.hasText(name)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "그룹 이름을 입력해 주세요.");
        }
        name = name.trim();
        if (name.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "그룹 이름은 100자 이하로 입력해 주세요.");
        }
        if (description != null && description.length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "그룹 설명은 500자 이하로 입력해 주세요.");
        }
        // 다른 사람이 올린 파일이나 임의의 경로를 그룹 이미지로 쓰지 못하게 한다
        if (imagePath != null && !storageService.isImagePathOf(imagePath, creator.getUserId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "그룹 이미지를 다시 올려 주세요.");
        }

        Group group = new Group();
        group.setGroupName(name);
        group.setDescription(description);
        group.setGroupImagePath(imagePath);
        group.setCreatedBy(creator);
        groupRepository.save(group);

        GroupMember owner = new GroupMember();
        owner.setGroup(group);
        owner.setUser(creator);
        owner.setRole(GroupRole.OWNER);
        groupMemberRepository.save(owner);

        GroupCreateResponse output = new GroupCreateResponse();
        output.setGroupId(group.getGroupId());
        output.setGroupName(name);
        output.setGroupDescription(description);
        output.setGroupImagePath(imagePath);
        output.setGroupImageUrl(storageService.getImageUrl(imagePath));
        return output;
    }

    /** 사용자가 만들었거나 참여한 그룹 목록 */
    @Transactional(readOnly = true)
    public List<MyGroupResponse> getMyGroups(Users user) {
        return groupMemberRepository.findMyGroups(user.getUserId()).stream()
                .map(row -> {
                    Group group = row.getJoinedGroup();
                    return new MyGroupResponse(
                            group.getGroupId(),
                            group.getGroupName(),
                            group.getDescription(),
                            storageService.getImageUrl(group.getGroupImagePath()),
                            row.getMyRole(),
                            row.getMemberCount(),
                            row.getMyJoinedAt());
                })
                .toList();
    }
}
