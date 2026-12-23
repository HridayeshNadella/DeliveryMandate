# One Dockerfile for every service. Build from the repo root:
#   docker build --build-arg SERVICE=order-service --build-arg PORT=8083 -t order-service .
FROM maven:3.9-eclipse-temurin-21 AS build
ARG SERVICE
WORKDIR /build
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -q -B -Dmaven.wagon.http.retryHandler.count=5 -Dmaven.wagon.httpconnectionManager.ttlSeconds=120 -pl ${SERVICE} -am -DskipTests package

FROM eclipse-temurin:21-jre-alpine
ARG SERVICE
ARG PORT
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /build/${SERVICE}/target/${SERVICE}.jar app.jar
USER app
EXPOSE ${PORT}
ENV PORT=${PORT}
HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=5 \
  CMD wget -qO- http://localhost:${PORT}/actuator/health | grep -q '"status":"UP"' || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
