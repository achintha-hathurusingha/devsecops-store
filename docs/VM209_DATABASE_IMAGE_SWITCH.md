# Move VM 209 to the patched MySQL and Valkey images

VM 209 keeps its own copy of the approved images. Until it matches CI, it rejects every release. Do steps 1 to 4 just before merging the branch that pins the new images, while no `main` pipeline is running.

`scripts/ops/vm209-switch-database-images.py` makes all the edits. It changes five files, and only if each one is exactly as expected:

| File | Change |
|---|---|
| `gitlab-testing-dep-policy.py` | New digests and no accepted vulnerabilities, identical to `scripts/ci/evaluate-runtime-deps.py` |
| `gitlab-testing-live-run.py` | Looks for the private image without adding `docker.io/` in front |
| `runtime.compose.yaml` | New images, and no `--partial-revokes=ON` |
| `generate-secrets.py` | Database secrets belong to user 999 instead of 1001 |
| `verify-runtime.py` | Expects user 999, and checks the schema grant as described below |

**Why `--partial-revokes=ON` goes:** `_` is a wildcard in a schema grant. Percona's setup relied on that option to turn wildcards off. The official image escapes the `_` instead, and with the option on, the escaped name matches nothing. `verify-runtime.py` accepts either safe combination and rejects the others.

## 1. Create a deploy token

In GitLab, open Settings > Repository > Deploy tokens. Create a token with only the `read_registry` scope and an expiry date of tomorrow.

## 2. Copy the script to the VM

From the repository folder on the laptop:

```powershell
scp -i $HOME\.ssh\id_rsa_gpu scripts/ops/vm209-switch-database-images.py rocky@10.8.158.62:
```

## 3. Pull the images on the VM

Paste the token only at the password prompt. The tests never pull images, so log out afterwards to remove the stored token.

```bash
sudo docker login registry.gitlab.com -u DEPLOY_TOKEN_USERNAME
sudo docker pull registry.gitlab.com/devops-labs5553649/p01-java-aws-3tier/java-login-app/mysql@sha256:879fed542bbb81146e8f1e24c0cabc90a0f44602b3c0ea33659bc9cf3345972e
sudo docker pull valkey/valkey@sha256:082126f460d612af52b7266ca1b20e870a2f03487c680fabd1d6c053f6d2d6b1
sudo docker logout registry.gitlab.com
```

## 4. Check, then apply

```bash
sudo python3 -I vm209-switch-database-images.py check
sudo python3 -I vm209-switch-database-images.py apply
```

`check` prints every change and writes nothing. `apply` saves the originals in `/root/vm209-db-image-switch-backup` first.

Then merge the branch and watch `scan-runtime-dependencies` and `testing-connectivity` on `main`.

## Undo

```bash
sudo python3 -I vm209-switch-database-images.py undo
```

This restores the originals. Revert the merge as well, because VM 209 and CI must name the same images.
