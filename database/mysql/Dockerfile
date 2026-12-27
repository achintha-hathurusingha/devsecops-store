# Patched MySQL image for CI and staging. Production uses Amazon RDS.
#
# The published image carries vulnerabilities in two tools the server does not need:
#   - gosu, which the entrypoint uses only when started as root (this image never is)
#   - MySQL Shell and its bundled Python packages
# Removing both and applying the Oracle Linux updates clears every known HIGH and CRITICAL finding.
# The MySQL repositories are disabled during the update so the server version stays pinned.
#
# Do not start this image with --partial-revokes=ON. The official entrypoint escapes "_" in the
# schema grant, and that option makes the escaped name match nothing, so the app user loses access.
FROM mysql:8.4.13.1@sha256:40cbe63f35f4ebcf8261d4bf3eceabce8a7d0043fef38b36315206a0c91a60ea

LABEL org.opencontainers.image.title="modern-devops-store-mysql" \
      org.opencontainers.image.description="MySQL 8.4 with OS updates applied and unused tools removed"

RUN microdnf -y update --nodocs --setopt=install_weak_deps=0 --disablerepo='mysql*' && \
    rpm -e mysql-shell && \
    rm -f /usr/local/bin/gosu && \
    microdnf clean all

USER mysql

# Build-time proof that the runtime user is non-root and the pinned server still runs.
RUN test "$(id -u)" = "999" && \
    mysqld --version | grep -F "Ver 8.4.13 " && \
    test ! -e /usr/local/bin/gosu && \
    test ! -e /usr/bin/mysqlsh
