# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-25-alpine AS builder
WORKDIR /workspace

COPY pom.xml ./
COPY common-security/pom.xml common-security/pom.xml
COPY discovery-server/pom.xml discovery-server/pom.xml
COPY config-server/pom.xml config-server/pom.xml
COPY api-gateway/pom.xml api-gateway/pom.xml
COPY user-kyc-service/pom.xml user-kyc-service/pom.xml
COPY dashboard-service/pom.xml dashboard-service/pom.xml
COPY flink-processor/pom.xml flink-processor/pom.xml

RUN mvn -B -pl dashboard-service -am dependency:go-offline

COPY common-security/src common-security/src
COPY dashboard-service/src dashboard-service/src

RUN mvn -B -pl dashboard-service -am package -DskipTests \
    && java -Djarmode=tools -jar dashboard-service/target/*.jar extract --layers --application-filename app.jar --force --destination extracted

FROM eclipse-temurin:25-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S appgroup && adduser -S appuser -G appgroup

COPY --from=builder /workspace/extracted/dependencies/ ./
COPY --from=builder /workspace/extracted/spring-boot-loader/ ./
COPY --from=builder /workspace/extracted/snapshot-dependencies/ ./
COPY --from=builder /workspace/extracted/application/ ./

RUN mkdir -p /app/data/statements && chown -R appuser:appgroup /app
USER appuser

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65.0 -XX:InitialRAMPercentage=25.0 -XX:+UseSerialGC -Xss256k -Djava.security.egd=file:/dev/./urandom"
EXPOSE 8082

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
