FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --chown=1001:0 target/quarkus-app/ ./
USER 1001
EXPOSE 8001
ENTRYPOINT ["java", "-jar", "quarkus-run.jar"]
