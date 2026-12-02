FROM node:20-bookworm-slim

ARG QQ_API_REPO=https://github.com/yakult-green-tea/qq-music-api.git
ARG QQ_API_REF=v3.3.9

RUN apt-get update \
    && apt-get install -y --no-install-recommends git ca-certificates \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /opt/qq-music-api
RUN git clone --depth 1 --branch "${QQ_API_REF}" "${QQ_API_REPO}" . \
    && npm ci --omit=dev \
    && npm cache clean --force

ENV NODE_ENV=production \
    HOST=0.0.0.0 \
    PORT=3200 \
    AUTO_OPEN_EXPLORER=false \
    QQ_PTLOGIN_HTTP_ENABLED=0

EXPOSE 3200
USER node
CMD ["node", "dist/src/app.js"]
