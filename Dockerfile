# Mimir backend: the Java simulation and policy language behind the showcase page.
# It will not start without MIMIR_API_KEY, because it listens beyond localhost.
FROM eclipse-temurin:8-jdk
WORKDIR /app

COPY lib lib
COPY grammar grammar
COPY src src
COPY policies policies
COPY showcase showcase

RUN mkdir -p build/gen/mimir/dsl/parser build/classes \
 && java -jar lib/antlr4-4.9.3-complete.jar -Dlanguage=Java -visitor -no-listener \
      -package mimir.dsl.parser -Xexact-output-dir -o build/gen/mimir/dsl/parser grammar/Mimir.g4 \
 && find build/gen src -name '*.java' > sources.txt \
 && javac -encoding UTF-8 -cp lib/antlr4-4.9.3-complete.jar -d build/classes @sources.txt \
 && rm -rf lib/junit-platform-console-standalone-1.10.5.jar sources.txt \
 && useradd --system --no-create-home mimir

USER mimir
ENV MIMIR_BIND=0.0.0.0
EXPOSE 8080
CMD ["java", "-Xmx256m", "-cp", "build/classes:lib/antlr4-4.9.3-complete.jar", "mimir.app.MimirApp", "serve", "8080"]
