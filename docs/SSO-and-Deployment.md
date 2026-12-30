# CIABOC HRMS: sign-in through the CIABOC SSO, and deployment on Ubuntu

For the HRMS developers, the SSO administrator and whoever installs the HRMS server. It covers what changed, what each
person has to do, every setting, and what to check when something does not work.

| | |
|---|---|
| HRMS server | Ubuntu VM at `192.168.1.177`, HTTPS port to be decided (8443 is assumed below) |
| SSO server | A different VM; its address is called `<SSO>` below, for example `https://192.168.1.50:9443` |
| HRMS address | `https://192.168.1.177:8443` |
| Client ID in the SSO | `hrms` |

---

## 1. What changed

**People now sign in with their CIABOC SSO account.** The HRMS no longer has its own sign-in form, passwords, account
lockout, first-administrator password or role editor. The SSO owns accounts, passwords, roles and permissions; the HRMS
keeps its own session after the sign-in and checks the permissions on every request.

| Before | Now |
|---|---|
| Username and password form in the HRMS | The HRMS sends the browser to the SSO and back (OpenID Connect, authorization code with PKCE S256) |
| Roles and permissions edited in Users | Defined in the SSO; the HRMS shows them read-only |
| "Change password" in the user menu | "My SSO account" link; passwords are changed in the SSO |
| Users page | **People and access**: employee record, email for alerts, unit limits, sign-in history, permission codes for the SSO |
| Role given for one unit (role assignment with a unit) | **Unit limit**, still kept in the HRMS (SRS 3.4.4) |
| `admin` account created with a generated password | Whoever the SSO gives `user.admin` administers the HRMS |
| Sign out: HRMS only | Sign out: HRMS and SSO; the SSO also tells the HRMS when a session ends elsewhere |
| Docker setup listening on `127.0.0.1:8090`, no TLS | HTTPS on the network with a self-signed certificate, install script, backups |

### 1.1 Sign-in, step by step

```
Browser                      HRMS (nginx + server)                      SSO
   |  opens https://hrms/          |                                      |
   |  /api/auth/me -> 401          |                                      |
   |-- /api/oauth2/authorization/sso -->                                  |
   |<-- 302 to <SSO>/oauth2/authorize?...code_challenge (S256), nonce, state
   |------------------------------------------------------------------->  | signs in (password, first-time change)
   |<-- 302 to https://hrms/api/login/oauth2/code/sso?code=...&state=...  |
   |-- callback -->                | -- code + PKCE verifier + secret --> | token endpoint
   |                               | <-- ID token (signed) -------------- |
   |                               | checks signature, issuer, audience, nonce, expiry
   |                               | records the sign-in, takes role and permissions
   |<-- 302 "/" + cookie HRMS_SESSION                                     |
```

The ID token gives: `sub` (permanent ID), `preferred_username`, `name`, `email`, `roles` (one role code),
`role_name`, `permissions` (codes such as `org.view`) and `sid` (the SSO session).

### 1.2 Signing out

- **Sign out in the HRMS:** the HRMS session ends, then the browser goes to
  `<SSO>/connect/logout?id_token_hint=…&post_logout_redirect_uri=https://hrms/`, which ends the SSO session and comes back.
- **Signed out elsewhere** (another application, or an SSO administrator ends the session or changes the role): the SSO
  posts a signed sign-out notification to `https://hrms/api/auth/backchannel-logout`. The HRMS checks the signature
  (keys from `<SSO>/oauth2/jwks`), type `logout+jwt`, issuer, audience, expiry and event, then ends the session with that
  `sid` (or every session of that person). It answers 200, or 400 when the notification is not valid.
- Both are written to the audit trail ("Signed out", "Signed out by the SSO").

### 1.3 People and their permissions in the HRMS

- A person appears in the HRMS at their **first sign-in**. Name, email, role and permissions are refreshed at every
  sign-in.
- **Accounts from before the SSO** are linked once, by username (ignoring case), to the SSO account that signs in with
  it. A second SSO account with the same username is refused ("signin=refused").
