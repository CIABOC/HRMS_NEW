package lk.gov.ciaboc.hrms.person;

import java.util.List;
import java.util.Map;

/**
 * The answers on a data sheet, keyed by the form's field codes. A table row that stands for a person (a spouse or
 * dependant) also carries that person's id under "personId".
 */
public record FileData(Map<String, String> fields, Map<String, List<Map<String, String>>> tables) {
    public static final String PERSON_ID = "personId";

    public FileData {
        fields = fields == null ? Map.of() : fields;
        tables = tables == null ? Map.of() : tables;
    }
}
