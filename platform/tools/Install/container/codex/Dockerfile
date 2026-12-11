FROM ubuntu:24.04

ENV DEBIAN_FRONTEND=noninteractive

ARG MAVEN_VERSION=3.9.16
ARG NODE_VERSION=22.14.0
ARG ANGULAR_VERSION=19.2.5
ARG MAVEN_TYCHO_VERSION=3.9.7
ARG CODEX_VERSION=latest

ARG UID=1000
ARG GID=1000

# System packages and development tools
RUN apt-get update && apt-get install -y \
    ca-certificates \
    curl \
    git \
    openssh-client \
    ripgrep \
    jq \
    unzip \
    xz-utils \
    python3 \
    build-essential \
    openjdk-21-jdk-headless \
    ant \
    xvfb \
    xauth \
    x11-utils \
    python3 \
    python3-pip \
    python3-venv \
    libzbar0 \
    libgl1 \
    libglib2.0-0t64 \
    && rm -rf /var/lib/apt/lists/*

# Google Chrome for headless UI testing (AMD64)
RUN curl -fsSL \
    https://dl.google.com/linux/direct/google-chrome-stable_current_amd64.deb \
    -o /tmp/google-chrome.deb \
    && apt-get update \
    && apt-get install -y /tmp/google-chrome.deb \
    && rm /tmp/google-chrome.deb \
    && rm -rf /var/lib/apt/lists/*

# Chrome wrapper for container-based UI testing
RUN printf '%s\n' \
    '#!/bin/sh' \
    'exec /usr/bin/google-chrome --no-sandbox --no-first-run --no-default-browser-check "$@"' \
    > /usr/local/bin/chrome-docker \
    && chmod +x /usr/local/bin/chrome-docker

ENV CHROME_BIN=/usr/local/bin/chrome-docker

# Java
RUN ln -s "$(dirname "$(dirname "$(readlink -f "$(which javac)")")")" \
    /opt/java

ENV JAVA_HOME=/opt/java

ENV JAVA8_HOME=/opt/java8
COPY --from=eclipse-temurin:8-jdk-noble /opt/java/openjdk ${JAVA8_HOME}

# Maven
RUN for version in ${MAVEN_VERSION} ${MAVEN_TYCHO_VERSION}; do \
        curl -fsSL \
            https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/${version}/apache-maven-${version}-bin.tar.gz \
            | tar -xz -C /opt || exit 1; \
    done \
    && ln -s /opt/apache-maven-${MAVEN_VERSION} /opt/maven \
    && ln -s /opt/apache-maven-${MAVEN_TYCHO_VERSION} /opt/maven-tycho

ENV MAVEN_HOME=/opt/maven
ENV MAVEN_TYCHO_HOME=/opt/maven-tycho

# Python environment and packages
RUN python3 -m venv /opt/python-venv

ENV VIRTUAL_ENV=/opt/python-venv
ENV PATH="${VIRTUAL_ENV}/bin:${PATH}"

RUN pip install --no-cache-dir --upgrade pip setuptools wheel \
    && pip install --no-cache-dir \
        pyyaml \
        pyflakes \
        websockets \
        pyzbar \
        opencv-python-headless \
        numpy \
        pillow

# Node.js (architecture-specific distribution)
RUN case "$(dpkg --print-architecture)" in \
        amd64) NODE_ARCH=x64 ;; \
        arm64) NODE_ARCH=arm64 ;; \
        *) exit 1 ;; \
    esac \
    && curl -fsSL \
        https://nodejs.org/dist/v${NODE_VERSION}/node-v${NODE_VERSION}-linux-${NODE_ARCH}.tar.xz \
        | tar -xJ -C /opt \
    && ln -s /opt/node-v${NODE_VERSION}-linux-${NODE_ARCH} /opt/node

ENV NODE_HOME=/opt/node

ENV PATH="${JAVA_HOME}/bin:${MAVEN_HOME}/bin:${NODE_HOME}/bin:${PATH}"

# Angular CLI and Codex CLI
RUN npm install -g \
    @angular/cli@${ANGULAR_VERSION} \
    && npm cache clean --force

RUN npm install -g @openai/codex@${CODEX_VERSION} \
    && codex --version

# Verify installations
RUN java -version \
    && "${JAVA8_HOME}/bin/java" -version \
    && ant -version \
    && mvn -version \
    && node --version \
    && npm --version \
    && ng version \
    && codex --version

RUN python --version \
    && pip --version \
    && pip check \
    && pyflakes --version \
    && python -c "import yaml, websockets, cv2, numpy, PIL; from pyzbar.pyzbar import decode"

# Create an unprivileged user
RUN groupadd -o -g ${GID} codex \
    && useradd -m -o -u ${UID} -g codex -s /bin/bash codex \
    && mkdir -p /workspace \
        /home/codex/.codex \
        /home/codex/.m2 \
        /home/codex/.npm \
    && chown -R codex:codex /workspace /home/codex

ENV HOME=/home/codex
ENV CODEX_HOME=/home/codex/.codex

USER codex

WORKDIR /workspace

ENV DISPLAY=:99

CMD ["Xvfb", ":99", "-screen", "0", "1920x1080x24", "-nolisten", "tcp"]
