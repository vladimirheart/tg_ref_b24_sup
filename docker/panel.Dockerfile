# Build the proof first: python tools/verified-release.py build.
# A missing, failed, stale or tampered bundle stops before the runtime image is assembled.
FROM eclipse-temurin:25-jdk-noble@sha256:e1a6ad3d4280bd8c0e501c240b51c85534caf2322a2ae9156fc64ed263f3892f AS verified
COPY .release/verified/ /verified/
RUN java /verified/source/tools/ReleaseProofVerifier.java /verified

FROM eclipse-temurin:25-jre-noble@sha256:22979b66470fe2b26bfe2716793388ddcc131cc6965772f1d0383c8154138fdd

WORKDIR /opt/iguana/panel

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates \
        curl \
        iputils-ping \
        traceroute \
    && command -v ping >/dev/null \
    && command -v traceroute >/dev/null \
    && curl -fsSL http://nuc-cdp.digital.gov.ru/cdp/rootca_ssl_rsa2022.crt -o /tmp/russian-trusted-root-ca.crt \
    && echo "936a43fea6e8e525bcc0f81acd9c3d21b4fc4b9b68acea7906d698005afc6504  /tmp/russian-trusted-root-ca.crt" | sha256sum -c - \
    && keytool -importcert -noprompt -trustcacerts \
        -alias russian-trusted-root-ca \
        -file /tmp/russian-trusted-root-ca.crt \
        -keystore "$JAVA_HOME/lib/security/cacerts" \
        -storepass changeit \
    && rm -f /tmp/russian-trusted-root-ca.crt \
    && rm -rf /var/lib/apt/lists/*

# These are complete Maven packages from the tested source, not a patch over a live JAR.
COPY --from=verified /verified/artifacts/panel.jar /opt/iguana/panel/app.jar
COPY --from=verified /verified/artifacts/bot-telegram.jar /opt/iguana/java-bot/dist/bot-telegram-runtime.jar
COPY --from=verified /verified/artifacts/bot-vk.jar /opt/iguana/java-bot/dist/bot-vk-runtime.jar
COPY --from=verified /verified/artifacts/bot-max.jar /opt/iguana/java-bot/dist/bot-max-runtime.jar
COPY --from=verified /verified/manifest.properties /opt/iguana/release/manifest.properties
COPY --from=verified /verified/files.sha256 /opt/iguana/release/files.sha256
COPY --from=verified /verified/source/docker/panel-entrypoint.sh /usr/local/bin/iguana-panel-entrypoint

RUN chmod +x /usr/local/bin/iguana-panel-entrypoint

EXPOSE 8080

ENTRYPOINT ["/usr/local/bin/iguana-panel-entrypoint"]
