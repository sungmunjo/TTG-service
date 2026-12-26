package com.kr.moon.talktogether.auth.service;

import com.kr.moon.talktogether.auth.JwtProvider;
import com.kr.moon.talktogether.auth.entity.RefreshToken;
import com.kr.moon.talktogether.auth.exception.AuthException;
import com.kr.moon.talktogether.auth.model.LoginRequest;
import com.kr.moon.talktogether.auth.model.LoginResponse;
import com.kr.moon.talktogether.auth.repository.RefreshTokenRepository;
import com.kr.moon.talktogether.user.entity.Users;
import com.kr.moon.talktogether.user.repository.UsersRepository;
import com.kr.moon.talktogether.auth.model.RegisterRequest;
import com.kr.moon.talktogether.auth.model.RegisterResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Date;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final UsersRepository usersRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtProvider jwtProvider;
    private final BCryptPasswordEncoder passwordEncoder;

    public RegisterResponse register(RegisterRequest input) {
        requireText(input.getName(), "이름을 입력해 주세요.");
        requireText(input.getUserEmail(), "이메일을 입력해 주세요.");
        requireText(input.getPassword(), "비밀번호를 입력해 주세요.");
        if (usersRepository.existsByUserEmail(input.getUserEmail())) {
            throw new AuthException(HttpStatus.CONFLICT, "이미 가입된 이메일입니다.");
        }

        RegisterResponse output = new RegisterResponse();

        Users user = new Users();
        user.setUserEmail(input.getUserEmail());
        user.setUserName(input.getName());
        user.setPassword(passwordEncoder.encode(input.getPassword()));
        // 공개 API 이므로 권한은 요청 값으로 받지 않는다
        user.setRole("CUSTOMER");
        usersRepository.save(user);

        output.setUserInfo(user);
        return output;
    }

    @Transactional
    public LoginResponse login(LoginRequest input) {
        requireText(input.userEmail(), "이메일을 입력해 주세요.");
        requireText(input.password(), "비밀번호를 입력해 주세요.");

        Users user = usersRepository.findUserByUserEmail(input.userEmail());
        // 어느 쪽이 틀렸는지 알려주면 가입된 이메일을 알아낼 수 있으므로 같은 메시지를 쓴다
        if (user == null || !passwordEncoder.matches(input.password(), user.getPassword())) {
            throw new AuthException(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다.");
        }

        // 기존 토큰 삭제 (단일 로그인 유지 시) — 멀티 기기 허용하려면 이 줄 제거
        refreshTokenRepository.deleteByUser(user);

        String rawToken = jwtProvider.createRefreshToken();
        Date expiresAt = jwtProvider.getRefreshTokenExpiresAt();
        refreshTokenRepository.save(new RefreshToken(user, rawToken, expiresAt));

        LoginResponse output = new LoginResponse();
        output.setAccessToken(jwtProvider.createToken(user.getUserEmail(), user.getRole()));
        output.setRefreshToken(rawToken);
        return output;
    }

    // 만료된 토큰 삭제가 예외 때문에 롤백되지 않도록 한다
    @Transactional(noRollbackFor = AuthException.class)
    public LoginResponse refresh(String token) {
        RefreshToken refreshToken = refreshTokenRepository.findByToken(token)
                .orElseThrow(() -> invalidRefreshToken());

        if (refreshToken.getExpiresAt().before(new Date())) {
            refreshTokenRepository.delete(refreshToken);
            throw invalidRefreshToken();
        }

        // Refresh Token Rotation
        String newRawToken = jwtProvider.createRefreshToken();
        refreshToken.setToken(newRawToken);
        refreshToken.setExpiresAt(jwtProvider.getRefreshTokenExpiresAt());
        refreshTokenRepository.save(refreshToken);

        Users user = refreshToken.getUser();
        LoginResponse output = new LoginResponse();
        output.setAccessToken(jwtProvider.createToken(user.getUserEmail(), user.getRole()));
        output.setRefreshToken(newRawToken);
        return output;
    }

    @Transactional
    public void logout(String token) {
        RefreshToken refreshToken = refreshTokenRepository.findByToken(token)
                .orElseThrow(() -> invalidRefreshToken());
        refreshTokenRepository.delete(refreshToken);
    }

    private static void requireText(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new AuthException(HttpStatus.BAD_REQUEST, message);
        }
    }

    private static AuthException invalidRefreshToken() {
        return new AuthException(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다. 다시 로그인해 주세요.");
    }
}