- The HRMS keeps the permissions of each person's last sign-in, so approval workflows and vacancy alerts can find people
  who are not signed in at the moment.
- Permission codes the HRMS does not know (for example of another application) are ignored.

### 1.4 Unit limits

A person limited to one or more organizational units holds the permissions marked **per unit** (table in section 3) only
for those units and the units below them, between the dates given. Their other permissions still cover the whole
Commission. Without a limit, everything covers the whole Commission. Limits are set in People and access, need a reason,
are never deleted (only ended), are audited, and apply at once, also to open sessions. An approval step limited to the
request's unit is offered only to approvers whose limits include it.

### 1.5 Database change (migration V15)

Runs by itself on the next start:

- removes `password_hash`, `failed_logins` and `locked_until` from `app_user`;
- adds the SSO role and the time of the last permission check to `app_user`, and the table `app_user_permission`;
- creates `unit_limit` and copies into it the role assignments that were limited to a unit;
- fills each person's permissions from the roles they held on the day of the update, so nothing is lost before their
  first SSO sign-in;
- keeps the old tables `app_role`, `app_role_permission` and `role_assignment` (marked unused), so nothing is lost.

---

## 2. Registering the HRMS in the SSO (SSO administrator)

Add a connected application of type **web** with these values (`deploy/install.sh` prints them with the real address):

| Field in the SSO | Value |
|---|---|
| Client ID | `hrms` |
| Name | CIABOC HRMS |
| Sign-in addresses | `https://192.168.1.177:8443/api/login/oauth2/code/sso` |
| Sign-out addresses | `https://192.168.1.177:8443/` |
| Start address | `https://192.168.1.177:8443/api/oauth2/authorization/sso` |
| Sign-out notification address | `https://192.168.1.177:8443/api/auth/backchannel-logout` |

The addresses must match exactly, port included. If the port or the address changes, change them here too.

Then:

1. Create the client secret and give it to whoever installs the HRMS, by a safe channel. **Never put it in Git or in an
   email thread.**
2. Define the permissions and roles of section 3, and give people their role.
3. Trust the HRMS certificate (section 5.2), or the sign-out notifications will fail.

---

## 3. Permissions and roles (to define in the SSO)

### 3.1 Permissions

| Code | Area | Allows | Scope |
|---|---|---|---|
| `org.view` | Organization | View the structure, posts, cadre and the employees of the units in scope | per unit |
| `org.edit` | Organization | Prepare and submit organization structure changes | |
| `org.approve` | Organization | Approve or reject structure changes | |
| `establishment.edit` | Establishment | Register employees and record appointments, transfers and acting | per unit |
| `establishment.exception` | Establishment | Record an appointment beyond the approved cadre, with a reason | per unit |
| `cadre.edit` | Cadre | Prepare and submit cadre change requests | per unit |
| `cadre.approve` | Cadre | Approve or reject cadre change requests | per unit |
| `cadre.exception_approve` | Cadre | Approve a cadre reduction below the filled posts | per unit |
| `person.view` | Personal files | View personal files of the people in scope | per unit |
| `person.edit` | Personal files | Create and update personal files and their documents | per unit |
| `person.restricted` | Personal files | View and file restricted documents (medical reports, disciplinary orders) of the people in scope | per unit |
| `person.form_admin` | Personal files | Change the personal data sheet questions and the document checklist | |
| `performance.configure` | Performance | Maintain KPIs, criteria, KPI sets, scoring rules, periods and objectives | |
| `performance.manage` | Performance | Open appraisals, see the appraisals of the units in scope, prepare increment and promotion assessments | per unit |
| `performance.decide` | Performance | Decide appeals and salary increment recommendations as the competent authority | per unit |
| `recruitment.manage` | Recruitment | Prepare and publish job adverts, review applications and CVs | |
| `recruitment.approve` | Recruitment | Approve job adverts and schemes of recruitment | |
| `vacancy.configure` | Recruitment | Set vacancy alert lead times, the retirement age and who receives vacancy alerts | |
| `master.edit` | Reference data | Maintain reference lists | |
| `workflow.admin` | Workflow | Configure approval workflows and manage everyone's delegations | |
| `export` | Reports | Export reports to CSV | |
| `audit.view` | Audit | View the audit trail | |
| `user.admin` | Users | Link people to employee records, set their official email, limit them to units | |

