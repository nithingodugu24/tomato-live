FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN mkdir data && chown 1000:1000 data
COPY --from=build /app/target/tomato-live-*.jar app.jar
USER 1000:1000
EXPOSE 8080
ENTRYPOINT ["java","-XX:MaxRAMPercentage=55","-jar","app.jar"]
