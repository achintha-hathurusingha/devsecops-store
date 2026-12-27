# Phase 9B — VM 209 Runtime Gate Operational Hardening & Runbook

## 1. Architecture & Trust Boundaries

The live runtime security gate spans two Proxmox VMs orchestrated by GitLab SaaS CI (`project_id=89932792`):

- **VM 207 (`devops-runner-01`, `devops-builder-01`)**: Builds, scans, packages OCI archives rootlessly, and connects to VM 209 over restricted SSH as unprivileged user `deployer` (UID `1001`).
- **VM 209 (`devops-staging-01`, `10.8.158.62`)**:
  - **Untrusted / restricted ingress boundary (`deployer`)**: Forced-command dispatcher `/usr/local/sbin/gitlab-testing-dispatch` permits only `health-check`, `upload-artifact <pid> <file> <size> <sha256>`, and zero-argument `runtime-test-live`. `deployer` has **no** Docker group membership, **no** shell/PTY/TCP-forwarding/SFTP, and **no** read access to SQLite (`state.db`), GitLab API tokens, or `evidence/`. Its only read outside `incoming/` is the root-maintained, read-only numeric pipeline ledger `/var/lib/gitlab-testing/state/claimed-pipelines.txt` (`0640 root:deployer`).
  - **Privileged trusted executor (`root`)**: `/usr/local/sbin/gitlab-testing-live-run.py` authenticates `CI_JOB_TOKEN` via stdin, fetches independent evidence directly from GitLab API, quarantines, verifies, imports via Skopeo, runs `55` runtime security checks + `64` application smoke assertions (`119/119`), and cleans up all disposable containers, networks, volumes, and secrets.
  - **Administrator-only operations (`root`)**: `/usr/local/sbin/gitlab-testing-ops.py` (`0700 root:root`, never exposed to `deployer` or `sudoers`) manages recovery, retention, pinning, ledger reconciliation, and explicit incoming cleanup.

---

## 2. Lock Hierarchy (Deadlock Prevention)

All runtime and operational scripts follow a strict non-blocking (`LOCK_EX | LOCK_NB`) acquisition hierarchy:

1. `/var/lib/gitlab-testing/transactions/live.lock` (Level 1 — transaction serialization)
2. `/opt/gitlab-testing-runtime/runtime.lock` (Level 2 — Docker Compose runtime execution)
3. `/var/lib/gitlab-testing/incoming` directory FD (`O_RDONLY | O_DIRECTORY | O_NOFOLLOW`, Level 3 — upload ingress)

| Component | Locks Acquired | Notes |
|---|---|---|
| `gitlab-testing-receive.py` (`deployer`) | Level 3 (`incoming`) | Checks `claimed-pipelines.txt` under Level 3 lock |
| `gitlab-testing-live-run.py` (`root`) | Level 1 → Level 3 (released) → Level 2 (via `run-runtime-live.sh`) | Never holds Level 2/3 while requesting Level 1 |
| `gitlab-testing-ops.py` (`root`) | Level 1 → Level 2 → Level 3 | Rejects immediately if any CI job or upload is active |
| `install.py` (`root`) | Level 1 → Level 2 → Level 3 | Blocks install/rollback during active runs |

---

## 3. Operational Runbook

All commands below are **administrator-only** (`sudo` as `rocky` / `root` on VM 209):

### 3.1 Status & Disk Admission Check
```bash
sudo /usr/bin/python3 -I /usr/local/sbin/gitlab-testing-ops.py status
sudo /usr/bin/python3 -I /usr/local/sbin/gitlab-testing-ops.py disk-check
```
- **Admission thresholds** (checked on `/var/lib/gitlab-testing` and dynamically discovered Docker `data-root` via `docker info --format '{{.DockerRootDir}}'`):
  - **Warn:** `>= 70%` disk utilization.
  - **Reject new transactions:** `>= 80%` disk utilization **or** `< 10 GiB` free.
- **Admission limits vs. enforced filesystem quotas:** Admission control is a pre-flight software gate evaluated at transaction start. It prevents launching a new run when space is tight, but it cannot enforce a hard kernel ceiling against a runaway container or host process mid-run. True hard quotas require OS-level XFS project quotas (`xfs_quota`), dedicated LVM volumes, or Docker storage-driver size limits.

