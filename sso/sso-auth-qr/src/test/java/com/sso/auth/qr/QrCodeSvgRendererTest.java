package com.sso.auth.qr;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QrCodeSvgRendererTest {

    @Test
    void toSvgGeneratesValidSvgWithFinderPatterns() {
        String payload = "sso://qr-login?qrId=123e4567-e89b-12d3-a456-426614174000";
        String svg = QrCodeSvgRenderer.toSvg(payload, 200);

        assertThat(svg).startsWith("<svg xmlns=\"http://www.w3.org/2000/svg\"");
        assertThat(svg).endsWith("</svg>");
        assertThat(svg).contains("width=\"200\" height=\"200\"");
        // Version 4 (56 bytes at ECC-M) => 33x33 + 8 quiet zone = 41x41 viewBox
        assertThat(svg).contains("viewBox=\"0 0 41 41\"");
        assertThat(svg).contains("<path d=\"");
    }

    @Test
    void toDataUriEncodesBase64Svg() {
        String payload = "sso://qr-login?qrId=test-qr-id";
        String dataUri = QrCodeSvgRenderer.toDataUri(payload, 180);

        assertThat(dataUri).startsWith("data:image/svg+xml;base64,");
        String base64 = dataUri.substring("data:image/svg+xml;base64,".length());
        String decoded = new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8);
        assertThat(decoded).startsWith("<svg ").endsWith("</svg>");
    }

    @Test
    void toSvgRejectsBlankInput() {
        assertThatThrownBy(() -> QrCodeSvgRenderer.toSvg("", 200))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QrCodeSvgRenderer.toSvg(null, 200))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