The rule: the HRMS permission name in lower case, with the first `_` turned into a dot (`CADRE_EXCEPTION_APPROVE` →
`cadre.exception_approve`). The HRMS also lists them under People and access → Permissions for the SSO.

### 3.2 Roles

The roles the HRMS had before. Keeping these **codes** keeps existing approval workflows and vacancy alerts that name a
role working.

| Role code | Name | Permissions |
|---|---|---|
| `SYSTEM_ADMIN` | System Administrator | `audit.view`, `master.edit`, `org.view`, `person.form_admin`, `user.admin`, `vacancy.configure`, `workflow.admin` |
| `ESTABLISHMENT_OFFICER` | Establishment Officer | `cadre.edit`, `establishment.edit`, `export`, `master.edit`, `org.edit`, `org.view`, `person.edit`, `person.view` |
| `SENIOR_ESTABLISHMENT_OFFICER` | Senior Establishment Officer | Establishment Officer's, plus `establishment.exception`, `performance.configure`, `performance.manage`, `person.restricted`, `recruitment.manage`, `vacancy.configure` |
| `APPROVING_AUTHORITY` | Approving Authority | `cadre.approve`, `cadre.exception_approve`, `export`, `org.approve`, `org.view`, `performance.decide`, `performance.manage`, `person.restricted`, `person.view`, `recruitment.approve` |
| `AUDITOR` | Auditor | `audit.view`, `export`, `org.view`, `person.restricted`, `person.view` |
| `VIEWER` | Report Viewer | `export`, `org.view` |
| `PERFORMANCE_OFFICER` | Performance Officer | `export`, `org.view`, `performance.configure`, `performance.manage` |
| `PERFORMANCE_AUTHORITY` | Performance Authority | `org.view`, `performance.decide`, `performance.manage` |
| `RECRUITMENT_OFFICER` | Recruitment Officer | `org.view`, `recruitment.manage` |
| `EMPLOYEE` | Employee | none (their own appraisals only) |

Give the first HRMS administrator the `SYSTEM_ADMIN` role.

---

## 4. Installing on the HRMS server (Ubuntu 24.04 or 22.04)

### 4.1 Before you start

- The SSO is installed and reachable from `192.168.1.177`, and you have its address and the HRMS client secret.
- The HTTPS port for the HRMS is decided (default 8443) and open between the users' computers and the server, and
  between the SSO server and the HRMS server (for sign-out notifications).
- The HRMS server can reach the SSO's address (for tokens and keys).

### 4.2 Install

```bash
sudo mkdir -p /opt/ciaboc-hrms
# copy or clone this repository into /opt/ciaboc-hrms, then:
cd /opt/ciaboc-hrms
sudo bash deploy/install.sh
```

The script:

1. installs Docker if needed;
2. asks for the server's address (default: its first IP), the HTTPS port (default 8443), the SSO address, the client ID
   (default `hrms`), the client secret (hidden; Enter to add it later) and the baseline date of the structure;
3. writes `.env` (root only) with a random database password;
4. downloads the SSO's certificate from `<SSO>/certificate.crt` into `certificates/ciaboc-sso.crt` when the SSO's
   certificate is not already trusted, shows its SHA-256 fingerprint and asks you to compare it with the SSO server's
   (`sudo docker compose exec web openssl x509 -in /etc/nginx/certs/server.crt -noout -fingerprint -sha256` in the SSO
   folder);
5. checks that the SSO answers under exactly the address given (its issuer);
6. builds and starts the database, the server and nginx, waiting until they are healthy;
7. opens the port in `ufw` when the firewall is on;
8. prints the HRMS address, its certificate fingerprint, the values to register in the SSO (section 2) and the commands
   to give the SSO this server's certificate (section 5.2).

