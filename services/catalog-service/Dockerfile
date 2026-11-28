FROM maven:3.10.2-eclipse-temurin-21-noble AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -ntp dependency:go-offline
COPY src src
RUN mvn -B -ntp package -DskipTests

FROM eclipse-temurin:21.0.13.1_2-jre-noble
RUN groupadd --system catalog && useradd --system --gid catalog --no-create-home catalog
WORKDIR /app
COPY --from=build --chown=catalog:catalog /build/target/catalog-service-0.1.0-SNAPSHOT.jar app.jar
USER catalog
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
