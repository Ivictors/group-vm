# Contributing, Git, and quality

## Required workflow
- Every change references a GitHub Issue with an objective, scope, out-of-scope items, dependencies, and verifiable criteria.
- `docs/PRODUCT.md` and `docs/ARCHITECTURE.md` define behavior and responsibilities; consult the approved GitHub Issue for the objective, dependencies, and acceptance criteria.
- Use one branch per issue in the project directory. Feature, fix, documentation, and chore PRs target `develop`; only an approved release PR promotes `develop` to `main`. Do not develop directly on `main` or `develop`.
- Branches: `feature/NN-description`, `fix/NN-description`, `docs/NN-description`, `chore/NN-description`.
- Commits: Conventional Commits, without secrets or generated artifacts.

```bash
git fetch origin
# With a clean directory and an up-to-date main branch, create the issue branch:
git switch develop
git pull --ff-only origin develop
git switch -c feature/NN-description
# Implement and run applicable local tests/checks before pushing;
# use the service's Maven Wrapper when available. Replace NN and description.
git status --short
git diff --check
# Commit and PR require human approval.
git push -u origin feature/NN-description
gh pr create --web --base develop --head feature/NN-description
# After merge and issue closure, once you confirm no work remains unmerged:
git switch develop
git pull --ff-only origin develop
git branch -d feature/NN-description
# Check the GitHub setting before relying on automatic remote-branch deletion.
```

## Release flow

`main` contains only stable releases. After the MVP acceptance criteria, required checks, documented self-review, and rollback evidence are complete on `develop`, open a release PR from `develop` to `main`. Merge and deployment require separate explicit action by the maintainer. A second reviewer is not required while the project has one maintainer. Tag the resulting commit on `main` after the release is accepted.

## GitHub branch controls
The public repository has an active [Protect main ruleset](https://github.com/Ivictors/group-vm/rules/25986333) for `main`. It requires a PR, the `foundation` check on an up-to-date branch, and resolved review conversations. `develop` must receive equivalent protection for issue PRs and be the only integration branch for the MVP. Both branches must block direct pushes and force pushes. Required approval count remains zero while there is one maintainer because GitHub does not allow the PR author to approve their own PR. The author must record a self-review covering scope, risks, acceptance criteria, tests, and rollback. Verify the effective GitHub rules before relying on this configuration, since repository settings can change.

Use `area:<service-name>` labels for the eleven services in `docs/ARCHITECTURE.md`, plus `area:frontend`, `area:infrastructure`, and `area:governance`. The undated delivery milestones are Foundation, Commerce MVP, Intelligence MVP, and Launch readiness. Labels identify ownership; milestones group delivery goals, not implementation authorization.

## Test-driven development

TDD is the standard for new or changed executable behavior, including bug fixes. Work in small, approved increments using RED → GREEN → REFACTOR:

1. **RED:** Write a meaningful test for the intended behavior and run it before changing production code. Confirm that it fails for the expected reason.
2. **GREEN:** Make the smallest production change that passes the new test and the relevant existing tests.
3. **REFACTOR:** Improve the code without changing behavior, rerunning the relevant tests to confirm they still pass.

In the PR, report the RED failure, the GREEN and REFACTOR test commands and results, and any checks not run with reasons. A passing test does not guarantee absolute correctness. Documentation-only changes use applicable document checks; do not create an artificial failing test for them.

## Verification before push and merge

- Before every push, run existing tests, builds, and checks applicable to the change and available locally; fix failures before publishing.
- Record commands, results, and reasons for checks not run in the PR. CI-only tests must run and pass before merge; missing or mocked tests do not prove real integration.
- For API, framework, or tool decisions, consult current official documentation and record the link, relevant version, and consultation date in the PR.
- Review the README, contracts, and operational documentation when corresponding behavior changes.

## Definition of Ready
Approved issue, clear dependencies, defined contract, testable acceptance criteria, and identified risks.

## Definition of Done
- Acceptance criteria demonstrated; unit, integration, contract, and E2E tests as appropriate for the change.
- Build and required checks pass; logs contain no sensitive data.
- Authorization, validation, idempotency, failures, and observability reviewed where applicable.
- Versioned OpenAPI/event schemas and README/operational documentation updated when the corresponding behavior changes.
- PR includes risks, evidence, tests actually run, and a rollback plan when needed.
- Maintainer self-review recorded, conversations resolved, and merge authorized. A second reviewer is optional while there is one maintainer. Record completion in the issue.

## PR review
Check service boundaries, data ownership, contract compatibility, migrations, replay behavior, retries, and partial failures.

## CI policy
CI must check changed services individually and run distributed integrations that are not feasible locally. The `catalog` job runs on every PR so its check remains available as a required check. It runs catalog unit tests, PostgreSQL integration tests twice against the same database, and a Java 21 build. Run the equivalent commands from `services/catalog-service` with `mvn test`, `mvn test -Pintegration` twice against an isolated PostgreSQL 18.6 database, and `mvn package -DskipTests`; the package step skips only the tests already run. See the service README for connection variables.

The `foundation` job does not validate Java. The `catalog` check must be configured as required for PRs into `develop` before relying on it as a merge gate; this workflow alone cannot enforce branch protection. JaCoCo, Spotless, Gitleaks, static analysis, and dependency/image scans remain for later issues. Deploy only immutable images. No automatic production rollout without approval.

The `frontend` job runs on every PR with Node 24.18.0. From `frontend/`, run `npm ci`, `npm test -- --watch=false`, and `npm run build` for equivalent local checks. Test and build failures fail the job, with details in the GitHub Actions logs. The job does not run a real browser-to-API end-to-end test. The `frontend` check is not required by the `develop` ruleset: before each merge, the maintainer must inspect its latest result and record the review in the PR. GitHub may allow a merge with a failed or pending frontend check if this manual step is missed.

## Independence and daily development
- Each service has its own build, database, code, and tests. HTTP or event mocks are allowed; tests do not import another service's entities, repositories, or migrations.
- Run only the services and infrastructure required by the task. Kafka, Kong, Keycloak, and Kubernetes need not stay running on the notebook.
- Do not confuse mocked tests with real integration tests. State which ran and which remain for CI or a remote environment.
