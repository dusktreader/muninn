FROM node:22-alpine AS build

WORKDIR /app

COPY web-ui/package.json web-ui/pnpm-lock.yaml ./web-ui/
RUN corepack enable && corepack install --global pnpm@10.6.2
RUN pnpm --dir web-ui install --frozen-lockfile

COPY web-ui ./web-ui
RUN pnpm --dir web-ui build

FROM nginx:1.27-alpine

COPY web-ui/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/web-ui/dist /usr/share/nginx/html

EXPOSE 80
