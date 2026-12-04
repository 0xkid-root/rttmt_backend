package com.rttmt.modules.document.validation;

import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

import java.util.Locale;
import java.util.Set;

/**
 * Backend document validation: type, extension, size, empty, content/MIME
 * signature. Max 5 MB. PDF/PNG/JPG/JPEG/WEBP. Rejects path traversal in
 * filename. Does not trust original filename as path.
 */
public final class DocumentValidator {

    public static final long MAX_SIZE_BYTES = 5L * 1024 * 1024; // 5 MB
    public static final String INVALID_DOCUMENT = "INVALID_DOCUMENT";

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "png", "jpg", "jpeg", "webp");
    private static final Set<String> ALLOWED_MIME = Set.of(
            "application/pdf", "image/png", "image/jpeg", "image/webp");

    private DocumentValidator() {
    }

    public static void validate(MultipartFile file, byte[] content) {
        if (file == null || file.isEmpty() || content == null || content.length == 0) {
            throw new BusinessException(INVALID_DOCUMENT, "File is empty.", HttpStatus.BAD_REQUEST);
        }
        if (file.getSize() > MAX_SIZE_BYTES || content.length > MAX_SIZE_BYTES) {
            throw new BusinessException(INVALID_DOCUMENT, "File exceeds maximum size of 5 MB.", HttpStatus.BAD_REQUEST);
        }
        String original = file.getOriginalFilename();
        String ext = extension(original);
        if (ext == null || !ALLOWED_EXTENSIONS.contains(ext)) {
            throw new BusinessException(INVALID_DOCUMENT, "Unsupported file type. Allowed: PDF, PNG, JPG/JPEG, WEBP.", HttpStatus.BAD_REQUEST);
        }
        // no path traversal in original name
        if (original != null && (original.contains("..") || original.contains("/") || original.contains("\\"))) {
            throw new BusinessException(INVALID_DOCUMENT, "Invalid filename.", HttpStatus.BAD_REQUEST);
        }
        String mime = file.getContentType();
        // actual content signature check (not just declared MIME/extension)
        String detected = detectSignature(content, ext);
        if (!signatureMatches(ext, detected)) {
            throw new BusinessException(INVALID_DOCUMENT, "File content does not match its type (signature mismatch).", HttpStatus.BAD_REQUEST);
        }
        if (mime != null && !mime.isBlank() && !ALLOWED_MIME.contains(mime.toLowerCase(Locale.ROOT))) {
            throw new BusinessException(INVALID_DOCUMENT, "Unsupported content type.", HttpStatus.BAD_REQUEST);
        }
    }

    public static String extension(String name) {
        if (name == null) return null;
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return null;
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** Map extension to expected content family; `jpg`/`jpeg` -> jpeg. */
    public static String normalizedExt(String ext) {
        if ("jpg".equals(ext)) return "jpeg";
        return ext;
    }

    /** Detect magic bytes. */
    public static String detectSignature(byte[] b, String ext) {
        if (b.length >= 5 && b[0] == 0x25 && b[1] == 0x50 && b[2] == 0x44 && b[3] == 0x46 && b[4] == 0x2D) return "pdf"; // %PDF-
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) return "png"; // PNG
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "jpeg"; // JPEG
        if (b.length >= 12 && b[0] == 0x52 && b[1] == 0x49 && b[2] == 0x46 && b[3] == 0x46
                && b[8] == 0x57 && b[9] == 0x45 && b[10] == 0x42 && b[11] == 0x50) return "webp"; // RIFF....WEBP
        return "unknown";
    }

    public static boolean signatureMatches(String ext, String detected) {
        String want = normalizedExt(ext);
        return switch (want) {
            case "pdf" -> "pdf".equals(detected);
            case "png" -> "png".equals(detected);
            case "jpeg" -> "jpeg".equals(detected);
            case "webp" -> "webp".equals(detected);
            default -> false;
        };
    }
}
