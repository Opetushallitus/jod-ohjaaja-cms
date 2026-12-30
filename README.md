# JOD Ohjaaja CMS

Part of the [Digital Service Ecosystem for Continuous Learning (JOD) project](https://wiki.eduuni.fi/pages/viewpage.action?pageId=404882394).

---

Copyright (c) 2025 The Finnish Ministry of Education and Culture, The Finnish
The Ministry of Economic Affairs and Employment, The Finnish National Agency of
Education (Opetushallitus) and The Finnish Development and Administration centre
for ELY Centres and TE Offices (KEHA).

Licensed under the European Union Public Licence EUPL-1.2 or later.

---

## Getting Started

This is a Liferay Workspace for **Liferay DXP Free Tier**.

### Prerequisites

- Java 21
- Gradle
- Docker
- Docker Compose

### Activation key

Free Tier needs an XML activation key from [Liferay Marketplace](https://marketplace.liferay.com/p/liferay-dxp-free-tier) (**Liferay DXP – Free Tier** → **Get Activation Key**). Do not commit the key to git.

| Environment | Where the key goes |
| --- | --- |
| Local | Copy to `local/license/` as `activation-key*.xml` (exactly one file) |
| AWS (dev / test / prod) | Injected automatically at container start via the ECS task definition (`LIFERAY_ACTIVATION_KEY_XML`) |

### Local development

```sh
./gradlew clean buildDockerImage
docker compose up
```

`buildDockerImage` syncs `.env` (`LIFERAY_DXP_TAG`) from `gradle.properties` automatically.

When the environment is running, deploy module changes without a restart:

```sh
./gradlew deploy
```

### One-shot database upgrade (local)

To run a database upgrade against a DB copy, temporarily uncomment in [docker-compose.yml](docker-compose.yml):

```yaml
- LIFERAY_UPGRADE_PERIOD_DATABASE_PERIOD_AUTO_PERIOD_RUN=true
```

Then `docker compose up` once, and comment the line back out for normal use.

Schema upgrades are permanent — snapshot or copy the database first. Never use `docker compose down -v` or delete `local/data` to clear a startup error; both destroy local data permanently.

```sh
docker exec postgres1 pg_dump -U liferay -Fc lportal > lportal-$(date +%Y%m%d).dump
tar -czf local-data-$(date +%Y%m%d).tar.gz local/data
```

---

## Liferay version

### Sources of truth

| What | Where |
| --- | --- |
| Liferay product + Docker base image | [`gradle.properties`](gradle.properties) (`liferay.workspace.product`, `liferay.workspace.docker.image.liferay`) |
| Shared library / plugin versions | [`gradle/libs.versions.toml`](gradle/libs.versions.toml) |

Confirm the target tag is still Free Tier–eligible on [Community Downloads](https://www.liferay.com/downloads-community) before upgrading.

### Bumping the version

1. Update `liferay.workspace.product` and `liferay.workspace.docker.image.liferay` in `gradle.properties` (keep them aligned).
2. Check whether newer `com.liferay.portal.test` / `com.liferay.portal.test.integration` versions have been published and refresh the `portal-test` / `portal-test-integration` pins in [`gradle/libs.versions.toml`](gradle/libs.versions.toml). They are **not** managed by `release.dxp.bom` or `release.dxp.api`, so they do not follow `liferay.workspace.product` on their own. The file documents the lookup commands.
3. Locally: `./gradlew clean buildDockerImage` (or `./gradlew syncDockerEnv` if you only need `.env` updated), then verify with `docker compose up` / tests.
4. Run the frontend resource regression check against the local instance: `scripts/check-frontend-resources.sh http://localhost:8080/ohjaaja/cms`. Every resource must report `OK`. **Never go below 2026.Q2** — the 2026.Q1 line cannot serve these resources at a multi-segment context path such as `/ohjaaja/cms`. See [docs/CONTEXT_PATH_REGRESSION.md](docs/CONTEXT_PATH_REGRESSION.md).
5. Run `./gradlew testWithDockerContainer` to confirm the integration tests still compile and pass against the new runtime.
6. Merge to `main`. The build packages an image from the new Docker base. While `gradle.properties` differs from GitHub variable `JOD_LIFERAY_DOCKER_IMAGE`, `upgrade_check` **skips** normal auto-deploy.
7. Run workflow **`upgrade_liferay`** per environment (**dev → test → production**). It snapshots Aurora, deploys with DB auto-upgrade enabled, and waits for stability.
8. After all environments are on the new image, set `JOD_LIFERAY_DOCKER_IMAGE` to the same value as `liferay.workspace.docker.image.liferay` so normal `deploy` jobs run again.

See also [docs/WORKFLOW_METRICS.md](docs/WORKFLOW_METRICS.md) for the known Free Tier Workflow Metrics startup exception and mitigation, and [docs/CONTEXT_PATH_REGRESSION.md](docs/CONTEXT_PATH_REGRESSION.md) for why the multi-segment context path `/ohjaaja/cms` requires 2026.Q2 or newer.

---

## Content types in the backend

The CMS tells jod-ohjaaja whether a content is an article or news with
`PUT /internal-api/sisallot/{erc}` whenever it is published or edited
(`modules/jod-ohjaaja-cms-content-type`). The call is made in the background and retried three
times in about six minutes. After that it is logged as an error, but the publication always
succeeds. Retries waiting when the node stops are lost.

To send the types of all published contents, use **Ohjaaja → Sisältötyypit** (Content Types) in the
site administration as an administrator. Run it once in every environment after the first
deployment, and again if some types are missing or wrong.

| Setting | Where |
| --- | --- |
| `ohjaaja.backend.url`, `ohjaaja.backend.content.types.api.path` | `configs/*/portal-ext.properties`. Without the path the types are not sent. |
| `JOD_BACKEND_TOKEN_URL`, `JOD_BACKEND_CLIENT_ID`, `JOD_BACKEND_CLIENT_SECRET` | Environment of the ECS task (jod-infra). Without the token URL the backend is called without a token, which only a locally run backend allows. |

---

## Testing

### Running the unit tests

```sh
./gradlew test
```

Runs the plain JUnit tests without Docker. The `*-test` integration test modules are skipped. CI and the pre-push hook run these too.

### Running all integration tests

```sh
./gradlew testWithDockerContainer
```

Builds and starts a Liferay test container, runs the tests of every module ending with `-test` inside it, and cleans up afterwards. A combined HTML report is written to `build/reports/integration-tests/index.html`.

See [docs/INTEGRATION_TESTS.md](docs/INTEGRATION_TESTS.md) for how the tests work, running single modules or test classes, and adding new test modules.
