FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -DskipTests package
FROM eclipse-temurin:21.0.9_10-jre-alpine
RUN apk add --no-cache curl && addgroup -S banking && adduser -S banking -G banking
WORKDIR /app
COPY --from=build /app/target/banking-1.0.0.jar app.jar
USER banking
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