Without questions: `sudo SERVER_ADDRESS=192.168.1.177 HRMS_HTTPS_PORT=8443 SSO_URL=https://… SSO_CLIENT_SECRET=… bash deploy/install.sh --yes`

**The baseline date** (`HRMS_BASELINE_DATE`) is the date from which the Commission and its 11 divisions are in force. It
is written on the first start and cannot be changed afterwards: confirm it with CIABOC first.

### 4.3 Adding the client secret later

Edit `/opt/ciaboc-hrms/.env`, set `SSO_CLIENT_SECRET=…`, then `sudo bash deploy/install.sh` (or
`sudo docker compose up -d`). Nobody can sign in until it is set.

### 4.4 Updating to a new version

Replace the files (for example `git pull`), then `sudo bash deploy/install.sh` again. Settings, data and the certificate
are kept; the database is updated by itself.

### 4.5 What runs

| Service | Image | Reachable at |
|---|---|---|
| `web` | nginx with the pages; HTTPS; passes `/api/` to the server | `0.0.0.0:<HRMS_HTTPS_PORT>` |
| `backend` | the HRMS server (Java 21), at most 1 GB of memory | inside Docker only (port 8088) |
| `database` | PostgreSQL 18; documents are stored in it | `127.0.0.1:5436` on the server only |

Volumes: `database` (all data) and `certs` (the HTTPS certificate, kept across updates).

---

## 5. Certificates

The two servers use self-signed certificates, so each must trust the other's.

### 5.1 The HRMS trusts the SSO

Needed because the HRMS server fetches tokens and signing keys from the SSO over HTTPS. `install.sh` puts the SSO's
certificate into `certificates/ciaboc-sso.crt`; the server adds every `*.crt` in that folder to the certificates Java
trusts when it starts. To do it by hand:

```bash
cd /opt/ciaboc-hrms
sudo curl -fsSk <SSO>/certificate.crt -o certificates/ciaboc-sso.crt   # then compare the fingerprint
sudo docker compose restart backend
```

### 5.2 The SSO trusts the HRMS

Needed because the SSO posts sign-out notifications to the HRMS. On the **SSO server**, in the SSO's folder:

```bash
sudo curl -fsSk https://192.168.1.177:8443/certificate.crt -o certificates/ciaboc-hrms.crt
sudo docker compose restart sso
```

Compare its fingerprint with the one `install.sh` printed. The SSO's admin pages show whether notifications to the HRMS
are delivered.

### 5.3 Users' computers

Browsers warn until the HRMS certificate is installed once on each computer, from
`https://192.168.1.177:8443/certificate.crt` (as a trusted root). The certificate is created for `localhost`, `127.0.0.1`
and the addresses in `SITE_HOSTS`, valid for 5 years, and created again if `SITE_HOSTS` changes.

To use a certificate from a real certificate authority instead: put `server.crt` (with the chain) and `server.key` into
the `certs` volume of `web` and delete the file `.self-signed` there, then `sudo docker compose restart web`.

---

## 6. Settings (`.env`)

All settings are explained in `.env.example`. `install.sh` writes the first five groups.

| Setting | Meaning | Example / default |
|---|---|---|
| `HRMS_APP_URL` | Address people open the HRMS at; used for the sign-in addresses and links in emails | `https://192.168.1.177:8443` |
| `HRMS_HTTPS_PORT` | HTTPS port of `web` | `8443` |
| `SITE_HOSTS` | Names/IPs in the self-signed certificate, comma-separated | `192.168.1.177` |
| `HRMS_DB_PASSWORD` | Database password (inside Docker only) | random |
| `HRMS_BASELINE_DATE` | Structure in force from (first start only) | `2026-01-01` |
| `SSO_URL` | Exactly the SSO's public address (its issuer), no slash at the end | `https://192.168.1.50:9443` |
| `SSO_INTERNAL_URL` | Only if this server must reach the SSO by another address | empty |
| `SSO_CLIENT_ID` | Client ID registered in the SSO | `hrms` |
| `SSO_CLIENT_SECRET` | From the SSO administrator; never in Git | — |
| `HRMS_SESSION_TIMEOUT` | Inactivity before the HRMS session ends | `30m` |
| `HRMS_PUBLIC_ORIGINS` | Websites allowed to read open vacancies from the browser | empty |
| `HRMS_MAIL_HOST`, `_PORT`, `_USER`, `_PASSWORD`, `_FROM`, `_DOMAIN` | Email for vacancy alerts; empty host = in-app only | empty, 587 |
| `HRMS_MEMORY` | Memory limit of the server container | `1g` |
| `BIND_ADDRESS` | Network address `web` listens on | `0.0.0.0` |
| `SPRING_PROFILES_ACTIVE` | `demo` for a trial database with fictional data; never with real records | empty |

