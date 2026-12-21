package lk.gov.ciaboc.hrms.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ImagePdfTest {

    private static byte[] image(int w, int h, String format) throws Exception {
        BufferedImage img = new BufferedImage(w, h, format.equals("png") ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        img.setRGB(1, 1, 0xFF123456);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    @Test
    void aScannedPageBecomesASinglePagePdf() throws Exception {
        for (String format : new String[] {"png", "jpg"}) {
            byte[] pdf = ImagePdf.fromImage(image(1240, 1754, format));
            String text = new String(pdf, StandardCharsets.ISO_8859_1);
            assertThat(ImagePdf.isPdf(pdf)).isTrue();
            assertThat(text).contains("/Type /Page").contains("/DCTDecode").contains("startxref");
            assertThat(text.stripTrailing()).endsWith("%%EOF");
            // Portrait scans go on a portrait A4 page.
            assertThat(text).contains("595");
        }
    }

    @Test
    void aPdfIsRecognised() {
        assertThat(ImagePdf.isPdf("%PDF-1.4 x".getBytes(StandardCharsets.US_ASCII))).isTrue();
        assertThat(ImagePdf.isPdf(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})).isFalse();
    }
}
