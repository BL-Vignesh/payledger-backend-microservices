FROM quay.io/keycloak/keycloak:26.0

COPY docker/keycloak/payledger-customer-realm.json /opt/keycloak/data/import/payledger-customer-realm.json
COPY docker/keycloak/payledger-staff-realm.json /opt/keycloak/data/import/payledger-staff-realm.json

ENV KC_HEALTH_ENABLED=true \
    KC_HTTP_ENABLED=true \
    KC_HOSTNAME_STRICT=false \
    KC_PROXY_HEADERS=xforwarded \
    JAVA_OPTS_APPEND="-Xmx320m -Xms128m"

EXPOSE 8080

ENTRYPOINT ["/bin/sh", "-c", "exec /opt/keycloak/bin/kc.sh start-dev --import-realm --http-port=${PORT:-8080}"]
