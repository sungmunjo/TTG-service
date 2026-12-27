package com.kr.moon.talktogether.group;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kr.moon.talktogether.auth.JwtProvider;
import com.kr.moon.talktogether.auth.repository.RefreshTokenRepository;
import com.kr.moon.talktogether.group.entity.Group;
import com.kr.moon.talktogether.group.entity.GroupMember;
import com.kr.moon.talktogether.group.entity.GroupRole;
import com.kr.moon.talktogether.group.entity.GroupStatus;
import com.kr.moon.talktogether.group.repository.GroupMemberRepository;
import com.kr.moon.talktogether.group.repository.GroupRepository;
import com.kr.moon.talktogether.user.entity.Users;
import com.kr.moon.talktogether.user.repository.UsersRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** 내 그룹 목록과 내 정보 조회를 실제 HTTP 로 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("h2test")
class MyGroupApiTests {

    @LocalServerPort int port;
    @Value("${spring.datasource.url}") String datasourceUrl;
    @Autowired UsersRepository usersRepository;
    @Autowired RefreshTokenRepository refreshTokenRepository;
    @Autowired GroupRepository groupRepository;
    @Autowired GroupMemberRepository groupMemberRepository;
    @Autowired JwtProvider jwtProvider;
    @Autowired ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newHttpClient();
    private Users me;
    private Users other;

    @BeforeEach
    void setUp() {
        // 아래에서 전체 삭제를 하므로, H2 가 아니면 절대 진행하지 않는다
        assertThat(datasourceUrl).startsWith("jdbc:h2:mem:");
        groupMemberRepository.deleteAll();
        groupRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        usersRepository.deleteAll();
        me = saveUser("me@example.com", "나");
        other = saveUser("other@example.com", "다른 사람");
    }

    @Test
    void onlyMyGroupsAreListedNewestFirst() throws Exception {
        Group mine = saveGroup("내가 만든 그룹", me, GroupStatus.ACTIVE, "groups/1/a.png");
        join(mine, me, GroupRole.OWNER);
        join(mine, other, GroupRole.MEMBER);
        Group joined = saveGroup("참여한 그룹", other, GroupStatus.ACTIVE, null);
        join(joined, other, GroupRole.OWNER);
        join(joined, me, GroupRole.MEMBER);
        Group notMine = saveGroup("남의 그룹", other, GroupStatus.ACTIVE, null);
        join(notMine, other, GroupRole.OWNER);
        Group deleted = saveGroup("삭제된 그룹", me, GroupStatus.DELETED, null);
        join(deleted, me, GroupRole.OWNER);

        HttpResponse<String> res = get("/v1/group/my", tokenOf(me));
        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode groups = objectMapper.readTree(res.body());
        assertThat(groups.findValuesAsText("groupName")).containsExactly("참여한 그룹", "내가 만든 그룹");

        assertThat(groups.get(0).get("role").asText()).isEqualTo("MEMBER");
        assertThat(groups.get(0).get("groupImageUrl").isNull()).isTrue();
        assertThat(groups.get(1).get("role").asText()).isEqualTo("OWNER");
        assertThat(groups.get(1).get("memberCount").asLong()).isEqualTo(2);
        assertThat(groups.get(1).get("groupImageUrl").asText()).contains("groups/1/a.png").contains("X-Amz-Signature=");
        // 다른 멤버의 정보가 섞여 나가면 안 된다
        assertThat(res.body()).doesNotContain("other@example.com");
    }

    @Test
    void noGroupsIsEmptyList() throws Exception {
        HttpResponse<String> res = get("/v1/group/my", tokenOf(me));
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.body()).isEqualTo("[]");
    }

    @Test
    void meReturnsOwnNameAndEmailOnly() throws Exception {
        HttpResponse<String> res = get("/v1/users/me", tokenOf(me));
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(res.body()))
                .isEqualTo(objectMapper.readTree("{\"userEmail\":\"me@example.com\",\"name\":\"나\"}"));
    }

    @Test
    void loginIsRequired() throws Exception {
        assertThat(get("/v1/group/my", null).statusCode()).isEqualTo(401);
        assertThat(get("/v1/users/me", null).statusCode()).isEqualTo(401);
        // /me 를 열어도 전체 사용자 목록은 계속 막혀 있어야 한다
        assertThat(get("/v1/users", tokenOf(me)).statusCode()).isEqualTo(403);
    }

    // ---------- helpers ----------

    private Users saveUser(String email, String name) {
        Users user = new Users();
        user.setUserEmail(email);
        user.setUserName(name);
        user.setRole("CUSTOMER");
        return usersRepository.save(user);
    }

    private Group saveGroup(String name, Users creator, GroupStatus status, String imagePath) {
        Group group = new Group();
        group.setGroupName(name);
        group.setCreatedBy(creator);
        group.setGroupStatus(status);
        group.setGroupImagePath(imagePath);
        return groupRepository.save(group);
    }

    private void join(Group group, Users user, GroupRole role) {
        GroupMember member = new GroupMember();
        member.setGroup(group);
        member.setUser(user);
        member.setRole(role);
        groupMemberRepository.save(member);
    }

    private String tokenOf(Users user) {
        return jwtProvider.createToken(user.getUserEmail(), user.getRole());
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
