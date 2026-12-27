# Move VM 209 to the patched MySQL and Valkey images

VM 209 keeps its own copy of the approved images. Until it matches CI, it rejects every release. Do this just before merging the branch that pins the new images.

| Service | New image |
|---|---|
| MySQL | `registry.gitlab.com/devops-labs5553649/p01-java-aws-3tier/java-login-app/mysql@sha256:879fed542bbb81146e8f1e24c0cabc90a0f44602b3c0ea33659bc9cf3345972e` |
| Valkey | `valkey/valkey@sha256:082126f460d612af52b7266ca1b20e870a2f03487c680fabd1d6c053f6d2d6b1` |

The VM's own files are not in this repository, so steps 2 to 4 describe what to change rather than giving exact edits. Run everything as root on VM 209, and only while no pipeline is running.

## 1. Find every place that names the old images

This only reads files.

```bash
grep -rnE "b07e51c6|bed06242|percona|partial-revokes|1001" /usr/local/sbin /opt/gitlab-testing-runtime --include='*.py' --include='*.yaml' --include='*.yml' --include='*.sh'
docker image ls --digests | grep -E "percona|valkey"
```

## 2. Back up, then update the policy

Back up each file from step 1 with `cp -a FILE FILE.before-mysql`. Then make `/usr/local/sbin/gitlab-testing-dep-policy.py` match `scripts/ci/evaluate-runtime-deps.py` in this repository: the same repositories and digests, and an empty `entries` list.

## 3. Update the Compose file

- Replace both image references with the ones above.
- Remove `--partial-revokes=ON`. The official image already escapes `_` in the schema grant. With this option on, the escaped name matches nothing and the app user loses access to its database.
- The database user ID changes from `1001` to `999`. Update any `user:`, `tmpfs` or volume ownership setting that uses `1001` for the database. Do not change `1001` where it refers to the `deployer` account.
- Keep `cap_drop: [ALL]`. The new image was tested with all capabilities dropped.

## 4. Allow the VM to pull the private MySQL image

In GitLab, open Settings > Repository > Deploy tokens and create a token with only the `read_registry` scope and an expiry date. Then on the VM:

```bash
docker login registry.gitlab.com -u DEPLOY_TOKEN_USERNAME
docker pull registry.gitlab.com/devops-labs5553649/p01-java-aws-3tier/java-login-app/mysql@sha256:879fed542bbb81146e8f1e24c0cabc90a0f44602b3c0ea33659bc9cf3345972e
docker pull valkey/valkey@sha256:082126f460d612af52b7266ca1b20e870a2f03487c680fabd1d6c053f6d2d6b1
```

Paste the token only at the password prompt, never on the command line. Docker stores it in `/root/.docker/config.json`, so check that only root can read that file. If the executor uses its own `DOCKER_CONFIG`, log in with that setting.

## 5. Check before merging

```bash
grep -rnE "b07e51c6|bed06242|percona" /usr/local/sbin /opt/gitlab-testing-runtime --exclude='*.before-mysql'
docker run --rm --entrypoint mysqld registry.gitlab.com/devops-labs5553649/p01-java-aws-3tier/java-login-app/mysql@sha256:879fed542bbb81146e8f1e24c0cabc90a0f44602b3c0ea33659bc9cf3345972e --version
```

The first command should print nothing. The second should print `Ver 8.4.13`.

If `install.py` checks file hashes, regenerate its manifest or it will report these edits as tampering.

## Undo

Restore the `.before-mysql` copies. The old images still work, but `scan-runtime-dependencies` rejects them.
