#!/usr/bin/python3
"""Move VM 209 from the Percona image to the patched MySQL image, and to the new Valkey image.

Run as root on VM 209:
  check   show what would change (default, changes nothing)
  apply   back up the files, then change them
  undo    restore the backup

Every edit must match the current file exactly once. If anything differs, nothing is written.
See docs/VM209_DATABASE_IMAGE_SWITCH.md.
"""
import argparse
import difflib
import fcntl
import os
import subprocess
import sys
from pathlib import Path

MYSQL_REPO = "registry.gitlab.com/devops-labs5553649/p01-java-aws-3tier/java-login-app/mysql"
MYSQL_DIGEST = "sha256:879fed542bbb81146e8f1e24c0cabc90a0f44602b3c0ea33659bc9cf3345972e"
VALKEY_DIGEST = "sha256:082126f460d612af52b7266ca1b20e870a2f03487c680fabd1d6c053f6d2d6b1"
OLD_MYSQL_DIGEST = "sha256:b07e51c6f1875e52db619aca6cf2da877cadbc22185186396085ef51b3c657df"
OLD_VALKEY_DIGEST = "sha256:bed06242130285d540e3ab29a3a4128b72a05aeef0753d89320d5c1bd9a3998f"
IMAGES = (f"{MYSQL_REPO}@{MYSQL_DIGEST}", f"docker.io/valkey/valkey@{VALKEY_DIGEST}")

SBIN = "usr/local/sbin"
RUNTIME = "opt/gitlab-testing-runtime"
COMPOSE = f"{RUNTIME}/compose/runtime.compose.yaml"
BACKUP = "root/vm209-db-image-switch-backup"
LOCKS = ("var/lib/gitlab-testing/transactions/live.lock", f"{RUNTIME}/runtime.lock")

ACCEPTED = f'''    "entries": {{
        "{OLD_MYSQL_DIGEST}": [
            {{"cve": "CVE-2026-143951", "pkg": "dbus", "severity": "HIGH", "reason": "Unfixed upstream RHEL/UBI 9; no D-Bus daemon runs in isolated container"}},
            {{"cve": "CVE-2026-143951", "pkg": "dbus-common", "severity": "HIGH", "reason": "Unfixed upstream RHEL/UBI 9; no D-Bus daemon runs in isolated container"}},
            {{"cve": "CVE-2026-137992", "pkg": "expat", "severity": "HIGH", "reason": "Unfixed upstream RHEL/UBI 9; XML parser not exposed to untrusted external XML"}},
            {{"cve": "CVE-2026-76641", "pkg": "expat", "severity": "HIGH", "reason": "Unfixed upstream RHEL/UBI 9; XML parser not exposed to untrusted external XML"}},
        ]
    }},
'''

EDITS = {
    f"{SBIN}/gitlab-testing-dep-policy.py": [
        ("- Exact pinned linux/amd64 digests for Percona Server 8.4 and Valkey 8 Alpine.",
         "- Exact pinned linux/amd64 digests for the patched MySQL 8.4 image and Valkey 8 Alpine."),
        ("- Explicit, temporary (30-day), digest-specific testing-only risk acceptance for\n"
         "  the 4 currently unfixed Percona UBI 9 HIGH findings \u2014 automatically rejected\n"
         "  upon expiration.\n",
         "- Explicit, temporary, digest-specific testing-only risk acceptance, automatically\n"
         "  rejected upon expiration. No findings are accepted at present.\n"),
        (ACCEPTED, '    "entries": {},\n'),
        ('"repository": "percona/percona-server"', f'"repository": "{MYSQL_REPO}"'),
        (f'"digest": "{OLD_MYSQL_DIGEST}"', f'"digest": "{MYSQL_DIGEST}"'),
        (f'"digest": "{OLD_VALKEY_DIGEST}"', f'"digest": "{VALKEY_DIGEST}"'),
    ],
    # The private image is not on Docker Hub, so only Docker Hub names get the docker.io prefix.
    f"{SBIN}/gitlab-testing-live-run.py": [
        ("""        ref = f"docker.io/{spec['repository']}@{spec['digest']}"\n""",
         """        registry = '' if spec['repository'].startswith('registry.gitlab.com/') else 'docker.io/'\n"""
         """        ref = f"{registry}{spec['repository']}@{spec['digest']}"\n"""),
    ],
    COMPOSE: [
        ("# Phase 9C: Percona Server 8.4 (native UID 1001)", "# Phase 9C: Patched MySQL 8.4 (UID 999)"),
        ("Percona/Valkey are pinned by digest", "MySQL/Valkey are pinned by digest"),
        (f"docker.io/percona/percona-server@{OLD_MYSQL_DIGEST}", IMAGES[0]),
        ('    command: ["--partial-revokes=ON"]\n', ""),
        (f"docker.io/valkey/valkey@{OLD_VALKEY_DIGEST}", IMAGES[1]),
    ],
    f"{RUNTIME}/scripts/generate-secrets.py": [
        ("# Percona Server 8.4 runs natively as UID/GID 1001:1001", "# The patched MySQL image runs as UID/GID 999:999"),
        ('put("mysql_root_password", 1001, 1001, root_pw)', 'put("mysql_root_password", 999, 999, root_pw)'),
        ('put("mysql_app_password", 1001, 1001, app_pw)', 'put("mysql_app_password", 999, 999, app_pw)'),
    ],
    # "_" is a wildcard in a schema grant. It is harmless if it is escaped while partial_revokes is
    # off, or unescaped while partial_revokes is on. Any other combination must still fail.
    f"{RUNTIME}/scripts/verify-runtime.py": [
        ('    ("mysql", "mysqld", "1001"),', '    ("mysql", "mysqld", "999"),'),
        ("    and set(lines) in expected_variants\n    and partial_revokes_on\n",
         "    and pr_res.returncode == 0\n"
         "    and set(lines) == expected_variants[1 if partial_revokes_on else 0]\n"),
    ],
}


