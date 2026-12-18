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

RUN mvn -B -pl flink-processor dependency:resolve

COPY flink-processor/src flink-processor/src

RUN mvn -B -pl flink-processor package dependency:copy-dependencies -DincludeScope=runtime -DskipTests

FROM eclipse-temurin:25-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S appgroup && adduser -S appuser -G appgroup

COPY --from=builder /workspace/flink-processor/target/dependency/ ./lib/
COPY --from=builder /workspace/flink-processor/target/flink-processor-*.jar ./app.jar

RUN chown -R appuser:appgroup /app
USER appuser

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65.0 -XX:+UseSerialGC -Xss256k"

ENTRYPOINT ["java", "-cp", "app.jar:lib/*", "com.bridgelabz.payledger.flink.PayledgerFlinkStreamJob"]
