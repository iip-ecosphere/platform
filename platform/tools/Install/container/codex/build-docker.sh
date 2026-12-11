#!/bin/bash
set -euo pipefail

IMAGE="codex-local:latest"
CONTAINER="codex-oktoflow"

MAVEN_VERSION="3.9.16"
MAVEN_TYCHO_VERSION="3.9.7"
NODE_VERSION="22.14.0"
ANGULAR_VERSION="19.2.5"

# Determine the latest Codex version, unless explicitly specified.
if [ "$#" -gt 0 ]; then
    CODEX_VERSION="$1"
else
    CODEX_VERSION=$(docker run --rm \
        --entrypoint npm "${IMAGE}" \
        view @openai/codex version)
fi

echo "Building ${IMAGE}"
echo "  UID:           $(id -u)"
echo "  GID:           $(id -g)"
echo "  Maven:         ${MAVEN_VERSION}"
echo "  Maven (Tycho): ${MAVEN_TYCHO_VERSION}"
echo "  Node:          ${NODE_VERSION}"
echo "  Angular:       ${ANGULAR_VERSION}"
echo "  Codex:         ${CODEX_VERSION}"

docker build \
    --build-arg UID="$(id -u)" \
    --build-arg GID="$(id -g)" \
    --build-arg MAVEN_VERSION="${MAVEN_VERSION}" \
    --build-arg MAVEN_TYCHO_VERSION="${MAVEN_TYCHO_VERSION}" \
    --build-arg NODE_VERSION="${NODE_VERSION}" \
    --build-arg ANGULAR_VERSION="${ANGULAR_VERSION}" \
    --build-arg CODEX_VERSION="${CODEX_VERSION}" \
    -t "${IMAGE}" .

echo "Verifying image:"
docker run --rm --entrypoint id "${IMAGE}"
docker run --rm --entrypoint codex "${IMAGE}" --version

echo "Build completed successfully."