def fail(message):
    sys.exit(f"ERROR: {message}")


def planned(root):
    """Return {path: (old text, new text)}; stop if any file is not exactly as expected."""
    plan = {}
    for name, edits in EDITS.items():
        path = root / name
        if path.is_symlink() or not path.is_file():
            fail(f"{path} is missing or not a regular file")
        old = new = path.read_bytes().decode("utf-8")
        for before, after in edits:
            if new.count(before) != 1:
                fail(f"{path}: expected exactly one match for {before[:70]!r}, found {new.count(before)}")
            new = new.replace(before, after)
        if name.endswith(".py"):
            compile(new, str(path), "exec")
        plan[path] = (old, new)
    return plan


def take_locks(root):
    held = []
    for name in LOCKS:
        path = root / name
        if not path.exists():
            continue
        handle = open(path, "rb")
        try:
            fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            fail("a staging test is running; try again when it has finished")
        held.append(handle)
    return held


def docker(*args, **kwargs):
    return subprocess.run(["/usr/bin/docker", *args], capture_output=True, text=True, **kwargs)


def write_in_place(path, text):
    # Keeps the owner, mode and SELinux label of the existing file.
    with open(path, "r+b") as handle:
        handle.write(text.encode("utf-8"))
        handle.truncate()
        handle.flush()
        os.fsync(handle.fileno())


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("action", nargs="?", default="check", choices=("check", "apply", "undo"))
    parser.add_argument("--root", type=Path, default=Path("/"), help=argparse.SUPPRESS)  # for tests
    args = parser.parse_args()
    root, live = args.root, args.root == Path("/")
    backup = root / BACKUP
    if live and os.geteuid() != 0:
        fail("run this as root")

    locks = take_locks(root)

    if args.action == "undo":
        saved = {root / name: backup / name for name in EDITS}
        if not all(copy.is_file() for copy in saved.values()):
            fail(f"no complete backup in {backup}")
        for path, copy in saved.items():
            write_in_place(path, copy.read_bytes().decode("utf-8"))
        backup.rename(backup.with_name(f"{backup.name}-restored-{os.getpid()}"))
        print("Restored the original files")
        return

    plan = planned(root)
    if live:
        missing = [image for image in IMAGES if docker("image", "inspect", image).returncode != 0]
        for image in missing:
            print(f"NOT PULLED YET: {image}")
        if missing and args.action == "apply":
            fail("pull the images above first")

    if args.action == "check":
        for path, (old, new) in plan.items():
            sys.stdout.writelines(difflib.unified_diff(
                old.splitlines(True), new.splitlines(True), str(path), "after", n=0))
        print("\nAll edits match. Nothing was changed.")
        return

    if backup.exists():
        fail(f"{backup} already exists; run undo first")
    for name in EDITS:
        copy = backup / name
        copy.parent.mkdir(parents=True, mode=0o700, exist_ok=True)
        copy.write_bytes((root / name).read_bytes())
    backup.chmod(0o700)
    for path, (_, new) in plan.items():
        write_in_place(path, new)

    if live:
        result = docker("compose", "--env-file", "/dev/null", "-f", f"/{COMPOSE}", "config", "--quiet",
                        env={"PATH": "/usr/sbin:/usr/bin:/sbin:/bin", "TEST_PIPELINE_ID": "1"})
        if result.returncode != 0:
            print(result.stderr, file=sys.stderr)
            fail("Docker rejects the new Compose file; run undo")
    print(f"Updated {len(plan)} files. Originals are in {backup}")
    del locks


if __name__ == "__main__":
    main()
