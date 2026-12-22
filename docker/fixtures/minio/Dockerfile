# Test infrastructure only. Upstream release tags are pinned to their signed commit objects.
FROM golang:1.24.5-alpine3.22@sha256:daae04ebad0c21149979cd8e9db38f565ecefd8547cf4a591240dc1972cf1399 AS compiler
ENV CGO_ENABLED=0 GOTOOLCHAIN=local GOMAXPROCS=2 GOMEMLIMIT=1GiB GOFLAGS=-p=2
WORKDIR /src

FROM compiler AS minio-build
# RELEASE.2025-07-23T15-54-02Z
ADD --checksum=sha256:f31b6997fdb098479ddddfca1267f02518ee0b59cc1d3f9682c3a48e6309f4d0 https://codeload.github.com/minio/minio/tar.gz/7ced9663e6a791fef9dc6be798ff24cda9c730ac /tmp/source.tar.gz
RUN tar -xzf /tmp/source.tar.gz --strip-components=1 -C /src && rm /tmp/source.tar.gz
RUN go mod download && go build -trimpath -buildvcs=false -o /out/minio .

FROM compiler AS mc-build
# RELEASE.2025-07-21T05-28-08Z
ADD --checksum=sha256:343693800a3edc7a311e813319df36e8f486c1c470aa8d4edf98987fd9ea06e5 https://codeload.github.com/minio/mc/tar.gz/ee72571936f15b0e65dc8b4a231a4dd445e5ccb6 /tmp/source.tar.gz
RUN tar -xzf /tmp/source.tar.gz --strip-components=1 -C /src && rm /tmp/source.tar.gz
RUN go mod download && go build -trimpath -buildvcs=false -o /out/mc .

FROM alpine:3.22.1@sha256:4bcff63911fcb4448bd4fdacec207030997caf25e9bea4045fa6c8c44de311d1 AS server
LABEL org.opencontainers.image.source="https://github.com/minio/minio" org.opencontainers.image.revision="7ced9663e6a791fef9dc6be798ff24cda9c730ac" org.opencontainers.image.licenses="AGPL-3.0-only"
COPY --from=minio-build /out/minio /usr/local/bin/minio
COPY --from=minio-build /src/LICENSE /usr/share/doc/minio/LICENSE
ENTRYPOINT ["/usr/local/bin/minio"]

FROM alpine:3.22.1@sha256:4bcff63911fcb4448bd4fdacec207030997caf25e9bea4045fa6c8c44de311d1 AS client
LABEL org.opencontainers.image.source="https://github.com/minio/mc" org.opencontainers.image.revision="ee72571936f15b0e65dc8b4a231a4dd445e5ccb6" org.opencontainers.image.licenses="AGPL-3.0-only"
COPY --from=mc-build /out/mc /usr/local/bin/mc
COPY --from=mc-build /src/LICENSE /usr/share/doc/mc/LICENSE
ENTRYPOINT ["/usr/local/bin/mc"]