### 3.2 Interrupted-Transaction Recovery
When a run is hard-killed (power loss, OOM, host reboot) leaving a transaction outside `('PASSED', 'FAILED')`:
```bash
sudo /usr/bin/python3 -I /usr/local/sbin/gitlab-testing-ops.py recover
```
- Acquires all 3 locks; refuses if any live job or upload is active.
- **Ambiguity rejection:** Refuses automatically if (a) more than one interrupted transaction exists, (b) Docker resources exist for any foreign `gitlab-testing-<other>` project, or (c) `/opt/gitlab-testing-runtime/config/secrets` exists while the interrupted transaction is in a pre-`TESTING` state.
- Removes **only** `<pid>`-scoped Docker containers/networks/volumes (`label=com.docker.compose.project=gitlab-testing-<pid>`), verified-ownership secrets, `quarantine/<pid>`, and exact `<pid>` incoming files.
- **Verify-before-transition:** Marks the transaction `FAILED` in SQLite only after confirming zero residual resources remain; never auto-resumes.
- **Validation scope note:** Interrupted-transaction recovery (`recover`), cleanup-failure handling, and all three ambiguity rejections have been validated in isolated synthetic fixtures (temporary directories, SQLite test databases, and mocked Docker resources), **not** through an actual abrupt kill/power-loss termination of the live runtime stack.

### 3.3 Retention & Pinning Policy
- **Policy:** Retains the latest **3 `PASSED`** and latest **2 `FAILED`** unpinned pipeline artifact sets (`verified/<pid>` + `staging/devops-store-{backend,frontend}:p<pid>` Docker tags) **in addition to** built-in protected baselines (`3192346045`, `3193358662`) and any explicitly pinned pipelines in `/var/lib/gitlab-testing/transactions/pinned.json`.
- **Clock-independent ordering:** Uses monotonic SQLite `MAX(events.event_id)` (tie-broken by numeric `pipeline_id`) rather than wall-clock timestamps.
- **Dry-run and apply:**
  ```bash
  sudo /usr/bin/python3 -I /usr/local/sbin/gitlab-testing-ops.py retention --dry-run
  sudo /usr/bin/python3 -I /usr/local/sbin/gitlab-testing-ops.py pin <pipeline_id>
  sudo /usr/bin/python3 -I /usr/local/sbin/gitlab-testing-ops.py unpin <pipeline_id>
  # Apply only after reviewing dry-run output:
  sudo /usr/bin/python3 -I /usr/local/sbin/gitlab-testing-ops.py retention --apply
  ```
- **Docker reclaim figures are estimates:** Unshared `RootFS.Layers` heuristics provide an estimate only and are paired with `docker system df`; actual physical reclamation on overlay2/containerd may differ. Global `docker system prune` is never used.
- **Indefinite audit growth limitation:** Retention **never** deletes SQLite `transactions`/`events`, `evidence/<pid>` (~2 MiB/run of authorization snapshots and Trivy/SBOM/secret reports), or `claimed-pipelines.txt` entries. This guarantees retention can never make an old pipeline eligible for replay, but means audit storage grows monotonically and will require a future cold-storage/archival policy.

