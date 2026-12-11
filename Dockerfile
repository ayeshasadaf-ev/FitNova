FROM eclipse-temurin:17-jdk
WORKDIR /app
COPY . .
RUN mkdir -p lib out \
 && curl -fL -o lib/gson-2.11.0.jar https://repo1.maven.org/maven2/com/google/code/gson/gson/2.11.0/gson-2.11.0.jar \
 && curl -fL -o lib/mysql-connector-j-9.1.0.jar https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/9.1.0/mysql-connector-j-9.1.0.jar \
 && javac -encoding UTF-8 -cp "lib/*" -d out src/com/fitnova/*.java
CMD ["java", "-cp", "out:lib/*", "com.fitnova.FitNovaServer"]
