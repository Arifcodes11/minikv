# MiniKV server — multi-stage, Temurin 21, non-root.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY pom.xml mvnw ./
COPY .mvn .mvn
RUN sh ./mvnw -B -q dependency:go-offline || true
COPY src src
RUN sh ./mvnw -B -q package -DskipTests

FROM eclipse-temurin:21-jre
RUN useradd --system --home /app minikv && mkdir -p /data && chown minikv /data
WORKDIR /app
COPY --from=build /build/target/minikv-server.jar /app/minikv-server.jar
USER minikv
ENV MINIKV_DATA_DIR=/data MINIKV_PORT=6380 MINIKV_WS_PORT=8080
EXPOSE 6380 8080
VOLUME ["/data"]
HEALTHCHECK --interval=15s --timeout=3s --retries=3 \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/${PORT:-8080}; printf "GET /health HTTP/1.0\r\n\r\n" >&3; grep -q "\"status\":\"ok\"" <&3'
ENTRYPOINT ["java","-jar","/app/minikv-server.jar"]
