package com.rttmt.modules.document;

import com.rttmt.modules.document.validation.DocumentValidator;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentValidatorTest {

    byte[] PDF = "%PDF-1.4 sample".getBytes(StandardCharsets.ISO_8859_1);
    byte[] PNG = new byte[]{(byte)0x89,0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A,0,0,0,0};
    byte[] JPEG = new byte[]{(byte)0xFF,(byte)0xD8,(byte)0xFF,(byte)0xE0,0,0,0,0};
    byte[] WEBP = new byte[]{0x52,0x49,0x46,0x46,0,0,0,0,0x57,0x45,0x42,0x50};

    @Test
    @DisplayName("Successful PDF / PNG / JPG / JPEG / WEBP (extension + MIME + signature)")
    void validTypes() {
        assertThatNoException().isThrownBy(() -> DocumentValidator.validate(new MockMultipartFile("file","a.pdf","application/pdf",PDF), PDF));
        assertThatNoException().isThrownBy(() -> DocumentValidator.validate(new MockMultipartFile("file","a.png","image/png",PNG), PNG));
        assertThatNoException().isThrownBy(() -> DocumentValidator.validate(new MockMultipartFile("file","a.jpg","image/jpeg",JPEG), JPEG));
        assertThatNoException().isThrownBy(() -> DocumentValidator.validate(new MockMultipartFile("file","a.jpeg","image/jpeg",JPEG), JPEG));
        assertThatNoException().isThrownBy(() -> DocumentValidator.validate(new MockMultipartFile("file","a.webp","image/webp",WEBP), WEBP));
    }

    @Test
    @DisplayName("Unsupported type, empty file, >5MB, MIME/signature mismatch, traversal rejected")
    void invalid() {
        // unsupported extension
        assertThatThrownBy(() -> DocumentValidator.validate(new MockMultipartFile("file","a.txt","text/plain","x".getBytes()), "x".getBytes())).isInstanceOf(BusinessException.class);
        // empty
        assertThatThrownBy(() -> DocumentValidator.validate(new MockMultipartFile("file","a.pdf","application/pdf",new byte[0]), new byte[0])).isInstanceOf(BusinessException.class);
        // >5MB
        byte[] big = new byte[5*1024*1024+1]; System.arraycopy(PDF,0,big,0,PDF.length);
        assertThatThrownBy(() -> DocumentValidator.validate(new MockMultipartFile("file","a.pdf","application/pdf",big), big)).isInstanceOf(BusinessException.class);
        // signature mismatch (declared pdf but PNG bytes)
        assertThatThrownBy(() -> DocumentValidator.validate(new MockMultipartFile("file","a.pdf","application/pdf",PNG), PNG)).isInstanceOf(BusinessException.class);
        // path traversal in original name
        assertThatThrownBy(() -> DocumentValidator.validate(new MockMultipartFile("file","../a.pdf","application/pdf",PDF), PDF)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("max size 5MB; detect magic bytes")
    void sizeAndMagic() {
        assertThat(DocumentValidator.MAX_SIZE_BYTES).isEqualTo(5L*1024*1024);
        assertThat(DocumentValidator.detectSignature(PDF, "pdf")).isEqualTo("pdf");
        assertThat(DocumentValidator.detectSignature(PNG, "png")).isEqualTo("png");
        assertThat(DocumentValidator.detectSignature(JPEG, "jpg")).isEqualTo("jpeg");
        assertThat(DocumentValidator.detectSignature(WEBP, "webp")).isEqualTo("webp");
    }

    @Test
    @DisplayName("Size boundaries: 1 MB and exactly 5 MB accepted; 5 MB + 1 byte rejected")
    void sizeBoundaries() {
        byte[] oneMb = new byte[1024 * 1024];
        System.arraycopy(PNG, 0, oneMb, 0, PNG.length);
        byte[] fiveMb = new byte[5 * 1024 * 1024];
        System.arraycopy(PNG, 0, fiveMb, 0, PNG.length);

        assertThatNoException().isThrownBy(() ->
                DocumentValidator.validate(new MockMultipartFile("file", "one.png", "image/png", oneMb), oneMb));
        assertThatNoException().isThrownBy(() ->
                DocumentValidator.validate(new MockMultipartFile("file", "five.png", "image/png", fiveMb), fiveMb));

        byte[] tooBig = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy(PNG, 0, tooBig, 0, PNG.length);
        assertThatThrownBy(() ->
                DocumentValidator.validate(new MockMultipartFile("file", "big.png", "image/png", tooBig), tooBig))
                .isInstanceOf(BusinessException.class);
    }
}
