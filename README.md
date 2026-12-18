# CIABOC HRMS: Organization, Establishment and Cadre Management

First module of the CIABOC HRMS, covering section 3.1 of the SRS (v1.0) and sections 6, 7 and 10.1 to 10.3 of the requirements note.

## Run it

### With Docker

```
copy .env.example .env      # then fill in the passwords
docker compose up --build
```

Open http://localhost:8090 and sign in as `admin`.

### For development

Needs Java 21, Maven, Node 24 and PostgreSQL 14 or later. Create an empty database that the `hrms` user owns:

```sql
CREATE ROLE hrms LOGIN PASSWORD '...';   -- skip if the role already exists
CREATE DATABASE ciaboc_establishment OWNER hrms;
```

Then, in PowerShell, in two terminals:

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
| Approvals | Everything waiting for a decision. |
| Personal files | One file per person (P-000001), whether candidate, employee, former employee or dependant: the Personal Data Sheet, typed in or filled from a scan, kept as numbered versions, and the documents of the personal file checklist. |
| Personal file setup | Administrators change the data sheet form and the document checklist here, without a new release. |
| Employees, Reference data, Users, Audit trail | Supporting records. |

- **Dragging never changes the official structure.** It adds to a draft, which is submitted and then approved by someone else. The change applies from its effective date.
- **History is kept.** Every record has a period in which it was in force, so any screen with an "As of" date can show the past or an approved future.
- **Moving a post moves its approved number with it.** Only an approved cadre request changes the total.
- **A cadre increase creates vacant posts** (frozen ones are reinstated first). A reduction freezes or abolishes vacant posts. Going below the number of filled posts needs a stated exception and an approver allowed to grant it.
- **Only permanent holders fill a post.** Acting and temporary cover is shown, but the post still counts as vacant.
- **The audit trail cannot be edited**, not even by the application's own database statements.
- **One person, many parts.** The person number never changes. A candidate who is appointed, an employee who leaves, or a spouse who also works here keeps the same file. Spouse and dependants named in a data sheet become persons of their own, linked to it.
- **Scans are read in the browser.** The OCR engine and its English data are served by this application (`frontend/scripts/copy-ocr.mjs`), so no page leaves the network. It reads typed or clearly printed answers; handwriting usually has to be entered by hand. What it reads is only a suggestion, marked on the form until someone checks it.

### Roles

| Role | Can do |
|---|---|
| Establishment Officer | Prepare structure and cadre changes, record postings, maintain reference data |
| Senior Establishment Officer | The same, and record a posting beyond the approved cadre with a reason |
| Approving Authority | Approve, return or reject changes, except their own |
| Auditor | Read everything, including the audit trail |
| Report Viewer | Read the structure and reports |
| System Administrator | Manage users, maintain reference data, view the audit trail |

## To confirm with CIABOC

1. The baseline date of the 11 divisions (`HRMS_BASELINE_DATE`) **before the first real start**. It cannot be changed afterwards.
2. Division codes (INV, CRT, PPT, IT, IAD, ALD, ADM, PRV, FIN, CMP, LEG) and the five starting position categories.
3. Official Sinhala and Tamil names of the divisions. They are blank, so English is shown.
4. The Sinhala and Tamil wording of the screens, which no native reviewer has checked. Longer explanations, some labels and server messages are still in English.

## Not included yet

- All other SRS modules. The employee list here is deliberately small and is meant to be replaced by Employee Master Data.
- Multi-step approval. One approver decides until the workflow engine exists.
- Limiting a user to the records of certain units. Everyone who can sign in sees the whole structure.
- TLS. The compose file listens on this computer only; put an HTTPS proxy in front before opening it to a network.
