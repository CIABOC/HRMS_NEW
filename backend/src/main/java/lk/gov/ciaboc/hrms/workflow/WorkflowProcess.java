package lk.gov.ciaboc.hrms.workflow;

import jakarta.persistence.*;
import java.util.Arrays;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** A business process that needs approval. Modules register their processes; the approval paths are data. */
@Entity
@Getter
@Setter
public class WorkflowProcess {
    @Id
    private String code;
    private String name;
    private String category;
    /** Facts about a request that step conditions can test, one per line as "name|description". */
    private String attributes;
    /** Where the request is opened, with {id} standing for the request's id. */
    private String link;

    public record Attribute(String name, String description) {}

    public List<Attribute> attributeList() {
        if (attributes == null || attributes.isBlank()) return List.of();
        return Arrays.stream(attributes.split("\n")).map(String::strip).filter(s -> !s.isEmpty()).map(s -> {
            int bar = s.indexOf('|');
            return bar < 0 ? new Attribute(s, s) : new Attribute(s.substring(0, bar).strip(), s.substring(bar + 1).strip());
        }).toList();
    }

    public String linkTo(Long subjectId) {
        return link.replace("{id}", String.valueOf(subjectId));
    }
}
