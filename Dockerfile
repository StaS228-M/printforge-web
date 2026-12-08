FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system printforge && useradd --system --gid printforge printforge
COPY --from=build /workspace/target/printforge-1.0.0.jar /app/printforge.jar
COPY --chmod=755 deploy/start.sh /app/start.sh
USER printforge
EXPOSE 8080
ENTRYPOINT ["/app/start.sh"]
