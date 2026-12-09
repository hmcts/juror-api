# Juror Backend API

This is the API for the Juror Modernisation project. It is a Spring Boot application that provides RESTful endpoints for
managing jurors.

# Building and deploying the application

## Prerequisites

- [Java 21](https://www.oracle.com/java)
- [Docker](https://www.docker.com)

### Environment variables

The following application settings are required to run the application. They can be set in the
`application-local.yaml`file or as environment variables.The application will look for the environment variables first.

```
DB_PASSWORD=postgres
DB_URL=jdbc:postgresql://localhost:5432/juror
DB_USERNAME=juror
JWT_SECRET_BUREAU=
JWT_SECRET_HMAC=
JWT_SECRET_PUBLIC=
NOTIFY_KEY=
NOTIFY_REGION_KEY_1=
NOTIFY_REGION_KEY_2=
NOTIFY_REGION_KEY_3=
NOTIFY_REGION_KEY_4=
NOTIFY_REGION_KEY_5=
NOTIFY_REGION_KEY_6=
NOTIFY_REGION_KEY_7=
PNC_CHECK_SERVICE_HOST=localhost
PNC_CHECK_SERVICE_PORT=8081
PNC_CHECK_SERVICE_SECRET=
PNC_CHECK_SERVICE_SUBJECT=juror-back-end
PROXY_HOST=10.100.1.4
PROXY_PORT=3182
SMART_SURVEY_SECRET=
SMART_SURVEY_TOKEN=
```

It is possible to configure IntelliJ to use these environment variables when running the application by setting up
default configurations. This can be done by going to `Run -> Edit Configurations` and setting the environment variables

Alternatively, its possible export the environment variables in the terminal before running the application. For example:

```bash
export DB_PASSWORD=secret
export DB_URL=jdbc:postgresql://localhost:5432/juror
export DB_USERNAME=juror
......
```

## Database setup

The application requires a Postgres database.

The latest official image of Postgres can be run from Docker Hub (https://hub.docker.com/_/postgres). To install, run the following command

```bash
docker pull postgres
```

create a local data folder, e.g. in the home directory
```bash
mkdir ~/postgres
cd ~/postgres
mkdir data
```
Then to spin up a container run the following command:
```bash
docker run -d --name juror-postgres -e POSTGRES_USER=juror -e POSTGRES_PASSWORD=postgres -v ~/postgres/data:/var/lib/postgresql/data -p 5432:5432 postgres
```
From the root of the project, run the following command to create the database schema:
```bash
./gradlew flywayMigrate
```

## Building the application

The project uses [Gradle](https://gradle.org) as a build tool. It already contains
`./gradlew` wrapper script, so there's no need to install gradle.

To build the project execute the following command:

```bash
  ./gradlew build
```

### Jacoco Coverage Report

A local jacoco coverage report can be generated using the following command:-

```bash
  ./gradlew jacocoTestReport
```

The report will be available under ./build/jacocoHtml/index.html. The report incorporates both unit test
and integration test coverage

### Running the application locally via the terminal

The application can be run locally using the following command:

```bash
  ./gradlew bootRun
```

This will start the API exposing the application's port
(set to `8080` in this template app).

In order to test if the application is up, you can call its health endpoint:

```bash
  curl http://localhost:8080/health
```

You should get a response similar to this:

```
  {"status":"UP","components":{"db":{"status":"UP","details":{"database":"PostgreSQL","validationQuery":"isValid()"}}
  ,"diskSpace":{"status":"UP","details":{"total":250685575168,"free":108429410304,"threshold":10485760,
  "path":"/Users/<user_name>/github/juror-api/.","exists":true}},"livenessState":{"status":"UP"},"ping":{"status":"UP"},
  "readinessState":{"status":"UP"}},"groups":["liveness","readiness"]}%
```

It is possible to debug the application through Intellij selecting the appropriate run configuration or through Gradle.

### Swagger UI

The application has Swagger enabled. To access the Swagger UI, navigate to `http://localhost:8080/swagger-ui.html`

## Spring Profiles

The following Spring Profiles are defined. "External Components" are defined as any service upon which the application
is dependent, such as web services, Notify etc.

| Profile       | Purpose                                                            | External Components                                                                                          |
|---------------|--------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------|
| `development` | For running the application in the Pull Request (dev) environment. | Interaction permitted with "real" components, which may be services deployed to a test environment.          |
| `test`        | For running application in build pipelines                         | No interaction required or permitted, all external calls are mocked , an embedded database (for db queries)  |
| `production`  | For running application in a live environment                      | Connected to real external interfaces as per live environments                                               |


## License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.


### ER portal user provisioning

The bureau endpoint `/api/v1/moj/er-administration/local-authorities/{laCode}/users`
accepts `POST` to add users and `DELETE` to remove memberships. Both methods
accept `{"email":"first@council.gov.uk"}` or
`{"emails":["first@council.gov.uk","second@council.gov.uk"]}`.

A valid request returns `200 OK` with an array containing the `email`, numeric
`status` and any applicable `user` or `message` for each address in input order.
Each address is processed independently. The single-email form returns an
array with one result.

A successful create result has status `201` and a `user` with its `objectId`.
When the API creates an Entra invitation, `user` also includes `inviteRedeemUrl`
and `inviteEmailSent`. A false `inviteEmailSent` means Notify did not confirm the
send, and the link is available for manual delivery. An existing membership
has result status `409`. A successful deletion has result status `204`.

The bureau can add LA users only if their email domain is in
`juror_er.allowed_email_domain`. Entries match the exact domain and its
subdomains, case-insensitively. The initial entry is `gov.uk`. An unlisted
domain has result status `403`.

The bureau can add LA users through the electoral register deadline date.
After that date, each creation result has status `403`.

Set `NOTIFY_ER_INVITE` in `juror_mod.app_setting` to the real Notify template
ID. The template takes `inviteURL` and `GREETINGS` placeholders. The migration
seeds a dummy ID, which leaves automatic sending unavailable until the setting
is updated.

The bureau can resend a pending invitation with
`POST /api/v1/moj/er-administration/local-authorities/{laCode}/users/resend-invitation`
and a JSON body containing `email`. The endpoint returns `204 No Content` when
Notify accepts the resend, `409 Conflict` when there is no stored pending
invitation for that user, or `503 Service Unavailable` when Notify cannot send.
The original redemption link is retained until sign-in or final membership
deletion. Invitations created before this change have no stored link.

New invitations start as `PENDING_ACCEPTANCE`. The first successful ER Portal
sign-in marks all memberships for that Entra identity as `ACCEPTED`.
Older memberships with no recorded sign-in or invitation status are `UNKNOWN`.
The bureau dashboard endpoint `GET /api/v1/moj/er-dashboard/local-authority-info/{laCode}`
returns a `users` array with `email` and `status` for each LA user.

Configure the Entra app registration with admin consent for the Microsoft Graph
application permission `User.Invite.All` and enable B2B invitations in the
target tenant. Grant admin consent for `User.ReadWrite.All` to enable removal
of Entra users when their last LA membership is deleted. This assumes the
configured Entra tenant's LA accounts are managed by the ER Portal.

The bureau `DELETE` endpoint soft-deletes the Entra account when no LA
membership references its object ID. If Entra refuses the request, the API
reports result status `503` and rolls back the membership deletion.

Set the following for each deployment.

| Application property | Local environment variable | Value |
| --- | --- | --- |
| `secrets.juror.azure-app-id` | `AZURE_APP_ID` | Application (client) ID |
| `secrets.juror.azure-tenant-id` | `AZURE_TENANT_ID` | Directory (tenant) ID |
| `secrets.juror.azure-client-secret` | `AZURE_CLIENT_SECRET` | Client secret value |
| `entra.invitation.redirect-url` | `ENTRA_INVITE_REDIRECT_URL` | HTTPS page to open after invitation redemption |

Helm mounts the three Azure values from the `juror` Key Vault. Set
`ENTRA_INVITE_REDIRECT_URL` in the deployment environment for the intended ER portal.
