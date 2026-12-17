FROM eclipse-temurin:25-jdk-noble@sha256:e1a6ad3d4280bd8c0e501c240b51c85534caf2322a2ae9156fc64ed263f3892f
# Test controller only: Docker CLI talks to the supplied local fixture daemon.
RUN apt-get update && apt-get install -y --no-install-recommends python3 docker.io openssl && rm -rf /var/lib/apt/lists/*
