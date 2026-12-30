
### For development

Needs Java 21, Maven, Node 24 and PostgreSQL 14 or later. Create an empty database that the `hrms` user owns:

```sql
CREATE ROLE hrms LOGIN PASSWORD '...';   -- skip if the role already exists
CREATE DATABASE ciaboc_establishment OWNER hrms;
```

Then, in PowerShell, in two terminals. `HRMS_DB_PASSWORD` is required: the application has no built-in database password.

```powershell
cd backend
$env:HRMS_DB_PASSWORD = '...'
$env:SPRING_PROFILES_ACTIVE = 'demo'     # leave out for an empty system
mvn spring-boot:run
```

```powershell
cd frontend
npm install
npm run dev
```

Open http://localhost:5001. The tables are created on the first start. API documentation is at `/api/docs` once you are signed in.

### Trying it with sample data

The `demo` profile fills an **empty** database with sample designations, posts and employees, all marked as demo. The users are `officer`, `senior`, `approver`, `auditor`, `viewer` and `admin`, with the password `Demo-Pass-2026`. Use a separate database: do not turn the profile on where real records will be kept.

### Tests

`mvn test` in `backend` starts its own temporary PostgreSQL. `npm run build` in `frontend` type-checks and builds.

## How it works

| Screen | What it is for |
|---|---|
| Organization chart | Drag units, position groups or single posts to another unit. A second tab sorts designations into position categories the same way. |
| Establishment posts | Every approved post, its holder and its reporting line, on any date. Postings are recorded here. |
| Cadre | Approved against actual numbers, requests to change them, and their history. CSV export. |
| Approvals | What is waiting for your decision; for administrators and auditors, everything waiting and who can decide it. |
| Approval workflows | Administrators set each process's approval path: stages, approvers, conditions. Published from a date. |
| Delegations | Let someone decide your approvals for a period, for example during leave. |
| Personal files | One file per person (P-000001), whether candidate, employee, former employee or dependant: the Personal Data Sheet, typed in or filled from a scan, kept as numbered versions, and the documents of the personal file checklist. |
| Personal file setup | Administrators change the data sheet form and the document checklist here, without a new release. |
| Recruitment | Job adverts for vacant posts: prepared, approved through the workflow, published on the careers page and closed. The applications and CVs received for each, with shortlisting. |
| Careers page (`/careers`) | Public, no sign-in: the open vacancies and the application form with a PDF CV. In Sinhala, Tamil and English. |
| Employees, Reference data, Users, Audit trail | Supporting records. |

- **Dragging never changes the official structure.** It adds to a draft, which is submitted and then approved by someone else. The change applies from its effective date.
- **Approvals follow a configurable workflow** (Approval workflows). Stages run in order; steps in the same stage run side by side and all must approve. An approver is chosen by permission, role, designation (whoever holds or acts in such a post) or by name, and can be limited to the unit the request concerns. A step can apply only when a condition holds. Approvers can approve, return for correction, reject or forward; a delegate decides on behalf of the person who delegated, and it is recorded so. A request keeps the workflow version it started with. The change itself is made only when the last stage approves.
- **Notifications** in the menu tell approvers about new tasks and preparers about decisions.
- **History is kept.** Every record has a period in which it was in force, so any screen with an "As of" date can show the past or an approved future.
- **Moving a post moves its approved number with it.** Only an approved cadre request changes the total.
- **A cadre increase creates vacant posts** (frozen ones are reinstated first). A reduction freezes or abolishes vacant posts. Going below the number of filled posts needs a stated exception and an approver allowed to grant it.
- **Only permanent holders fill a post.** Acting and temporary cover is shown, but the post still counts as vacant.
- **The audit trail cannot be edited**, not even by the application's own database statements.
- **One person, many parts.** The person number never changes. A candidate who is appointed, an employee who leaves, or a spouse who also works here keeps the same file. Spouse and dependants named in a data sheet become persons of their own, linked to it.
- **Personal file documents are never deleted.** One filed by mistake is voided with a reason; it and its pages stay on record, and the database refuses to delete them.
- **Restricted documents.** Medical reports, adverse remarks and disciplinary or dismissal orders (checklist items 06, 21, 25, 26.4, 26.6, changeable in Personal file setup) are opened and filed only by users allowed to see restricted documents. Others see that such a document is on file, without its details or pages.
- **Recruitment.** A job advert names vacant posts of one designation (a post whose permanent holder is leaving can be included). It is approved through the workflow (process "Job advert"), and the person who prepared it cannot approve it. Once approved, a recruitment officer publishes it; it is then listed at `/careers` until its closing date or until it is closed. A post is in only one submitted, approved or published advert at a time.
- **Applying.** Applicants give their details and a PDF CV (up to 5 MB) and receive a reference number (APP-…). One application per NIC number per advert; the NIC's year of birth must match the date of birth. The form has a hidden trap field and accepts at most 10 applications an hour from one network address. Applications and CVs are never deleted: they are only shortlisted, not shortlisted, selected or not selected, with a reason for a refusal. Opening the list or a CV is written to the audit trail.
- **Schemes of recruitment.** Each approved scheme (SOR) is recorded with its signed copy and approved through the workflow (process "Scheme of recruitment"). An advert can be submitted only when it is linked to the scheme in force for its designation (and grade, if the scheme names one). Approving a newer scheme supersedes the old one; schemes are never deleted.
- **Vacancy register and alerts.** The system keeps the register itself (hourly, and straight after any posting, cadre or advert change): a vacancy is created when a post is known to become unfilled — a recorded leaving date (resignation, end of contract, secondment or service period, death, transfer or promotion out), a retirement worked out from the date of birth and the retirement age, or a new post from an approved cadre increase. Its status is Forecast (holder still in post), Open, Advertised (in a published advert), Filled (a successor is posted; alerts stop and unsent emails are cancelled), Frozen or Cancelled. Alerts go out at configurable lead times (default 90, 60 and 30 days) to the configured roles and people as in-HRMS notifications and, when email is on, to their official address; each delivery's status is shown on the vacancy. Settings are under Vacancies → Alert settings (permission "Configure vacancy alerts"). Vacancy records are never deleted.
- **Email.** Set `HRMS_MAIL_HOST`, `HRMS_MAIL_PORT` (587), `HRMS_MAIL_USER`, `HRMS_MAIL_PASSWORD`, `HRMS_MAIL_FROM` and `HRMS_APP_URL` (the HRMS address used in links). `HRMS_MAIL_DOMAIN` (for example `ciaboc.gov.lk`) restricts users' official email addresses to that domain. Without a mail server, alerts still appear in the HRMS and emails are recorded as not sent. A failed email is retried up to 5 times.
- **The CIABOC website** can link to `https://<hrms address>/careers`, or read `GET /api/public/vacancies` (JSON) to show the list on its own pages. To let the website's pages read it from the browser, set `HRMS_PUBLIC_ORIGINS` to the website's address. Only `/careers` and `/api/public/` need to be reachable from the internet; the rest of the HRMS should stay inside the CIABOC network.
- **Scans are read in the browser.** The OCR engine and its English data are served by this application (`frontend/scripts/copy-ocr.mjs`), so no page leaves the network. It reads typed or clearly printed answers; handwriting usually has to be entered by hand. What it reads is only a suggestion, marked on the form until someone checks it.

