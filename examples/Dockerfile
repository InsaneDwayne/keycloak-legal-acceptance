# Stock Keycloak image plus the release JAR. Replace <sha> with the value from
# the release's .sha256 file.
FROM quay.io/keycloak/keycloak:26.2.5
ADD --chmod=644 --checksum=sha256:<sha> \
  https://github.com/InsaneDwayne/keycloak-legal-acceptance/releases/download/v0.1.0/keycloak-legal-acceptance-0.1.0.jar \
  /opt/keycloak/providers/
