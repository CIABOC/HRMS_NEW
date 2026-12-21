package lk.gov.ciaboc.hrms.common;

import java.util.Locale;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** Turns a scanned page (PNG or JPEG) into a one-page A4 PDF, so documents that must be PDF can still be scanned. */
public final class ImagePdf {

    private static final double A4_SHORT = 595.28;
    private static final double A4_LONG = 841.89;

    private ImagePdf() {}

    public static boolean isPdf(byte[] c) {
        return c.length >= 5 && c[0] == '%' && c[1] == 'P' && c[2] == 'D' && c[3] == 'F' && c[4] == '-';
    }

    public static byte[] fromImage(byte[] image) {
        BufferedImage src;
        try {
            src = ImageIO.read(new ByteArrayInputStream(image));
        } catch (IOException e) {
            src = null;
        }
        if (src == null) throw new BusinessException("The file is not a PDF and could not be read as a scanned image. Upload a PDF, PNG or JPEG.");
        // JPEG inside the PDF keeps the file small; transparency is flattened onto white paper.
        BufferedImage rgb = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
        g.drawImage(src, 0, 0, null);
        g.dispose();
        byte[] jpeg = jpeg(rgb);

        boolean landscape = rgb.getWidth() > rgb.getHeight();
        double pageW = landscape ? A4_LONG : A4_SHORT;
        double pageH = landscape ? A4_SHORT : A4_LONG;
        double scale = Math.min(pageW / rgb.getWidth(), pageH / rgb.getHeight());
        double w = rgb.getWidth() * scale;
        double h = rgb.getHeight() * scale;
        String draw = String.format(Locale.ROOT, "q %.2f 0 0 %.2f %.2f %.2f cm /Im0 Do Q", w, h, (pageW - w) / 2, (pageH - h) / 2);

        Writer pdf = new Writer();
        pdf.object("<< /Type /Catalog /Pages 2 0 R >>");
        pdf.object("<< /Type /Pages /Kids [3 0 R] /Count 1 >>");
        pdf.object(String.format(Locale.ROOT, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %.2f %.2f] /Resources << /XObject << /Im0 4 0 R >> >> /Contents 5 0 R >>",
                pageW, pageH));
        pdf.stream(String.format(Locale.ROOT, "<< /Type /XObject /Subtype /Image /Width %d /Height %d /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length %d >>",
                rgb.getWidth(), rgb.getHeight(), jpeg.length), jpeg);
        byte[] content = draw.getBytes(StandardCharsets.US_ASCII);
        pdf.stream(String.format(Locale.ROOT, "<< /Length %d >>", content.length), content);
        return pdf.finish();
    }

    private static byte[] jpeg(BufferedImage img) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam p = writer.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(0.85f);
            writer.write(null, new IIOImage(img, null, null), p);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    /** Just enough of the PDF file format for one page with one image. */
    private static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final List<Integer> offsets = new ArrayList<>();

        Writer() {
            ascii("%PDF-1.4\n%âãÏÓ\n");
        }

        void object(String body) {
            offsets.add(out.size());
            ascii((offsets.size()) + " 0 obj\n" + body + "\nendobj\n");
        }

        void stream(String dict, byte[] data) {
            offsets.add(out.size());
            ascii((offsets.size()) + " 0 obj\n" + dict + "\nstream\n");
            out.writeBytes(data);
            ascii("\nendstream\nendobj\n");
        }

        byte[] finish() {
            int xref = out.size();
            StringBuilder b = new StringBuilder("xref\n0 " + (offsets.size() + 1) + "\n0000000000 65535 f \n");
            offsets.forEach(o -> b.append(String.format(Locale.ROOT, "%010d 00000 n \n", o)));
            b.append("trailer\n<< /Size ").append(offsets.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
            ascii(b.toString());
            return out.toByteArray();
        }

        private void ascii(String s) {
            out.writeBytes(s.getBytes(StandardCharsets.ISO_8859_1));
        }
    }
}
