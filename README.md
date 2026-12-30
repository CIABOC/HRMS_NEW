
### For development

Needs Java 21, Maven, Node 24, PostgreSQL 14 or later, and the CIABOC SSO (see [Signing in](#signing-in-through-the-ciaboc-sso)). Create an empty database that the `hrms` user owns:

```sql
CREATE ROLE hrms LOGIN PASSWORD '...';   -- skip if the role already exists
CREATE DATABASE ciaboc_establishment OWNER hrms;
```

Register the HRMS in the SSO running on your computer (http://localhost:9000) with these values:

| Field in the SSO | Value on your computer |
|---|---|
| Client ID | `hrms` |
| Sign-in addresses | `http://localhost:5001/api/login/oauth2/code/sso` |
| Sign-out addresses | `http://localhost:5001/` |
| Start address | `http://localhost:5001/api/oauth2/authorization/sso` |
| Sign-out notification address | `http://host.docker.internal:8088/api/auth/backchannel-logout` |

Then, in PowerShell, in two terminals. `HRMS_DB_PASSWORD` is required: the application has no built-in database password. The client secret comes from the SSO and never goes into a file in Git.

```powershell
cd backend
$env:HRMS_DB_PASSWORD = '...'
$env:SSO_CLIENT_SECRET = '...'           # SSO_URL defaults to http://localhost:9000
$env:SPRING_PROFILES_ACTIVE = 'demo'     # leave out for an empty system
mvn spring-boot:run
```

```powershell
cd frontend
npm install
npm run dev
```

Open http://localhost:5001: it goes straight on to the SSO to sign in. The tables are created on the first start. API documentation is at `/api/docs` once you are signed in.

### Trying it with sample data

The `demo` profile fills an **empty** database with sample designations, posts and employees, all marked as demo, and with the people `officer`, `senior`, `approver`, `auditor` and `viewer`. They sign in through the SSO: give them accounts there with these usernames, and they are linked to the demo records at their first sign-in. Use a separate database: do not turn the profile on where real records will be kept.

### Tests

`mvn test` in `backend` starts its own temporary PostgreSQL and a stand-in for the SSO, and goes through the whole sign-in, sign-out and sign-out notification. `npm run build` in `frontend` type-checks and builds.

## Signing in through the CIABOC SSO

All details for the SSO administrator and the server installation: [docs/SSO-and-Deployment.md](docs/SSO-and-Deployment.md).

People sign in with their CIABOC SSO account (OpenID Connect, authorization code with PKCE). **The SSO owns accounts, passwords, roles and permissions**; the HRMS has no sign-in form, no passwords and no role editor. After the sign-in the HRMS keeps its own session (cookie `HRMS_SESSION`) and checks the permissions the SSO gave on every request.

- **People appear in the HRMS at their first sign-in.** Their name, email, role and permissions are taken from the SSO at every sign-in. A change made in the SSO applies at the person's next sign-in; the SSO ends their sessions when it changes their role.
- **Accounts from before the SSO** are linked once, by username (ignoring case), to the SSO account that signs in with it. Records keep naming people by their username.
- **Signing out** ends the HRMS session and the SSO session. When the SSO ends a session (sign-out in another application, an administrator), it tells the HRMS, which ends the matching HRMS session at once.
- **People and access** (permission `user.admin`) lists everyone who has signed in, with the role and permissions the SSO gave. There the administrator links people to their employee records, sets their email for alerts, and limits their work to units. Its second tab lists the permission codes below.
- **Unit limits stay in the HRMS** (SRS 3.4.4). A person limited to one or more units holds the permissions marked "per unit" only for those units and the units below them, from and to the dates given; their other permissions cover the whole Commission. Without a limit, everything covers the whole Commission. A limit applies at once, also to open sessions.

### Registering the HRMS in the SSO

`deploy/install.sh` prints these with the real address, such as `https://192.168.1.177:8443`:

| Field in the SSO | Value |
|---|---|
| Client ID | `hrms` |
| Sign-in addresses | `https://<hrms address>/api/login/oauth2/code/sso` |
| Sign-out addresses | `https://<hrms address>/` |
| Start address | `https://<hrms address>/api/oauth2/authorization/sso` |
| Sign-out notification address | `https://<hrms address>/api/auth/backchannel-logout` |

The HRMS and the SSO run on different servers, so each has to trust the other's self-signed certificate: the HRMS's goes into the SSO's `certificates` folder (the SSO calls the notification address), and the SSO's into `certificates/` here (`install.sh` fetches it).

### Permissions and roles in the SSO

Define these permissions for the HRMS in the SSO:

| Code | Area | Allows | Scope |
|---|---|---|---|
| `org.view` | Organization | View the structure, posts, cadre and the employees of the units in scope | per unit |
| `org.edit` | Organization | Prepare and submit organization structure changes |  |
| `org.approve` | Organization | Approve or reject structure changes |  |
| `establishment.edit` | Establishment | Register employees and record appointments, transfers and acting | per unit |
| `establishment.exception` | Establishment | Record an appointment beyond the approved cadre, with a reason | per unit |
| `cadre.edit` | Cadre | Prepare and submit cadre change requests | per unit |
| `cadre.approve` | Cadre | Approve or reject cadre change requests | per unit |
| `cadre.exception_approve` | Cadre | Approve a cadre reduction below the filled posts | per unit |
| `person.view` | Personal files | View personal files of the people in scope | per unit |
| `person.edit` | Personal files | Create and update personal files and their documents | per unit |
| `person.restricted` | Personal files | View and file restricted documents, such as medical reports and disciplinary orders, of the people in scope | per unit |
| `person.form_admin` | Personal files | Change the personal data sheet questions and the document checklist |  |
| `performance.configure` | Performance | Maintain KPIs, criteria, KPI sets, scoring rules, periods and objectives |  |
| `performance.manage` | Performance | Open appraisals, see the appraisals of the units in scope and prepare increment and promotion assessments | per unit |
| `performance.decide` | Performance | Decide appeals and salary increment recommendations as the competent authority | per unit |
| `recruitment.manage` | Recruitment | Prepare and publish job adverts, and review applications and applicants' CVs |  |
| `recruitment.approve` | Recruitment | Approve job adverts and schemes of recruitment |  |
| `vacancy.configure` | Recruitment | Set the vacancy alert lead times, the retirement age and who receives vacancy alerts |  |
| `master.edit` | Reference data | Maintain reference lists |  |
| `workflow.admin` | Workflow | Configure approval workflows and manage everyone's delegations |  |
| `export` | Reports | Export reports to CSV |  |
| `audit.view` | Audit | View the audit trail |  |
| `user.admin` | Users | Link people to their employee records, set their official email and limit them to organizational units |  |

and give them to roles. These are the roles the HRMS had before the SSO; using the same codes keeps approval workflows and vacancy alerts that name a role working:

| Role code | Name | Permissions |
|---|---|---|
| `SYSTEM_ADMIN` | System Administrator | `audit.view`, `master.edit`, `org.view`, `person.form_admin`, `user.admin`, `vacancy.configure`, `workflow.admin` |
| `ESTABLISHMENT_OFFICER` | Establishment Officer | `cadre.edit`, `establishment.edit`, `export`, `master.edit`, `org.edit`, `org.view`, `person.edit`, `person.view` |
| `SENIOR_ESTABLISHMENT_OFFICER` | Senior Establishment Officer | the Establishment Officer's, and `establishment.exception`, `performance.configure`, `performance.manage`, `person.restricted`, `recruitment.manage`, `vacancy.configure` |
| `APPROVING_AUTHORITY` | Approving Authority | `cadre.approve`, `cadre.exception_approve`, `export`, `org.approve`, `org.view`, `performance.decide`, `performance.manage`, `person.restricted`, `person.view`, `recruitment.approve` |
| `AUDITOR` | Auditor | `audit.view`, `export`, `org.view`, `person.restricted`, `person.view` |
| `VIEWER` | Report Viewer | `export`, `org.view` |
| `PERFORMANCE_OFFICER` | Performance Officer | `export`, `org.view`, `performance.configure`, `performance.manage` |
| `PERFORMANCE_AUTHORITY` | Performance Authority | `org.view`, `performance.decide`, `performance.manage` |
| `RECRUITMENT_OFFICER` | Recruitment Officer | `org.view`, `recruitment.manage` |
| `EMPLOYEE` | Employee | none: their own appraisals only |

The first administrator of the HRMS is whoever the SSO gives `user.admin`.

## Installing on an Ubuntu server

On the HRMS's own server (Ubuntu 24.04 or 22.04), with this folder copied there, for example to `/opt/ciaboc-hrms`:

```bash
sudo bash deploy/install.sh
```

It installs Docker if needed and asks for the server's address, the HTTPS port, the SSO's address and the client secret. It then writes `.env` with a random database password, fetches the SSO's certificate (and asks you to compare its fingerprint), checks that the SSO answers, and starts the database, the server and nginx with a self-signed HTTPS certificate. At the end it prints the values to register in the SSO and how to give the SSO this server's certificate. Running it again installs a new version and keeps the settings and the data. Every setting is explained in `.env.example`.

- **Certificate.** Browsers warn until the certificate is installed once on each computer, from `https://<hrms address>/certificate.crt`. To use a certificate of your own instead, put `server.crt` and `server.key` into the `certs` volume of the `web` service and remove the file `.self-signed` there.
- **Backups.** `sudo bash deploy/backup.sh` saves the database, documents included, into `backups/` and keeps the newest 30; the script shows how to run it every night. Keep copies on another computer, with `.env`. To restore one: `sudo docker compose stop backend`, then `sudo docker compose exec -T database pg_restore -U hrms -d hrms --clean --if-exists < backups/<file>.dump`, then `sudo docker compose start backend`.
- **Logs.** `sudo docker compose logs -f backend`.
- The database is reachable from the server itself only (port 5436), never from the network.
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
| Employees, Reference data, People and access, Audit trail | Supporting records. |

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

### Limiting people to units

Roles and permissions come from the SSO (see above). A person limited to a unit in People and access covers, with their per-unit permissions:

- **Personal files:** the employees who hold or cover a post in that unit today, and the spouse and dependants their files name. Candidates and former employees belong to no unit, so only people working for the whole Commission see them, open new files or appoint candidates.
- **Employees:** the same employees, plus active employees not yet posted anywhere, so that they can be chosen for an appointment.
- **Postings and cadre requests:** posts and cadre lines in those units. Registering a new employee needs the permission for the whole Commission.
- **Approvals:** an approval step limited to the request's unit is offered only to approvers whose limits include it.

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
- The HRMS knows a person's permissions from their last sign-in. Approval workflows and vacancy alerts use that, so someone whose role was changed in the SSO but who has not signed in since is still treated by their old one. An approver or alert recipient can be chosen by role only among the roles of people who have signed in.
- Sessions are kept in memory: a restart of the server signs everyone out (the SSO signs them in again without a password while its own session lasts). Run only one HRMS server.