### 3.4 Rejected-Retry & Orphan Incoming Cleanup
- `gitlab-testing-receive.py` checks `/var/lib/gitlab-testing/state/claimed-pipelines.txt` under the `incoming` lock and fails closed if the ledger is missing, symlinked, group/world-writable, non-root-owned, or malformed.
- `gitlab-testing-live-run.py` reconciles `claimed-pipelines.txt` from SQLite at startup under `live.lock` and performs a **pre-claim ledger reservation** (`sync_ledger(extra_pids=(pid,))` atomically `fsync`'d **before** `tx['claim']()` commits) so no crash window exists where SQLite has claimed a pipeline without the ledger blocking re-uploads.
- To clean leftover incoming files for a **terminal** (`PASSED`/`FAILED`) transaction:
  ```bash
  sudo /usr/bin/python3 -I /usr/local/sbin/gitlab-testing-ops.py clear-rejected <pipeline_id>
  ```
- To clean **unclaimed** orphan uploads (separate explicit admin authorization):
  ```bash
  sudo /usr/bin/python3 -I /usr/local/sbin/gitlab-testing-ops.py clear-orphan-incoming <pipeline_id> --i-understand-unclaimed
  ```

---

## 4. Rollback Procedure

Reviewed installation sources, the installer itself, and SHA-256-verified backups are staged under root-owned `/root/phase9b-hardening/` (`0700 root:root`). To roll back (while no CI job is active), execute **exclusively** from the verified root-owned staging path:

```bash
sudo /usr/bin/python3 -I /root/phase9b-hardening/install.py rollback
```
- Refuses execution if invoked from any non-root or non-staging path (e.g., `/home/rocky/`).
- Acquires all 3 locks, verifies backup SHA-256 hashes against `manifest.json`, atomically restores `/usr/local/sbin/gitlab-testing-live-run.py`, `/usr/local/sbin/gitlab-testing-receive.py`, and `/opt/gitlab-testing-runtime/scripts/smoke-test.py`, removes `/usr/local/sbin/gitlab-testing-ops.py` and `/var/lib/gitlab-testing/state/claimed-pipelines.txt`, and restores SELinux contexts (`restorecon -RF`).
- Preserves SQLite `transactions`/`events`, `evidence/`, `verified/`, and Docker images.

---

## 5. Known Limitations & Security Decision Log

1. **VM 209 Clock Synchronization (`+61s` drift):** Inherited from the Proxmox host KVM clock while outbound campus UDP/123 (NTP) is blocked. Retention ordering was intentionally decoupled from wall-clock timestamps using SQLite `event_id` sequencing.
2. **Smoke-test JSON handling (Phase 9A lesson):** `smoke-test.py` validates HTTP status and JSON `Content-Type` before decoding JSON and emits only sanitized `HTTP <code>, content-type=<ct>` diagnostics — never response bodies, credentials, or JWTs.
3. **Database & cache runtime images (Phase 9C/9D):**
   - **Superseded on 2026-12-28.** The Percona and Valkey images below gained new HIGH vulnerabilities, 3 of them in Percona with no fix. CI now uses a patched build of the official MySQL 8.4.13 image and Valkey 8.1.13, with no accepted risks. VM 209 must be moved to the same images: see [VM209_DATABASE_IMAGE_SWITCH.md](VM209_DATABASE_IMAGE_SWITCH.md). The entries below record the earlier setup.
   - VM 209 runtime stack uses digest-pinned `percona/percona-server@sha256:b07e51c6f1875e52db619aca6cf2da877cadbc22185186396085ef51b3c657df` (`8.4.13-13`, native UID `1001`, `--partial-revokes=ON` blocking wildcard `_` schema grants) and `valkey/valkey@sha256:bed06242130285d540e3ab29a3a4128b72a05aeef0753d89320d5c1bd9a3998f` (`valkey:8-alpine`, UID `999:1000`, `0` CVEs, authenticated `valkey-cli ping | grep -qx PONG`). All four containers run with `cap_drop: [ALL]`, zero `cap_add`, and `CapEff=0`.
   - `scan-runtime-dependencies` (CI) and `gitlab-testing-dep-policy.py` (VM 209) enforce zero CRITICAL, zero fixable HIGH, zero unapproved HIGH, and a 30-day testing-only risk acceptance (expiring `2027-01-13T00:00:00Z`) for Percona's 4 unfixed RHEL/UBI 9 HIGH RPMs (`CVE-2026-143951` in `dbus`/`dbus-common`, `CVE-2026-137992` & `CVE-2026-76641` in `expat`). Not approved for production (AWS production target is managed Amazon RDS for MySQL 8.4).
   - CI `integration-backend` service container is likewise pinned to `percona/percona-server@sha256:b07e51c6...` (same 0 CRITICAL / 4 unfixed RHEL/UBI 9 HIGH profile, replacing floating `mysql:8.4` with 2 CRITICAL + 61 fixed HIGHs).
4. **Main-branch authorization (Phase 9D):**
   - Protected `main` and protected `feature/container-image-security` are both authorized in VM 209 (`gitlab-testing-live-policy.py`, `gitlab-testing-live-run.py`, `gitlab-testing-fetch-live.py`, `gitlab-testing-transaction.py`).
   - On `main`, `testing-connectivity` and VM 209's live authorization additionally require `sonar-backend` and `sonar-frontend` (`-Dsonar.qualitygate.wait=true`, `allow_failure: false`) to succeed, and `verify-release` requires `testing-connectivity` (`15` total CI jobs on `main`, `13` on `feature/container-image-security`).
