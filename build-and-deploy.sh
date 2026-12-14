#!/bin/bash

# 261212
# If the Maven build fails, the script stops before copying an old jar.
set -e

# 261212
# It switches to the script's own folder first, so the script works even when you run it from somewhere else.
cd "$(dirname "$0")"


# 261212
# "/Users/zafeiropoulospanos/.m2/wrapper/dists/apache-maven-3.8.6-bin/1ks0nkde5v1pk9vtc31i9d0lcd/apache-maven-3.8.6/bin/mvn" -DskipTests package -f "/Users/DEV/PROJ/STS4_VSCode_Workspace1/blogbackdemo4/pom.xml"
# cp target/blogbackdemo4*.jar ~/DOCKER_SHARE1/net2/backend/api/
# Uses the project's Maven Wrapper instead of a hard-coded Maven path.
./mvnw -DskipTests package
# cp target/blogbackdemo4*.jar ~/DOCKER_SHARE1/net2/backend/api/


# 261214
# Deploy to the net2 backend container, where supervisord runs `java -jar /usr/share1/api/app.jar`
# (see net2/backend/blogapp.conf). The jar always gets the fixed name app.jar, and nothing
# watches the folder, so the script restarts Java explicitly.
NET2_DIR=~/DOCKER_SHARE1/net2
API_DIR="$NET2_DIR/backend/api"
COMPOSE=(docker compose -f "$NET2_DIR/docker-compose.yaml")

# Exactly one built jar is expected (the *.jar glob does not match *.jar.original).
JARS=(target/blogbackdemo4-*.jar)
if [[ ${#JARS[@]} -ne 1 || ! -f "${JARS[0]}" ]]; then
  echo "ERROR: expected exactly one target/blogbackdemo4-*.jar, found: ${JARS[*]}" >&2
  exit 1
fi

# Copy under a temporary name, then rename: mv replaces app.jar in one step, so Java never
# sees a half-copied jar, and the running JVM keeps its old (intact) file until it stops.
cp "${JARS[0]}" "$API_DIR/app.jar.tmp"
mv -f "$API_DIR/app.jar.tmp" "$API_DIR/app.jar"
echo "Deployed ${JARS[0]} -> $API_DIR/app.jar"

# Restart Java: supervisord stops the old JVM (SIGTERM, graceful shutdown) and only then starts
# the new one; the command returns once the program has stayed up for startsecs (10 s).
"${COMPOSE[@]}" exec -T backend supervisorctl restart blogapp

# Fail the script unless the program is RUNNING (e.g. the new jar crashes at startup).
STATUS=$("${COMPOSE[@]}" exec -T backend supervisorctl status blogapp || true)
echo "$STATUS"
if [[ "$STATUS" != *RUNNING* ]]; then
  echo "ERROR: blogapp is not RUNNING. Check: docker compose exec backend tail -n 100 /var/log/supervisor/blogapp.log" >&2
  exit 1
fi