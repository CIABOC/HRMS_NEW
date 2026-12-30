package lk.gov.ciaboc.hrms.security;

/**
 * What the code checks. The CIABOC SSO gives them: administrators define roles there, as bundles of these permissions,
 * under the codes from {@link #code()} (SRS 3.4.2, 3.4.3).
 * A unit-scoped permission can be granted for one organizational unit and the units below it (SRS 3.4.4); the others
 * concern the whole Commission and are only granted by assignments that are not limited to a unit.
 */
public enum Permission {
    ORG_VIEW("Organization", "View", "View the structure, posts, cadre and the employees of the units in scope", true),
    ORG_EDIT("Organization", "Edit", "Prepare and submit organization structure changes", false),
    ORG_APPROVE("Organization", "Approve", "Approve or reject structure changes", false),
    ESTABLISHMENT_EDIT("Establishment", "Edit", "Register employees and record appointments, transfers and acting", true),
    ESTABLISHMENT_EXCEPTION("Establishment", "Approve", "Record an appointment beyond the approved cadre, with a reason", true),
    CADRE_EDIT("Cadre", "Edit", "Prepare and submit cadre change requests", true),
    CADRE_APPROVE("Cadre", "Approve", "Approve or reject cadre change requests", true),
    CADRE_EXCEPTION_APPROVE("Cadre", "Approve", "Approve a cadre reduction below the filled posts", true),
    PERSON_VIEW("Personal files", "View", "View personal files of the people in scope", true),
    PERSON_EDIT("Personal files", "Edit", "Create and update personal files and their documents", true),
    PERSON_RESTRICTED("Personal files", "View", "View and file restricted documents, such as medical reports and disciplinary orders, of the people in scope", true),
    PERSON_FORM_ADMIN("Personal files", "Configure", "Change the personal data sheet questions and the document checklist", false),
    PERFORMANCE_CONFIGURE("Performance", "Configure", "Maintain KPIs, criteria, KPI sets, scoring rules, periods and objectives", false),
    PERFORMANCE_MANAGE("Performance", "Edit", "Open appraisals, see the appraisals of the units in scope and prepare increment and promotion assessments", true),
    PERFORMANCE_DECIDE("Performance", "Approve", "Decide appeals and salary increment recommendations as the competent authority", true),
    RECRUITMENT_MANAGE("Recruitment", "Edit", "Prepare and publish job adverts, and review applications and applicants' CVs", false),
    RECRUITMENT_APPROVE("Recruitment", "Approve", "Approve job adverts and schemes of recruitment", false),
    VACANCY_CONFIGURE("Recruitment", "Configure", "Set the vacancy alert lead times, the retirement age and who receives vacancy alerts", false),
    MASTER_EDIT("Reference data", "Configure", "Maintain reference lists", false),
    WORKFLOW_ADMIN("Workflow", "Configure", "Configure approval workflows and manage everyone's delegations", false),
    EXPORT("Reports", "Export", "Export reports to CSV", false),
    AUDIT_VIEW("Audit", "View", "View the audit trail", false),
    USER_ADMIN("Users", "Configure", "Link people to their employee records, set their official email and limit them to organizational units", false);

    private final String module;
    private final String action;
    private final String description;
    private final boolean unitScoped;

    Permission(String module, String action, String description, boolean unitScoped) {
        this.module = module;
        this.action = action;
        this.description = description;
        this.unitScoped = unitScoped;
    }

    public String module() {
        return module;
    }

    public String action() {
        return action;
    }

    public String description() {
        return description;
    }

    public boolean unitScoped() {
        return unitScoped;
    }

    /** The code of the permission in the SSO, for example org.view or cadre.exception_approve. */
    public String code() {
        return name().toLowerCase(java.util.Locale.ROOT).replaceFirst("_", ".");
    }

    /** The permission with this code in the SSO, if the HRMS knows it. */
    public static java.util.Optional<Permission> fromCode(String code) {
        return java.util.Arrays.stream(values()).filter(p -> p.code().equals(code)).findFirst();
    }

    /** Authority that marks a permission held only within the given unit (and the units below it). */
    public String inUnit(Long unitId) {
        return "UNIT:" + name() + ":" + unitId;
    }
}
