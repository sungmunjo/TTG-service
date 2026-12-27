package com.kr.moon.talktogether.group.controller;

import com.kr.moon.talktogether.auth.model.CustomUserDetails;
import com.kr.moon.talktogether.group.model.GroupCreateRequest;
import com.kr.moon.talktogether.group.model.GroupCreateResponse;
import com.kr.moon.talktogether.group.model.MyGroupResponse;
import com.kr.moon.talktogether.group.service.GroupService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/v1/group")
@RequiredArgsConstructor
public class GroupController {

    private final GroupService groupService;

    @PostMapping("/create")
    public ResponseEntity<GroupCreateResponse> createGroup(@RequestBody GroupCreateRequest request,
                                                           @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(groupService.createGroup(request, principal.getUser()));
    }

    @GetMapping("/my")
    public List<MyGroupResponse> getMyGroups(@AuthenticationPrincipal CustomUserDetails principal) {
        return groupService.getMyGroups(principal.getUser());
    }
}
