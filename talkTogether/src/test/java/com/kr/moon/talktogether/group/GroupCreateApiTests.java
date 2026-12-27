package com.kr.moon.talktogether.group;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kr.moon.talktogether.auth.JwtProvider;
import com.kr.moon.talktogether.auth.repository.RefreshTokenRepository;
import com.kr.moon.talktogether.group.entity.Group;
import com.kr.moon.talktogether.group.entity.GroupMember;
import com.kr.moon.talktogether.group.entity.GroupRole;
import com.kr.moon.talktogether.group.repository.GroupMemberRepository;
import com.kr.moon.talktogether.group.repository.GroupRepository;
import com.kr.moon.talktogether.user.entity.Users;
import com.kr.moon.talktogether.user.repository.UsersRepository;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

/** 이미지 업로드 → 그룹 생성 흐름을 실제 HTTP 로 확인한다. S3 자리에는 PUT 을 받아 기억하는 가짜 서버를 둔다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("h2test")
class GroupCreateApiTests {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 1, 2, 3};

    private static final Map<String, byte[]> stored = new ConcurrentHashMap<>();
    private static final Map<String, String> storedTypes = new ConcurrentHashMap<>();
    private static volatile int s3Status = 200;
    private static final HttpServer fakeS3 = startFakeS3();

    @LocalServerPort int port;
    @Value("${spring.datasource.url}") String datasourceUrl;
    @Autowired UsersRepository usersRepository;
    @Autowired RefreshTokenRepository refreshTokenRepository;
    @Autowired GroupRepository groupRepository;
    @Autowired GroupMemberRepository groupMemberRepository;
    @Autowired JwtProvider jwtProvider;
    @Autowired ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newHttpClient();
    private Users user;
    private String token;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("storage.endpoint", () -> "http://localhost:" + fakeS3.getAddress().getPort());
    }

    @AfterAll
    static void stopFakeS3() {
        fakeS3.stop(0);
    }

    @BeforeEach
    void setUp() {
        // 아래에서 전체 삭제를 하므로, H2 가 아니면 절대 진행하지 않는다
        assertThat(datasourceUrl).startsWith("jdbc:h2:mem:");
        groupMemberRepository.deleteAll();
        groupRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        usersRepository.deleteAll();
        stored.clear();
        storedTypes.clear();
        s3Status = 200;

        user = new Users();
        user.setUserEmail("moon@example.com");
        user.setRole("CUSTOMER");
        usersRepository.save(user);
        token = jwtProvider.createToken(user.getUserEmail(), user.getRole());
    }

    @Test
    void uploadedImageCanBeUsedForNewGroup() throws Exception {
        String path = uploadPath(PNG);
        assertThat(path).matches("groups/" + user.getUserId() + "/[0-9a-f-]{36}\\.png");
        assertThat(stored.get("/test/" + path)).isEqualTo(PNG);
        assertThat(storedTypes.get("/test/" + path)).isEqualTo("image/png");

        HttpResponse<String> res = create(body("test 그룹", "test를 위한 그룹", path));
        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode created = objectMapper.readTree(res.body());
        assertThat(created.get("groupImageUrl").asText()).contains("/test/" + path).contains("X-Amz-Signature=");

        Group group = groupRepository.findById(created.get("groupId").asLong()).orElseThrow();
        assertThat(group.getGroupName()).isEqualTo("test 그룹");
        assertThat(group.getDescription()).isEqualTo("test를 위한 그룹");
        // DB 에는 임시 주소가 아니라 path 만 남아야 한다
        assertThat(group.getGroupImagePath()).isEqualTo(path);

        assertThat(groupMemberRepository.findAll()).hasSize(1);
        GroupMember owner = groupMemberRepository.findAll().get(0);
        assertThat(owner.getRole()).isEqualTo(GroupRole.OWNER);
        assertThat(owner.getUser().getUserId()).isEqualTo(user.getUserId());
        assertThat(owner.getGroup().getGroupId()).isEqualTo(group.getGroupId());
    }

    @Test
    void groupWithoutImageIsCreated() throws Exception {
        // 지금 UI 가 보내는 것과 같은 요청
        HttpResponse<String> res = create("{\"groupName\":\"test 그룹\",\"groupDescription\":\"test를 위한 그룹\"}");
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(res.body()).get("groupImageUrl").isNull()).isTrue();
        assertThat(groupRepository.count()).isEqualTo(1);
    }

    @Test
    void invalidNameOrDescriptionIs400() throws Exception {
        assertError(create("{}"), 400);
        assertError(create(body("  ", "", "")), 400);
        assertError(create(body("가".repeat(101), "", "")), 400);
        assertError(create(body("이름", "가".repeat(501), "")), 400);
        assertThat(create(body("가".repeat(100), "가".repeat(500), "")).statusCode()).isEqualTo(200);
        assertThat(groupRepository.count()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "groups/999999/0b0e7a3e-4c0c-4f43-9d7a-0a4c1b1c2d3e.png",
            "https://example.com/image.png",
            "groups/{me}/../999999/0b0e7a3e-4c0c-4f43-9d7a-0a4c1b1c2d3e.png",
            "groups/{me}/0b0e7a3e-4c0c-4f43-9d7a-0a4c1b1c2d3e.svg"
    })
    void imagePathNotIssuedToUserIs400(String path) throws Exception {
        assertError(create(body("이름", "", path.replace("{me}", user.getUserId().toString()))), 400);
        assertThat(groupRepository.count()).isZero();
    }

    @Test
    void nonImageIsRejectedEvenWithImageNameAndType() throws Exception {
        assertError(upload("<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8), token), 400);
        assertError(upload(new byte[0], token), 400);
        assertThat(stored).isEmpty();
    }

    @Test
    void sizeLimitIs5MB() throws Exception {
        assertThat(upload(Arrays.copyOf(PNG, 5 * 1024 * 1024), token).statusCode()).isEqualTo(200);
        assertError(upload(Arrays.copyOf(PNG, 5 * 1024 * 1024 + 1), token), 413);
        assertError(upload(Arrays.copyOf(PNG, 8 * 1024 * 1024), token), 413);
        assertThat(stored).hasSize(1);
    }

    @Test
    void storageFailureIs502() throws Exception {
        s3Status = 403;
        assertError(upload(PNG, token), 502);
    }

    @Test
    void loginIsRequired() throws Exception {
        assertThat(upload(PNG, null).statusCode()).isEqualTo(401);
        assertThat(send(HttpRequest.newBuilder(uri("/v1/group/create"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"groupName\":\"a\"}"))).statusCode()).isEqualTo(401);
        assertThat(stored).isEmpty();
        assertThat(groupRepository.count()).isZero();
    }

    // ---------- helpers ----------

    private String uploadPath(byte[] data) throws Exception {
        HttpResponse<String> res = upload(data, token);
        assertThat(res.statusCode()).isEqualTo(200);
        return objectMapper.readTree(res.body()).get("path").asText();
    }

    private HttpResponse<String> upload(byte[] data, String token) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(data);
        body.write("\r\n--b--\r\n".getBytes(StandardCharsets.UTF_8));
        HttpRequest.Builder request = HttpRequest.newBuilder(uri("/v1/files/images"))
                .header("Content-Type", "multipart/form-data; boundary=b")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return send(request);
    }

    private HttpResponse<String> create(String json) throws Exception {
        return send(HttpRequest.newBuilder(uri("/v1/group/create"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(json)));
    }

    private String body(String name, String description, String path) throws Exception {
        return objectMapper.writeValueAsString(
                Map.of("groupName", name, "groupDescription", description, "groupImagePath", path));
    }

    private void assertError(HttpResponse<String> res, int status) throws Exception {
        assertThat(res.statusCode()).isEqualTo(status);
        assertThat(objectMapper.readTree(res.body()).get("message").asText()).containsPattern("[가-힣]");
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpServer startFakeS3() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                byte[] data = exchange.getRequestBody().readAllBytes();
                if (s3Status == 200 && "PUT".equals(exchange.getRequestMethod())) {
                    stored.put(exchange.getRequestURI().getPath(), data);
                    storedTypes.put(exchange.getRequestURI().getPath(),
                            exchange.getRequestHeaders().getFirst("Content-Type"));
                }
                exchange.getResponseHeaders().add("ETag", "\"test\"");
                exchange.sendResponseHeaders(s3Status, -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
