package com.kr.moon.talktogether.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kr.moon.talktogether.auth.entity.RefreshToken;
import com.kr.moon.talktogether.auth.repository.RefreshTokenRepository;
import com.kr.moon.talktogether.user.entity.Users;
import com.kr.moon.talktogether.user.repository.UsersRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 HTTP 로 인증 API 계약을 확인한다.
 * (MockMvc 는 /error 재전송을 하지 않아 "예외가 본문 없는 401 로 바뀌는" 문제를 잡지 못한다)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("h2test")
class AuthApiTests {

    private static final String EMAIL = "moon@example.com";
    private static final String PASSWORD = "test-pass-1";
    private static final String REGISTER_BODY = registerBody("문", EMAIL, PASSWORD);

    @LocalServerPort int port;
    @Value("${spring.datasource.url}") String datasourceUrl;
    @Autowired UsersRepository usersRepository;
    @Autowired RefreshTokenRepository refreshTokenRepository;
    @Autowired JwtProvider jwtProvider;
    @Autowired JwtAuthFilter jwtAuthFilter;
    @Autowired ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void cleanDatabase() {
        // 아래에서 전체 삭제를 하므로, H2 가 아니면 절대 진행하지 않는다
        assertThat(datasourceUrl).startsWith("jdbc:h2:mem:");
        refreshTokenRepository.deleteAll();
        usersRepository.deleteAll();
    }

    // ---------- register ----------