### Roles

| Role | Can do |
|---|---|
| Establishment Officer | Prepare structure and cadre changes, record postings, maintain reference data |
| Senior Establishment Officer | The same, and record a posting beyond the approved cadre with a reason; see and file restricted documents |
| Approving Authority | Approve, return or reject changes, except their own, as the approval workflow allows; see restricted documents |
| Auditor | Read everything, including restricted documents and the audit trail |
| Report Viewer | Read the structure and reports |
| System Administrator | Manage users, maintain reference data, view the audit trail |
| Recruitment Officer | Prepare and publish job adverts, see the applications and CVs, shortlist (Senior Establishment Officers can too; Approving Authorities approve the adverts) |

A role can be given for the whole Commission or for one unit and the units below it (Users → role assignments). Given for a unit, it covers:

- **Personal files:** the employees who hold or cover a post in that unit today, and the spouse and dependants their files name. Candidates and former employees belong to no unit, so only users responsible for the whole Commission see them, open new files or appoint candidates.
- **Employees:** the same employees, plus active employees not yet posted anywhere, so that they can be chosen for an appointment.
- **Postings and cadre requests:** posts and cadre lines in those units. Registering a new employee needs the permission for the whole Commission.

The organization chart, posts and cadre figures are still shown in full to everyone who can see the structure.

## To confirm with CIABOC

1. The baseline date of the 11 divisions (`HRMS_BASELINE_DATE`) **before the first real start**. It cannot be changed afterwards.
2. Division codes (INV, CRT, PPT, IT, IAD, ALD, ADM, PRV, FIN, CMP, LEG) and the five starting position categories.
3. Official Sinhala and Tamil names of the divisions. They are blank, so English is shown.
4. The Sinhala and Tamil wording of the screens, which no native reviewer has checked. This matters most on the public careers page.
5. Recruitment: who prepares, approves and publishes adverts; how long applications and CVs of unsuccessful applicants are kept (Personal Data Protection Act, No. 9 of 2022); the consent wording on the application form; whether the careers page will be opened to the internet, and through which proxy. Longer explanations, some labels and server messages are still in English.

## Not included yet

- All other SRS modules. The employee list here is deliberately small and is meant to be replaced by Employee Master Data.
- Recruitment still to come: examinations and interviews with marks and merit lists, letters to applicants, appeals, and turning a selected applicant into a candidate's personal file and an appointment. Advert text is entered in one language.
- E-mail for notifications other than vacancy alerts (approvals and so on are shown in the application only).
- Limiting the organization chart and cadre figures themselves to a user's units.
- TLS. The compose file listens on this computer only; put an HTTPS proxy in front before opening it to a network.
