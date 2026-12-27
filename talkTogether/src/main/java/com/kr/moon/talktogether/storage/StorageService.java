package com.kr.moon.talktogether.storage;

import com.kr.moon.talktogether.global.ApiException;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.http.Method;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class StorageService {

    private static final Logger log = LoggerFactory.getLogger(StorageService.class);
    private static final String UUID_PATTERN = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";

    private final MinioClient minioClient;

    @Value("${storage.bucket}")
    private String bucket;

    public StorageService(MinioClient minioClient) {
        this.minioClient = minioClient;
    }

    /** 이미지를 올리고 path(groups/{userId}/{uuid}.{확장자})를 돌려준다. 최대 크기는 application.yml 에서 제한한다. */
    public String uploadImage(MultipartFile file, Long userId) throws IOException {
        byte[] data = file.getBytes();
        ImageType type = ImageType.detect(data);
        if (type == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "JPG, PNG, WebP 이미지만 올릴 수 있습니다.");
        }

        String path = "groups/%d/%s.%s".formatted(userId, UUID.randomUUID(), type.extension);
        try {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(path)
                    .stream(new ByteArrayInputStream(data), data.length, -1)
                    .contentType(type.contentType)
                    .build());
        } catch (Exception e) {
            log.error("이미지 업로드 실패: {}", path, e);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "이미지를 저장하지 못했습니다. 잠시 후 다시 시도해 주세요.");
        }
        return path;
    }

    /** uploadImage 가 이 사용자에게 만들어 준 형태의 path 인지 확인한다. */
    public boolean isImagePathOf(String path, Long userId) {
        return path.matches("groups/" + userId + "/" + UUID_PATTERN + "\\.(jpg|png|webp)");
    }

    /** 버킷을 공개하지 않고 이미지를 보여주기 위한 1시간짜리 임시 주소. path 가 없으면 null */
    public String getImageUrl(String path) {
        if (path == null) return null;
        try {
            return minioClient.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.GET)
                    .bucket(bucket)
                    .object(path)
                    .expiry(1, TimeUnit.HOURS)
                    .build());
        } catch (Exception e) {
            // 이미지 주소를 못 만들어도 나머지 정보는 보여줄 수 있어야 한다
            log.error("이미지 주소 생성 실패: {}", path, e);
            return null;
        }
    }
}
