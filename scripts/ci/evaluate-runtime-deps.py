#!/usr/bin/python3
"""Mandatory runtime dependency vulnerability policy evaluator (Phase 9C).

Used identically in GitLab CI (`scan-runtime-dependencies`) and independently on
VM 209 (`verify_live()`). Enforces:
- Exact pinned linux/amd64 digests for Percona Server 8.4 and Valkey 8 Alpine.
- Zero CRITICAL vulnerabilities.
- Zero fixable HIGH vulnerabilities.
- Zero newly discovered / unapproved HIGH vulnerabilities.
- Zero embedded secrets.
- Valid CycloneDX SBOMs.
- Valid Trivy 0.77.0 scanner version and non-stale vulnerability DB (<= 48h).
- Explicit, temporary (30-day), digest-specific testing-only risk acceptance for
  the 4 currently unfixed Percona UBI 9 HIGH findings — automatically rejected
  upon expiration.

NOT approved for production deployment.
"""
import argparse
import json
import re
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

EXPECTED_TRIVY_VERSION = "0.77.0"
MAX_DB_AGE_HOURS = 48

APPROVED_DEPS = {
    "mysql": {
        "repository": "percona/percona-server",
        "digest": "sha256:b07e51c6f1875e52db619aca6cf2da877cadbc22185186396085ef51b3c657df",
        "platform": "linux/amd64",
    },
    "redis": {
        "repository": "valkey/valkey",
        "digest": "sha256:bed06242130285d540e3ab29a3a4128b72a05aeef0753d89320d5c1bd9a3998f",
        "platform": "linux/amd64",
    },
}

# Explicit, temporary, digest-specific risk acceptance (VM 209 isolated testing ONLY).
RISK_ACCEPTANCE = {
    "scope": "vm209-isolated-testing-only",
    "production_approved": False,
    "approved_at": "2026-12-14T00:00:00Z",
    "expires_at": "2026-12-01T00:00:00Z",
    "entries": {
        "sha256:b07e51c6f1875e52db619aca6cf2da877cadbc22185186396085ef51b3c657df": [
            {"cve": "CVE-2026-143951", "pkg": "dbus", "severity": "HIGH", "reason": "Unfixed upstream RHEL/UBI 9; no D-Bus daemon runs in isolated container"},
            {"cve": "CVE-2026-143951", "pkg": "dbus-common", "severity": "HIGH", "reason": "Unfixed upstream RHEL/UBI 9; no D-Bus daemon runs in isolated container"},
            {"cve": "CVE-2026-137992", "pkg": "expat", "severity": "HIGH", "reason": "Unfixed upstream RHEL/UBI 9; XML parser not exposed to untrusted external XML"},
            {"cve": "CVE-2026-76641", "pkg": "expat", "severity": "HIGH", "reason": "Unfixed upstream RHEL/UBI 9; XML parser not exposed to untrusted external XML"},
        ]
    },
}


class PolicyError(RuntimeError):
    pass


def parse_iso8601(ts):
    if not isinstance(ts, str) or not ts.strip():
        raise PolicyError(f"Invalid ISO-8601 timestamp: {ts!r}")
    s = ts.strip()
    if s.endswith("Z"):
        s = s[:-1] + "+00:00"
    # Truncate nanoseconds to microseconds if present
    m = re.match(r"^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})\.(\d+)([+-]\d{2}:\d{2})$", s)
    if m:
        s = f"{m.group(1)}.{m.group(2)[:6].ljust(6, '0')}{m.group(3)}"
    dt = datetime.fromisoformat(s)
    if dt.tzinfo is None:
        raise PolicyError(f"Timestamp missing timezone: {ts!r}")
    return dt.astimezone(timezone.utc)


def load_json(path, label):
    p = Path(path)
    if not p.is_file() or p.stat().st_size == 0:
        raise PolicyError(f"Missing or empty required evidence file: {label} ({p.name})")
    try:
        return json.loads(p.read_text(encoding="utf-8"))
    except Exception as exc:
        raise PolicyError(f"Malformed JSON in {label}: {type(exc).__name__}") from None


