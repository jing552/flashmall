package com.flashmall.common.file;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.config.UploadProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class EvidenceStorageService {

    private static final Map<String, String> CONTENT_TYPE_EXTENSIONS = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp",
            "image/gif", "gif");
    private final UploadProperties properties;

    public EvidenceStorageService(UploadProperties properties) {
        this.properties = properties;
    }

    public String storeEvidence(MultipartFile file) {
        return store(file, "evidence", "凭证图片");
    }

    public String storeImage(MultipartFile file) {
        return store(file, "images", "图片");
    }

    private String store(MultipartFile file, String folder, String label) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择要上传的" + label);
        }
        if (file.getSize() > properties.maxSizeBytes()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, label + "大小不能超过 5MB");
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        String extension = CONTENT_TYPE_EXTENSIONS.get(contentType);
        if (extension == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, label + "仅支持 JPG、PNG、WEBP 或 GIF 格式");
        }
        Path directory = uploadDirectory(folder);
        String filename = UUID.randomUUID().toString().replace("-", "") + "." + extension;
        try {
            Files.createDirectories(directory);
            file.transferTo(directory.resolve(filename));
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, label + "上传失败，请稍后重试");
        }
        return "/api/uploads/" + folder + "/" + filename;
    }

    public Path evidenceDirectory() {
        return uploadDirectory("evidence");
    }

    public Path imagesDirectory() {
        return uploadDirectory("images");
    }

    private Path uploadDirectory(String folder) {
        return Paths.get(properties.dir()).toAbsolutePath().normalize().resolve(folder);
    }
}
