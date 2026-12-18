package lk.gov.ciaboc.hrms.common;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

public final class Csv {

    private Csv() {}

    public static ResponseEntity<byte[]> file(String fileName, List<String> header, List<List<?>> rows) {
        // Byte-order mark so that Excel reads Sinhala and Tamil text correctly.
        StringBuilder out = new StringBuilder("﻿");
        line(out, header);
        rows.forEach(r -> line(out, r));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void line(StringBuilder out, List<?> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) out.append(',');
            out.append(cell(cells.get(i)));
        }
        out.append("\r\n");
    }

    static String cell(Object value) {
        if (value == null) return "";
        String s = value.toString();
        // Text that a spreadsheet would run as a formula is neutralized.
        if (value instanceof String && !s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return s.matches("(?s).*[\",\\r\\n].*") ? '"' + s.replace("\"", "\"\"") + '"' : s;
    }
}
