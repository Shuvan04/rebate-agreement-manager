FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -ntp dependency:go-offline
COPY src src
# The tests need MySQL, so GitHub Actions runs them before it builds this image.
RUN mvn -B -ntp package -DskipTests

FROM eclipse-temurin:21-jre
RUN useradd --system app
WORKDIR /app
COPY --from=build /app/target/rebates.jar .
# Owned by root, so the running app can read the rules but not change them.
COPY rules rules
USER app
# Reachable from outside the container, which the app only allows with APP_PASSWORD set.
ENV SERVER_ADDRESS=0.0.0.0
CMD ["java", "-XX:+UseSerialGC", "-XX:MaxRAMPercentage=60", "-jar", "rebates.jar"]