The session cookie is `HRMS_SESSION`: HttpOnly, Secure, SameSite=Lax (Lax, not Strict, or the way back from the SSO
loses the cookie).

---

## 7. Backups

```bash
sudo bash deploy/backup.sh            # saves backups/ciaboc-hrms-<date>.dump, keeps the newest 30
sudo crontab -e                       # nightly at 01:00:
0 1 * * * bash /opt/ciaboc-hrms/deploy/backup.sh
```

The dump includes uploaded documents (they are stored in the database). Keep copies on another computer, together with
`.env`. To restore:

```bash
sudo docker compose stop backend
sudo docker compose exec -T database pg_restore -U hrms -d hrms --clean --if-exists < backups/<file>.dump
sudo docker compose start backend
```

---

## 8. Checking that it works

1. `sudo docker compose ps`: all three services `healthy`.
2. Open `https://192.168.1.177:8443`: the browser goes to the SSO sign-in page.
3. Sign in as the person with `SYSTEM_ADMIN`: the HRMS opens; the user menu shows the role; People and access lists them.
4. Sign out: the SSO's sign-in page appears again (both sessions ended).
5. In the SSO, sign that person out from the admin pages while they have the HRMS open: the next click in the HRMS shows
   "Your session has ended", and the SSO shows the notification to the HRMS as delivered.

---

## 9. Troubleshooting

| What you see | Usual cause | What to do |
|---|---|---|
| The SSO says the redirect address is not allowed | Address or port registered in the SSO differs from `HRMS_APP_URL` | Make them identical (section 2) |
| Back at the HRMS with "Signing in through the CIABOC SSO did not complete" | Token request failed: wrong secret, HRMS server cannot reach the SSO, or does not trust its certificate | `sudo docker compose logs --tail 100 backend`; look for `invalid_client`, `PKIX path building failed` (section 5.1) or connection errors |
| "invalid_id_token" / issuer mismatch in the log | `SSO_URL` is not exactly the SSO's issuer | Set `SSO_URL` to the `issuer` shown at `<SSO>/.well-known/openid-configuration` |
| "The CIABOC SSO did not let you open the HRMS" or the SSO's "no access" page | The person has no role in the HRMS | Give them a role in the SSO |
| "Your SSO account could not be matched…" | An older HRMS account with that username is already linked to another SSO account | Check People and access; usernames must be unique |
| "Signing in did not complete: the browser did not keep the HRMS session" | Cookie refused, usually opened over `http://` or another address | Use exactly `HRMS_APP_URL`, with https |
| Sign-outs in the SSO do not end HRMS sessions | The SSO cannot reach or does not trust the HRMS | Section 5.2; firewall between the servers; the SSO's admin pages show the error |
| `docker compose up --wait` never finishes | A service is unhealthy | `sudo docker compose ps` and `sudo docker compose logs --tail 50 <service>` |
| A role change in the SSO does not show in workflows | The HRMS uses the permissions of the person's last sign-in | The person signs in again (the SSO ends their sessions on a role change) |

---

## 10. Development on a PC

Needs Java 21, Maven, Node 24, PostgreSQL and a local SSO at `http://localhost:9000`. Register in the local SSO:

| Field | Value |
|---|---|
| Client ID | `hrms` |
| Sign-in addresses | `http://localhost:5001/api/login/oauth2/code/sso` |
| Sign-out addresses | `http://localhost:5001/` |
| Start address | `http://localhost:5001/api/oauth2/authorization/sso` |
| Sign-out notification address | `http://host.docker.internal:8088/api/auth/backchannel-logout` |

