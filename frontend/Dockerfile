# The HRMS pages, served by nginx with HTTPS, which also passes /api on to the server. Built by docker-compose.yml.
FROM node:24-alpine AS build
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:alpine
RUN apk add --no-cache openssl
# ${HRMS_HTTPS_PORT} in the template is filled in when the container starts.
COPY nginx/default.conf.template /etc/nginx/templates/
COPY nginx/10-https-certificate.sh /docker-entrypoint.d/
RUN chmod +x /docker-entrypoint.d/10-https-certificate.sh && rm -f /etc/nginx/conf.d/default.conf
COPY --from=build /build/dist /usr/share/nginx/html
EXPOSE 443
