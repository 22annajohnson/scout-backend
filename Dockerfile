# Java 21 matches the merged backend. No credentials are build arguments.
ARG BUILD_IMAGE=eclipse-temurin:21-jdk-jammy
ARG RUNTIME_IMAGE=eclipse-temurin:21-jre-jammy
FROM ${BUILD_IMAGE} AS build
WORKDIR /workspace
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw
COPY src/ src/
COPY contracts/ contracts/
RUN ./mvnw --batch-mode --no-transfer-progress -DskipTests package

FROM ${RUNTIME_IMAGE}
WORKDIR /app
RUN groupadd --gid 10001 scout && useradd --uid 10001 --gid scout --no-create-home scout
COPY --from=build --chown=10001:10001 /workspace/target/scout-backend-0.0.1-SNAPSHOT.jar /app/scout.jar
ENV SERVER_ADDRESS=0.0.0.0
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError"
USER 10001:10001
EXPOSE 10000
ENTRYPOINT ["java", "-jar", "/app/scout.jar"]