    @Test
    void registerReturnsUserWithoutPassword() throws Exception {
        HttpResponse<String> res = post("/v1/auth/register", REGISTER_BODY);

        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode user = json(res).get("userInfo");
        assertThat(user.get("userId").isNumber()).isTrue();
        assertThat(user.get("userEmail").asText()).isEqualTo(EMAIL);
        assertThat(user.get("userName").asText()).isEqualTo("문");
        assertThat(user.get("role").asText()).isEqualTo("CUSTOMER");
        assertThat(user.has("password")).isFalse();
        // 응답에서만 빠지고 DB 에는 해시로 저장돼야 한다
        assertThat(usersRepository.findUserByUserEmail(EMAIL).getPassword()).startsWith("$2");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"userEmail\":\"a@example.com\",\"password\":\"p\"}",
            "{\"name\":\"a\",\"password\":\"p\"}",
            "{\"name\":\"a\",\"userEmail\":\"a@example.com\"}",
            "{\"name\":\" \",\"userEmail\":\"a@example.com\",\"password\":\"p\"}",
            "{\"name\":\"a\",\"userEmail\":\"\",\"password\":\"p\"}",
            "{\"name\":\"a\",\"userEmail\":\"a@example.com\",\"password\":\"  \"}",
            "{not json"
    })
    void registerWithMissingFieldIs400(String body) throws Exception {
        assertError(post("/v1/auth/register", body), 400);
        assertThat(usersRepository.count()).isZero();
    }

    @Test
    void registerWithDuplicateEmailIs409() throws Exception {
        register();
        assertError(post("/v1/auth/register", REGISTER_BODY), 409);
        assertThat(usersRepository.count()).isEqualTo(1);
    }

    @Test
    void registerCannotGrantAdmin() throws Exception {
        String body = REGISTER_BODY.replace("}", ",\"admin\":true,\"isAdmin\":true,\"role\":\"ADMIN\"}");

        assertThat(post("/v1/auth/register", body).statusCode()).isEqualTo(200);
        assertThat(usersRepository.findUserByUserEmail(EMAIL).getRole()).isEqualTo("CUSTOMER");
    }

    // ---------- 사용자 목록 ----------

    @Test
    void userListRequiresAdmin() throws Exception {
        register();
        String token = login().get("accessToken").asText();

        assertThat(send(request("/v1/users").GET().build()).statusCode()).isEqualTo(401);
        HttpResponse<String> asCustomer = getWithToken("/v1/users", token);
        assertThat(asCustomer.statusCode()).isEqualTo(403);
        assertThat(asCustomer.body()).doesNotContain(EMAIL);
    }

    @Test
    void userListForAdminDoesNotExposePassword() throws Exception {
        register();
        Users admin = usersRepository.findUserByUserEmail(EMAIL);
        admin.setRole("ADMIN");
        usersRepository.save(admin);
        HttpResponse<String> res = getWithToken("/v1/users", login().get("accessToken").asText());

        assertThat(res.statusCode()).isEqualTo(200);
        JsonNode user = json(res).get("userList").get(0);
        assertThat(user.get("userEmail").asText()).isEqualTo(EMAIL);
        assertThat(user.has("password")).isFalse();
    }

    // ---------- login ----------

    @Test
    void loginReturnsUsableTokens() throws Exception {
        register();
        JsonNode tokens = login();

        assertThat(jwtProvider.getUsernameFromToken(tokens.get("accessToken").asText())).isEqualTo(EMAIL);
        assertThat(refreshTokenRepository.findByToken(tokens.get("refreshToken").asText())).isPresent();
    }

    @Test
    void unknownEmailAndWrongPasswordAreTheSame401() throws Exception {
        register();
        HttpResponse<String> unknown = post("/v1/auth/login", loginBody("nobody@example.com", PASSWORD));
        HttpResponse<String> wrong = post("/v1/auth/login", loginBody(EMAIL, "wrong"));

        assertError(unknown, 401);
        assertError(wrong, 401);
        assertThat(wrong.body()).isEqualTo(unknown.body());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"password\":\"p\"}",
            "{\"userEmail\":\"moon@example.com\"}",
            "{\"userEmail\":\" \",\"password\":\"p\"}",
            "{\"userEmail\":\"moon@example.com\",\"password\":\"\"}"
    })
    void loginWithMissingFieldIs400(String body) throws Exception {
        assertError(post("/v1/auth/login", body), 400);
    }

    // ---------- refresh ----------

    @Test
    void refreshRotatesAndReturnedTokenWorksAgain() throws Exception {
        register();
        String first = login().get("refreshToken").asText();

        HttpResponse<String> res = post("/v1/auth/refresh", refreshBody(first));
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(jwtProvider.getUsernameFromToken(json(res).get("accessToken").asText())).isEqualTo(EMAIL);
        String second = json(res).get("refreshToken").asText();
        assertThat(second).isNotEqualTo(first);

        assertThat(post("/v1/auth/refresh", refreshBody(second)).statusCode()).isEqualTo(200);
        assertError(post("/v1/auth/refresh", refreshBody(first)), 401);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"refreshToken\":\"unknown\"}", "{}"})
    void refreshWithInvalidTokenIs401(String body) throws Exception {
        assertError(post("/v1/auth/refresh", body), 401);
    }

    @Test
    void refreshWithExpiredTokenIs401AndDeletesIt() throws Exception {
        register();
        Users user = usersRepository.findUserByUserEmail(EMAIL);
        refreshTokenRepository.save(
                new RefreshToken(user, "expired-token", new Date(System.currentTimeMillis() - 1000)));

        assertError(post("/v1/auth/refresh", refreshBody("expired-token")), 401);
        assertThat(refreshTokenRepository.findByToken("expired-token")).isEmpty();
    }

    // ---------- logout ----------

    @Test
    void logoutReturnsEmpty200AndInvalidatesToken() throws Exception {
        register();
        String token = login().get("refreshToken").asText();

        HttpResponse<String> res = post("/v1/auth/logout", refreshBody(token));
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.body()).isEmpty();
        assertError(post("/v1/auth/refresh", refreshBody(token)), 401);
    }

    @Test
    void logoutWithInvalidTokenIs401() throws Exception {
        assertError(post("/v1/auth/logout", refreshBody("unknown")), 401);
    }

    // ---------- 삭제된 사용자의 토큰 ----------

    @Test
    void tokenOfDeletedUserDoesNotBreakPublicEndpoints() throws Exception {
        String staleToken = jwtProvider.createToken("deleted@example.com", "CUSTOMER");

        assertThat(postWithToken("/v1/auth/register", REGISTER_BODY, staleToken).statusCode()).isEqualTo(200);
        assertThat(postWithToken("/v1/auth/login", loginBody(EMAIL, PASSWORD), staleToken).statusCode()).isEqualTo(200);
    }

    @Test
    void protectedEndpointRejectsTokenOfDeletedUser() throws Exception {
        String staleToken = jwtProvider.createToken("deleted@example.com", "CUSTOMER");
        assertThat(getWithToken("/v1/protected-probe", staleToken).statusCode()).isEqualTo(401);
    }

    @Test
    void filterStillAuthenticatesExistingUser() throws Exception {
        register();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + login().get("accessToken").asText());
        try {
            jwtAuthFilter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
            assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo(EMAIL);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    // ---------- 에러 상태 코드가 401 로 바뀌지 않는지 ----------

    @Test
    void errorsKeepTheirOriginalStatus() throws Exception {
        register();
        String token = login().get("accessToken").asText();

        assertThat(getWithToken("/v1/no-such-path", token).statusCode()).isEqualTo(404);
        assertThat(send(request("/v1/auth/login").GET().build()).statusCode()).isEqualTo(405);
        HttpRequest plainText = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/auth/login"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("x")).build();
        assertThat(send(plainText).statusCode()).isEqualTo(415);
    }

    @Test
    void unexpectedErrorIs500WithoutDetails() throws Exception {
        // 같은 이메일이 두 건이면 조회에서 예상하지 못한 예외가 난다
        register();
        Users duplicate = new Users();
        duplicate.setUserEmail(EMAIL);
        usersRepository.save(duplicate);

        HttpResponse<String> res = post("/v1/auth/login", loginBody(EMAIL, PASSWORD));
        assertThat(res.statusCode()).isEqualTo(500);
        assertThat(res.body()).doesNotContain("Exception", EMAIL);
    }

    @Test
    void openingErrorDispatchDoesNotOpenProtectedPaths() throws Exception {
        assertThat(send(request("/v1/no-such-path").GET().build()).statusCode()).isEqualTo(401);
        assertThat(send(request("/v1/group/create")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build()).statusCode()).isEqualTo(401);
    }

    // ---------- helpers ----------

    private void register() throws Exception {
        assertThat(post("/v1/auth/register", REGISTER_BODY).statusCode()).isEqualTo(200);
    }

    private JsonNode login() throws Exception {
        HttpResponse<String> res = post("/v1/auth/login", loginBody(EMAIL, PASSWORD));
        assertThat(res.statusCode()).isEqualTo(200);
        return json(res);
    }

    private void assertError(HttpResponse<String> res, int status) throws Exception {
        assertThat(res.statusCode()).isEqualTo(status);
        assertThat(res.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
        assertThat(json(res).get("message").asText()).containsPattern("[가-힣]");
    }

    private JsonNode json(HttpResponse<String> res) throws Exception {
        return objectMapper.readTree(res.body());
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return send(request(path).POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    private HttpResponse<String> postWithToken(String path, String body, String token) throws Exception {
        return send(request(path).header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    private HttpResponse<String> getWithToken(String path, String token) throws Exception {
        return send(request(path).header("Authorization", "Bearer " + token).GET().build());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json");
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String registerBody(String name, String email, String password) {
        return "{\"name\":\"%s\",\"userEmail\":\"%s\",\"password\":\"%s\"}".formatted(name, email, password);
    }

    private static String loginBody(String email, String password) {
        return "{\"userEmail\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }

    private static String refreshBody(String token) {
        return "{\"refreshToken\":\"%s\"}".formatted(token);
    }
}