```powershell
cd backend
$env:HRMS_DB_PASSWORD = '...'
$env:SSO_CLIENT_SECRET = '...'          # SSO_URL defaults to http://localhost:9000
mvn spring-boot:run
```

```powershell
cd frontend
npm install
npm run dev                             # http://localhost:5001
```

The `demo` profile creates the fictional people `officer`, `senior`, `approver`, `auditor` and `viewer`; give them SSO
accounts with those usernames and they are linked at their first sign-in.

---

## 11. How it was tested

- **Automated tests** (`mvn test`, 70 tests, all passing): a stand-in SSO inside the tests issues signed ID tokens and
  sign-out notifications. They cover 401/403, PKCE and the redirect address, permissions from the SSO at each sign-in,
  linking by username and refusing a second account, sign-out notifications by `sid` and by person, forged/expired/wrong
  audience/wrong type notifications (400), sign-out returning the SSO address, unit limits taking effect at once, roles
  as workflow approvers within unit limits, and the append-only audit trail.
- **End to end against the real CIABOC SSO software** (a private test instance, 30 checks, all passing): sign-in with
  PKCE through the SSO's own pages including the first password change; role, permissions and email taken over; 403 for
  missing permissions; an SSO administrator's "sign out everywhere" ending the HRMS session through the notification
  (recorded as delivered by the SSO); HRMS sign-out ending the SSO session; a forged notification refused; the audit
  trail.
- **Not tested:** the installation on Ubuntu itself (`deploy/install.sh`, the Docker images, nginx with HTTPS). The
  scripts were syntax-checked only.

---

## 12. Known limits

- The HRMS knows a person's permissions from their **last sign-in**. Workflows and vacancy alerts use them, so a role
  changed in the SSO applies there once the person signs in again.
- Approvers and alert recipients can be chosen **by role** only among the roles of people who have signed in at least
  once (the SSO offers no list of roles to applications).
- Sessions are kept in memory: restarting the server signs everyone out (the SSO signs them in again without a password
  while its own session lasts). Run only one HRMS server.
- The organization chart and cadre figures are shown in full to everyone who can see the structure; unit limits apply
  to personal files, employees, postings, cadre requests and approvals.

---

## 13. Files changed

| Area | Files |
|---|---|
| Sign-in and sessions | `backend/.../security/SsoConfig.java`, `SsoSettings.java`, `SsoSessions.java`, `SsoPerson.java`, `SecurityConfig.java`, `AuthController.java` |
| People, permissions, unit limits | `AppUser.java`, `UnitLimit.java`, `UnitLimitRepository.java`, `UserService.java`, `UserController.java`, `Permission.java` |
| Removed | `AppRole.java`, `AppRoleRepository.java`, `RoleAssignment.java`, `RoleAssignmentRepository.java`, `RoleController.java`, `frontend/nginx.conf` |
| Uses of roles | `workflow/Approvers.java`, `workflow/WorkflowConfigService.java`, `vacancy/VacancyService.java`, `demo/DemoDataSeeder.java` |
| Database | `db/migration/V15__single_sign_on.sql` |
| Settings | `application.yml`, `application-demo.yml`, `pom.xml` (`spring-boot-starter-oauth2-client`) |
| Pages | `frontend/src/pages/Login.tsx` (sign-in page), `pages/Users.tsx` (People and access), `App.tsx`, `api.ts`, `i18n.tsx` |
| Deployment | `docker-compose.yml`, `backend/Dockerfile`, `frontend/Dockerfile`, `frontend/nginx/*`, `deploy/install.sh`, `deploy/backup.sh`, `certificates/README.md`, `.env.example`, `.gitignore`, `.gitattributes` |
| Tests | `FakeSso.java`, `IntegrationTest.java`, `SecurityTest.java`, `WorkflowTest.java`, `VacancyTest.java`, `PerformanceTest.java` |
| Documentation | `README.md`, this file |