def evaluate_dependencies(
    deps_dir,
    *,
    now_utc=None,
    compose_path=None,
    docker_digests=None,
):
    """Evaluate all dependency scan evidence and return structured decision dict.

    Raises PolicyError on any violation (fail closed).
    """
    deps_dir = Path(deps_dir)
    now = now_utc.astimezone(timezone.utc) if now_utc else datetime.now(timezone.utc)
    reasons = []

    # 1. Scanner & vulnerability DB metadata check
    try:
        meta = load_json(deps_dir / "scanner-metadata.json", "scanner-metadata.json")
    except PolicyError as e:
        raise PolicyError(str(e)) from None

    if meta.get("scanner_exit_code") != 0:
        reasons.append(f"Scanner reported non-zero exit code: {meta.get('scanner_exit_code')}")
    if meta.get("trivy_version") != EXPECTED_TRIVY_VERSION:
        reasons.append(f"Unexpected Trivy version: {meta.get('trivy_version')} (expected {EXPECTED_TRIVY_VERSION})")

    db_updated_raw = meta.get("db_updated_at")
    try:
        db_updated = parse_iso8601(db_updated_raw)
        age = now - db_updated
        if age > timedelta(hours=MAX_DB_AGE_HOURS):
            reasons.append(f"Stale Trivy vulnerability DB: age={age.total_seconds() / 3600:.1f}h > {MAX_DB_AGE_HOURS}h")
        if age < timedelta(hours=-2):
            reasons.append(f"Invalid future Trivy DB timestamp: {db_updated_raw}")
    except PolicyError as e:
        reasons.append(f"Invalid scanner DB metadata: {e}")

    # 2. Risk acceptance expiration check
    expires_at = parse_iso8601(RISK_ACCEPTANCE["expires_at"])
    acceptance_expired = now > expires_at

    # 3. Optional runtime.compose.yaml digest binding check (used on VM 209)
    compose_text = None
    if compose_path is not None:
        cp = Path(compose_path)
        if not cp.is_file():
            reasons.append(f"Missing runtime compose file: {cp}")
        else:
            compose_text = cp.read_text(encoding="utf-8")

    per_service = {}

    for svc, spec in APPROVED_DEPS.items():
        expected_digest = spec["digest"]
        expected_repo = spec["repository"]
        expected_ref_suffix = f"{expected_repo}@{expected_digest}"

        try:
            ident = load_json(deps_dir / f"{svc}-identity.json", f"{svc}-identity.json")
            vuln = load_json(deps_dir / f"{svc}-vulnerabilities.json", f"{svc}-vulnerabilities.json")
            sec = load_json(deps_dir / f"{svc}-secrets.json", f"{svc}-secrets.json")
            sbom = load_json(deps_dir / f"{svc}-sbom.cdx.json", f"{svc}-sbom.cdx.json")
        except PolicyError as e:
            reasons.append(str(e))
            continue

        # Digest & platform identity checks
        if ident.get("digest") != expected_digest:
            reasons.append(f"{svc}: identity digest mismatch ({ident.get('digest')} != {expected_digest})")
        if ident.get("platform") != spec["platform"]:
            reasons.append(f"{svc}: platform mismatch ({ident.get('platform')} != {spec['platform']})")

        repo_digests = (vuln.get("Metadata") or {}).get("RepoDigests") or []
        if not any(expected_digest in d for d in repo_digests):
            reasons.append(f"{svc}: Trivy report RepoDigests do not contain approved digest {expected_digest}")

        if compose_text is not None and expected_ref_suffix not in compose_text:
            reasons.append(f"{svc}: runtime.compose.yaml does not reference {expected_ref_suffix}")

        if docker_digests is not None:
            actual_d = docker_digests.get(svc)
            if not actual_d or expected_digest not in actual_d:
                reasons.append(f"{svc}: local Docker image digest mismatch ({actual_d} vs {expected_digest})")

        # SBOM check
        if sbom.get("bomFormat") != "CycloneDX" or not (sbom.get("components") or []):
            reasons.append(f"{svc}: invalid or empty CycloneDX SBOM")

        # Embedded secrets check
        secret_count = 0
        for res in sec.get("Results") or []:
            secret_count += len(res.get("Secrets") or [])
        if secret_count > 0:
            reasons.append(f"{svc}: embedded secrets detected ({secret_count})")

        # Vulnerability policy evaluation
        allowed_pairs = {
            (e["cve"], e["pkg"])
            for e in RISK_ACCEPTANCE["entries"].get(expected_digest, [])
        }
        counts = {"CRITICAL": 0, "HIGH": 0, "MEDIUM": 0, "LOW": 0}
        accepted_high = []
        rejected_vulns = []

        for res in vuln.get("Results") or []:
            for v in res.get("Vulnerabilities") or []:
                sev = v.get("Severity", "UNKNOWN")
                if sev in counts:
                    counts[sev] += 1
                cve = v.get("VulnerabilityID", "")
                pkg = v.get("PkgName", "")
                fixed = (v.get("FixedVersion") or "").strip()

                if sev == "CRITICAL":
                    rejected_vulns.append(f"{svc}: CRITICAL {cve} in {pkg} (fixed={fixed or 'none'})")
                elif sev == "HIGH":
                    if fixed:
                        rejected_vulns.append(f"{svc}: fixable HIGH {cve} in {pkg} (fixed={fixed})")
                    elif (cve, pkg) not in allowed_pairs:
                        rejected_vulns.append(f"{svc}: unapproved HIGH {cve} in {pkg}")
                    elif acceptance_expired:
                        rejected_vulns.append(f"{svc}: EXPIRED risk acceptance for HIGH {cve} in {pkg} (expired {RISK_ACCEPTANCE['expires_at']})")
                    else:
                        accepted_high.append({"cve": cve, "pkg": pkg, "severity": sev})

        reasons.extend(rejected_vulns)
        per_service[svc] = {
            "repository": expected_repo,
            "digest": expected_digest,
            "platform": spec["platform"],
            "counts": counts,
            "accepted_high": accepted_high,
            "secrets": secret_count,
            "sbom_components": len(sbom.get("components") or []),
        }

    decision = {
        "policy_version": "phase9c-v1",
        "evaluated_at": now.isoformat(),
        "trivy_version": meta.get("trivy_version"),
        "db_updated_at": db_updated_raw,
        "risk_acceptance_scope": RISK_ACCEPTANCE["scope"],
        "risk_acceptance_production_approved": RISK_ACCEPTANCE["production_approved"],
        "risk_acceptance_expires_at": RISK_ACCEPTANCE["expires_at"],
        "decision": "PASS" if not reasons else "REJECT",
        "reasons": reasons,
        "services": per_service,
    }
    return decision


def main(argv=None):
    parser = argparse.ArgumentParser(description="Evaluate Phase 9C runtime dependency scan policy")
    parser.add_argument("--deps-dir", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--compose", default=None)
    args = parser.parse_args(argv)

    try:
        decision = evaluate_dependencies(args.deps_dir, compose_path=args.compose)
    except PolicyError as err:
        decision = {
            "policy_version": "phase9c-v1",
            "evaluated_at": datetime.now(timezone.utc).isoformat(),
            "decision": "REJECT",
            "reasons": [str(err)],
            "services": {},
        }

    out = Path(args.output)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(decision, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(json.dumps(decision, indent=2, sort_keys=True))

    if decision["decision"] != "PASS":
        print("DEPENDENCY POLICY REJECTED:", "; ".join(decision["reasons"]), file=sys.stderr)
        return 1
    print("PASS: Runtime dependency vulnerability policy satisfied (testing-only risk acceptance)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
